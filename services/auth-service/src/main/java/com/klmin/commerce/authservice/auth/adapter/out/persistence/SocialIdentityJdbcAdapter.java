package com.klmin.commerce.authservice.auth.adapter.out.persistence;

import com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException;
import com.klmin.commerce.authservice.auth.application.port.out.SocialIdentityPort;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import com.klmin.commerce.authservice.auth.domain.UserId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** {@code user_identities} (V8). 회원 저장(JPA)과 같은 트랜잭션·연결을 쓴다 */
@Component
class SocialIdentityJdbcAdapter implements SocialIdentityPort {

    private final JdbcClient jdbc;

    SocialIdentityJdbcAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UserId> findUser(SocialIdentity identity) {
        return jdbc.sql("select user_id from user_identities where provider = ? and provider_subject = ?")
                .params(identity.provider().name(), identity.subject())
                .query(UUID.class).optional().map(UserId::of);
    }

    @Override
    public void link(SocialIdentity identity, UserId userId, Instant linkedAt) {
        try {
            jdbc.sql("insert into user_identities (provider, provider_subject, user_id, linked_at) values (?, ?, ?, ?)")
                    .params(identity.provider().name(), identity.subject(), userId.value(), Timestamp.from(linkedAt))
                    .update();
        } catch (DuplicateKeyException e) {
            throw new DuplicateSocialIdentityException();
        }
    }

    @Override
    public Map<SocialProvider, Instant> findProviders(UserId userId) {
        Map<SocialProvider, Instant> providers = new LinkedHashMap<>();
        jdbc.sql("""
                        select provider, min(linked_at) as linked_at from user_identities
                        where user_id = ? group by provider order by linked_at, provider""")
                .param(userId.value())
                .query(rs -> {
                    providers.put(SocialProvider.valueOf(rs.getString("provider")), rs.getTimestamp("linked_at").toInstant());
                });
        return providers;
    }

    @Override
    public void unlink(UserId userId, SocialProvider provider) {
        jdbc.sql("delete from user_identities where user_id = ? and provider = ?")
                .params(userId.value(), provider.name()).update();
    }
}
