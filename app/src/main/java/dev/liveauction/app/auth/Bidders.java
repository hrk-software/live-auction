package dev.liveauction.app.auth;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class Bidders {

    private final JdbcClient jdbc;
    private final Clock clock;

    Bidders(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    Optional<Bidder> findByToken(String token) {
        return jdbc.sql("SELECT id, name, is_admin FROM bidder WHERE token_hash = :hash")
                .param("hash", Tokens.hash(token))
                .query((row, n) -> new Bidder(row.getLong("id"), row.getString("name"), row.getBoolean("is_admin")))
                .optional();
    }

    /** Creates a normal bidder and returns its id. */
    public long create(String name, String token) {
        return jdbc.sql("""
                        INSERT INTO bidder (name, token_hash, created_at)
                        VALUES (:name, :hash, :now)
                        RETURNING id
                        """)
                .param("name", name)
                .param("hash", Tokens.hash(token))
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }

    /** There is one administrator. Giving a new token replaces the old one, which then stops working. */
    void setAdminToken(String token) {
        int updated = jdbc.sql("UPDATE bidder SET token_hash = :hash WHERE is_admin")
                .param("hash", Tokens.hash(token))
                .update();
        if (updated == 0) {
            // ON CONFLICT: two app instances may start at the same moment.
            jdbc.sql("""
                            INSERT INTO bidder (name, token_hash, is_admin, created_at)
                            VALUES ('Administrator', :hash, true, :now)
                            ON CONFLICT (token_hash) DO NOTHING
                            """)
                    .param("hash", Tokens.hash(token))
                    .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                    .update();
        }
    }
}
