package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase.ChangesResult;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase.MembersResult;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 권한 주기와 빼기 (ADR 0067). access token 의 SUPER_ADMIN 만 ({@code AuthorizationServerConfig}).
 * 바꿀 수 있는 것은 ADMIN 뿐이라 역할을 입력으로 받지 않는다
 */
@RestController
@RequestMapping(AdminRoleController.PATH)
class AdminRoleController {

    static final String PATH = "/admin/users/roles";

    private final ManageAdminsUseCase useCase;

    AdminRoleController(ManageAdminsUseCase useCase) {
        this.useCase = useCase;
    }

    /** keyword 가 없으면 지금 관리자들 */
    @GetMapping
    MembersResult members(@RequestParam(required = false) String keyword) {
        return useCase.members(keyword);
    }

    @PutMapping("/{userId}/admin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void grant(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID userId) {
        useCase.grant(UUID.fromString(jwt.getSubject()), userId);
    }

    @DeleteMapping("/{userId}/admin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID userId) {
        useCase.revoke(UUID.fromString(jwt.getSubject()), userId);
    }

    @GetMapping("/changes")
    ChangesResult changes(@RequestParam(defaultValue = "0") @Min(0) @Max(ManageAdminsUseCase.MAX_PAGE) int page) {
        return useCase.changes(page);
    }
}
