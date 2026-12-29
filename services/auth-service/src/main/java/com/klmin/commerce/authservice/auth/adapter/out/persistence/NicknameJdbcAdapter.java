package com.klmin.commerce.authservice.auth.adapter.out.persistence;

import com.klmin.commerce.authservice.auth.application.port.in.FindMembersUseCase.MemberResult;
import com.klmin.commerce.authservice.auth.application.port.out.NicknamePort;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 이름만 읽는다. 회원 엔티티는 역할까지 함께 읽어 여러 명을 찾기에 무겁다 */
@Component
class NicknameJdbcAdapter implements NicknamePort {

    private final JdbcClient jdbc;

    NicknameJdbcAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, String> findNicknames(Set<UUID> userIds) {
        Map<UUID, String> nicknames = new HashMap<>();
        jdbc.sql("select id, nickname from users where id = any(:ids)")
                .param("ids", userIds.toArray(UUID[]::new))
                .query(rs -> {
                    nicknames.put(rs.getObject("id", UUID.class), rs.getString("nickname"));
                });
        return nicknames;
    }

    @Override
    public Map<UUID, MemberResult> findMembers(Set<UUID> userIds) {
        Map<UUID, MemberResult> members = new HashMap<>();
        jdbc.sql("select id, login_id, nickname from users where id = any(:ids)")
                .param("ids", userIds.toArray(UUID[]::new))
                .query(rs -> {
                    members.put(
                            rs.getObject("id", UUID.class),
                            new MemberResult(rs.getString("login_id"), rs.getString("nickname")));
                });
        return members;
    }
}
