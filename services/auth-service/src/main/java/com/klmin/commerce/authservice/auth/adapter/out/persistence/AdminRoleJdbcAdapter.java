package com.klmin.commerce.authservice.auth.adapter.out.persistence;

import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase.Change;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAdminsUseCase.Member;
import com.klmin.commerce.authservice.auth.application.port.out.AdminRolePort;
import com.klmin.commerce.authservice.auth.domain.Role;
import com.klmin.commerce.authservice.auth.domain.UserId;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class AdminRoleJdbcAdapter implements AdminRolePort {

    // 역할이 없는 예시 회원(V9)은 로그인할 수 없으므로 빠진다
    private static final String MEMBERS = """
            select u.id, u.login_id, u.nickname, bool_or(r.role = 'ADMIN') as admin, bool_or(r.role = 'SUPER_ADMIN') as super_admin
            from users u join user_roles r on r.user_id = u.id
            """;

    private static final String MEMBER_ORDER = " group by u.id order by u.login_id nulls last, u.id limit :limit";

    private final JdbcClient jdbc;

    AdminRoleJdbcAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Member> findAdmins(int limit) {
        return members(jdbc.sql(MEMBERS
                        + "where exists (select 1 from user_roles a where a.user_id = u.id and a.role = 'ADMIN')"
                        + MEMBER_ORDER)
                .param("limit", limit));
    }

    // like 의 % 와 _ 를 따로 다루지 않게 함수로 비교한다 (아이디에 밑줄을 쓴다)
    @Override
    public List<Member> search(String keyword, int limit) {
        return members(jdbc.sql(MEMBERS
                        + "where starts_with(u.login_id, lower(:keyword)) or strpos(lower(u.nickname), lower(:keyword)) > 0"
                        + MEMBER_ORDER)
                .param("keyword", keyword)
                .param("limit", limit));
    }

    private static List<Member> members(JdbcClient.StatementSpec query) {
        return query.query((rs, _) -> new Member(
                        rs.getObject("id", UUID.class),
                        rs.getString("login_id"),
                        rs.getString("nickname"),
                        rs.getBoolean("admin"),
                        rs.getBoolean("super_admin")))
                .list();
    }

    @Override
    public void recordChange(UserId user, Role role, boolean granted, UserId changedBy, Instant changedAt) {
        jdbc.sql("""
                        insert into user_role_changes (user_id, role, granted, changed_by, changed_at)
                        values (:user, :role, :granted, :changedBy, :changedAt)""")
                .param("user", user.value())
                .param("role", role.name())
                .param("granted", granted)
                .param("changedBy", changedBy.value())
                .param("changedAt", changedAt.atOffset(ZoneOffset.UTC))
                .update();
    }

    @Override
    public List<Change> findChanges(long offset, int limit) {
        return jdbc.sql("""
                        select c.id, coalesce(u.login_id, u.nickname) as target, c.granted,
                               coalesce(a.login_id, a.nickname) as actor, c.changed_at
                        from user_role_changes c join users u on u.id = c.user_id join users a on a.id = c.changed_by
                        order by c.id desc limit :limit offset :offset""")
                .param("limit", limit)
                .param("offset", offset)
                .query((rs, _) -> new Change(
                        rs.getLong("id"),
                        rs.getString("target"),
                        rs.getBoolean("granted"),
                        rs.getString("actor"),
                        rs.getObject("changed_at", OffsetDateTime.class).toInstant()))
                .list();
    }
}
