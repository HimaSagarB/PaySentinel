package io.paysentinel.identity;

import io.paysentinel.platform.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.Locale;

@Component
class AuthRateLimit {
    private final JdbcTemplate jdbc;

    AuthRateLimit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Each UPSERT commits independently of authentication; failed logins cannot roll it back.
    void check(String remoteAddress, String email) {
        consume("ip:" + remoteAddress, 100);
        consume("account:" + email.strip().toLowerCase(Locale.ROOT), 10);
    }

    private void consume(String scope, int limit) {
        var window =
                OffsetDateTime.ofInstant(
                        Instant.ofEpochSecond(Instant.now().getEpochSecond() / 300 * 300),
                        ZoneOffset.UTC);
        Integer attempts =
                jdbc.queryForObject(
                        "INSERT INTO auth_rate_buckets(bucket_key,window_start,attempts) VALUES"
                                + " (?,?,1) ON CONFLICT(bucket_key,window_start) DO UPDATE SET"
                                + " attempts=auth_rate_buckets.attempts+1 RETURNING attempts",
                        Integer.class,
                        Secrets.hash(scope),
                        window);
        if (attempts > limit)
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "AUTH_RATE_LIMIT",
                    "Too many authentication attempts; retry after five minutes");
    }
}
