package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.DeviceNotFoundException;
import com.klmin.commerce.authservice.auth.application.port.in.DeviceResult;
import com.klmin.commerce.authservice.auth.application.port.in.ManageDevicesUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.AuthorizationRecordPort;
import com.klmin.commerce.authservice.auth.application.port.out.DevicePort;
import com.klmin.commerce.authservice.auth.application.port.out.DevicePort.DeviceRecord;
import com.klmin.commerce.authservice.auth.application.port.out.SsoSessionPort;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 로그인 기기 (후속 5-6). 기기 = SSO 세션. 기기의 인가 기록은 SAS 인가 기록의 {@code device_id} 속성으로 찾는다.
 * 기기를 로그아웃하면 그 브라우저는 SSO 세션과 refresh token 을 잃고, Gateway 에 OIDC Back-Channel Logout 을 보내 그 기기의
 * Gateway 세션(안의 access token)도 바로 끝나게 한다 (ADR 0034). 알림이 실패하면 다시 보내고(ADR 0035), 끝내 못 가도
 * access token 이 끝날 때(최대 15분) 끝난다
 */
@Service
public class DeviceService implements ManageDevicesUseCase {

    private static final Logger log = LoggerFactory.getLogger(DeviceService.class);
    static final int USER_AGENT_MAX = 200;

    private final DevicePort devices;
    private final SsoSessionPort sessions;
    private final AuthorizationRecordPort authorizations;
    private final BackChannelLogoutService backChannel;
    private final Clock clock;

    public DeviceService(
            DevicePort devices,
            SsoSessionPort sessions,
            AuthorizationRecordPort authorizations,
            BackChannelLogoutService backChannel,
            Clock clock) {
        this.devices = devices;
        this.sessions = sessions;
        this.authorizations = authorizations;
        this.backChannel = backChannel;
        this.clock = clock;
    }

    @Override
    public String register(UUID userId, String sessionId, String userAgent) {
        String deviceId = UUID.randomUUID().toString();
        devices.save(userId, new DeviceRecord(deviceId, sessionId, userAgent(userAgent), clock.instant()));
        return deviceId;
    }

    @Override
    public List<DeviceResult> devices(UUID userId, String currentDeviceId) {
        Map<String, Instant> live = authorizations.liveDevices(principal(userId), clock.instant());
        List<DeviceResult> result = new ArrayList<>();
        for (DeviceRecord device : devices.findAll(userId)) {
            Optional<Instant> sessionSeen = sessions.lastAccessed(device.sessionId());
            Instant tokenSeen = live.get(device.deviceId());
            if (sessionSeen.isEmpty() && tokenSeen == null) {
                // SSO 세션도 refresh token 도 끝났다: 그 브라우저는 더 로그인돼 있지 않다
                devices.remove(userId, device.deviceId());
                continue;
            }
            Instant lastSeen = latest(device.loginAt(), sessionSeen.orElse(null), tokenSeen);
            result.add(new DeviceResult(
                    device.deviceId(),
                    device.deviceId().equals(currentDeviceId),
                    device.userAgent(),
                    device.loginAt(),
                    lastSeen));
        }
        result.sort(Comparator.comparing(DeviceResult::current)
                .reversed()
                .thenComparing(DeviceResult::lastSeenAt, Comparator.reverseOrder()));
        return result;
    }

    @Override
    public void logout(UUID userId, String deviceId, String currentDeviceId) {
        if (deviceId.equals(currentDeviceId)) {
            throw new DomainValidationException("지금 기기는 로그아웃 버튼으로 로그아웃합니다");
        }
        DeviceRecord device = find(userId, deviceId).orElseThrow(() -> new DeviceNotFoundException(deviceId));
        end(userId, device);
    }

    @Override
    public int logoutOthers(UUID userId, String currentDeviceId) {
        int count = 0;
        for (DeviceRecord device : devices.findAll(userId)) {
            if (!device.deviceId().equals(currentDeviceId)) {
                end(userId, device);
                count++;
            }
        }
        return count;
    }

