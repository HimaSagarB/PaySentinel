package io.paysentinel.identity;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AuthRetention {
    private final JdbcTemplate jdbc;

    public AuthRetention(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(initialDelayString = "${app.auth.retention-poll-ms:3600000}",
            fixedDelayString = "${app.auth.retention-poll-ms:3600000}")
    public void cleanup() {
        jdbc.update("DELETE FROM auth_sessions WHERE id IN (SELECT id FROM auth_sessions "
                + "WHERE refresh_expires_at < now() - interval '7 days' "
                + "ORDER BY refresh_expires_at LIMIT 1000)");
        jdbc.update("DELETE FROM auth_rate_buckets WHERE (bucket_key,window_start) IN "
                + "(SELECT bucket_key,window_start FROM auth_rate_buckets "
                + "WHERE window_start < now() - interval '1 day' "
                + "ORDER BY window_start LIMIT 1000)");
    }
}