    /** 모든 기기를 로그아웃한다 (비밀번호 재설정, ADR 0044 6절) @return 로그아웃한 기기 수 */
    int logoutAll(UUID userId) {
        return logoutOthers(userId, null);
    }

    @Override
    public void loggedOut(UUID userId, String deviceId) {
        Optional<DeviceRecord> device = find(userId, deviceId);
        int deleted = authorizations.deleteByDevice(principal(userId), deviceId);
        devices.remove(userId, deviceId);
        log.info("기기 로그아웃(OIDC): 인가 기록 {}건 삭제 (userId={})", deleted, userId);
        // 같은 브라우저의 다른 화면(호스트 방식의 관리자 화면 등) Gateway 세션도 끝낸다
        device.ifPresent(d -> backChannel.loggedOut(userId, sid(d.sessionId())));
    }

    @Override
    public void endLogin(UUID userId, String sid) {
        devices.findAll(userId).stream()
                .filter(device -> sid(device.sessionId()).equals(sid))
                .findFirst()
                .ifPresentOrElse(device -> end(userId, device), () -> backChannel.loggedOut(userId, sid));
    }

    @Override
    public Optional<String> sid(UUID userId, String deviceId) {
        return find(userId, deviceId).map(d -> sid(d.sessionId()));
    }

    /**
     * OIDC {@code sid}(SSO 세션 식별자) = SSO 세션 id 의 SHA-256, base64url(패딩 없음). SAS 가 ID token 에 넣는 값과 같은 식이다.
     * OIDC 로그아웃이 id_token_hint 의 sid 로 기기를 찾는다 (ADR 0071). 세션 id 원문(쿠키 값)은 내보내지 않는다
     */
    static String sid(String sessionId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Optional<DeviceRecord> find(UUID userId, String deviceId) {
        return devices.findAll(userId).stream()
                .filter(d -> d.deviceId().equals(deviceId))
                .findFirst();
    }

    @Override
    public void authorized(UUID userId) {
        devices.extend(userId);
    }

    /**
     * 기기 하나를 끝낸다. 트랜잭션으로 묶지 않는다: DB(인가 기록)·Redis(세션·기기 기록)는 함께 롤백되지 않으므로
     * 지우는 순서로 다시 할 수 있게 한다. 인가 기록(바로 커밋) → SSO 세션 → 기기 기록 → 마지막에 Gateway 에 알림.
     * 중간에 실패하면 기기 기록이 남아 다시 로그아웃하면 남은 것을 지운다(이미 지운 것은 0건·없음이라 안전).
     * 알림은 갱신할 수단(refresh token)을 다 지운 뒤에 보낸다: 먼저 보내면 Gateway 가 세션을 지운 사이 갱신된 토큰이 남을 수 있다
     */
    private void end(UUID userId, DeviceRecord device) {
        int deleted = authorizations.deleteByDevice(principal(userId), device.deviceId());
        sessions.delete(device.sessionId());
        devices.remove(userId, device.deviceId());
        log.info("로그인 끝냄: 인가 기록 {}건과 SSO 세션 삭제 (userId={})", deleted, userId);
        backChannel.loggedOut(userId, sid(device.sessionId()));
    }

    private static Instant latest(Instant... instants) {
        Instant max = null;
        for (Instant i : instants) {
            if (i != null && (max == null || i.isAfter(max))) {
                max = i;
            }
        }
        return max;
    }

    private static String principal(UUID userId) {
        return userId.toString(); // SAS principal 이름 = userId 의 UUID 문자열
    }

    /** 화면에 보일 브라우저 정보. 길이를 자르고 제어 문자를 뺀다 */
    static String userAgent(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String clean = raw.replaceAll("\\p{Cntrl}", " ").strip();
        return clean.length() > USER_AGENT_MAX ? clean.substring(0, USER_AGENT_MAX) : clean;
    }
}
