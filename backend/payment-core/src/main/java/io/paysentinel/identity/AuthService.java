package io.paysentinel.identity;

import io.paysentinel.platform.*;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@Service
public class AuthService {
    private final JdbcTemplate jdbc;
    private final Audit audit;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    // Same cost on an unknown account to reduce user-enumeration timing differences.
    private final String dummy = encoder.encode(Secrets.token());

    public record Tokens(String access, String refresh) {}

    public record Profile(
            UUID userId, UUID merchantId, String email, String businessName, Set<String> roles) {}

    public AuthService(JdbcTemplate jdbc, Audit audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional
    public Profile register(String email, String password, String businessName) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72 || businessName.isBlank())
            throw new IllegalArgumentException("Invalid credentials or business name");
        var user = UUID.randomUUID();
        var merchant = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO users(id,email,password_hash) VALUES (?,?,?)",
                user,
                email.strip().toLowerCase(Locale.ROOT),
                encoder.encode(password));
        jdbc.update(
                "INSERT INTO merchants(id,business_name) VALUES (?,?)",
                merchant,
                businessName.strip());
        jdbc.update(
                "INSERT INTO merchant_memberships(user_id,merchant_id) VALUES (?,?)",
                user,
                merchant);
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES (?,'MERCHANT')", user);
        audit.record(merchant, user, "merchant.registered", merchant);
        return profile(user);
    }

    @Transactional
    public Tokens login(String email, String password) {
        var rows =
                jdbc.query(
                        "SELECT u.id,u.password_hash FROM users u JOIN merchant_memberships mm ON"
                                + " mm.user_id=u.id JOIN merchants m ON m.id=mm.merchant_id WHERE"
                                + " u.email=? AND m.status='ACTIVE'",
                        (rs, n) ->
                                Map.entry(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("password_hash")),
                        email.strip().toLowerCase(Locale.ROOT));
        String encoded = rows.isEmpty() ? dummy : rows.getFirst().getValue();
        boolean matches =
                password.getBytes(StandardCharsets.UTF_8).length <= 72
                        && encoder.matches(password, encoded);
        if (rows.isEmpty() || !matches)
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
        return createSession(rows.getFirst().getKey());
    }

    @Transactional
    public Tokens createSession(UUID user) {
        var tokens = new Tokens(Secrets.token(), Secrets.token());
        jdbc.update(
                "INSERT INTO"
                    + " auth_sessions(id,user_id,access_hash,refresh_hash,access_expires_at,refresh_expires_at)"
                    + " VALUES (?,?,?,?,now()+interval '30 minutes',now()+interval '7 days')",
                UUID.randomUUID(),
                user,
                Secrets.hash(tokens.access()),
                Secrets.hash(tokens.refresh()));
        var p = profile(user);
        audit.record(p.merchantId(), user, "session.created", user);
        return tokens;
    }

    @Transactional
    public Tokens refresh(String rawRefresh) {
        if (rawRefresh == null) throw ApiException.unauthorized();
        var ids =
                jdbc.query(
                        "SELECT s.id FROM auth_sessions s JOIN merchant_memberships mm ON"
                            + " mm.user_id=s.user_id JOIN merchants m ON m.id=mm.merchant_id WHERE"
                            + " refresh_hash=? AND revoked_at IS NULL AND refresh_expires_at>now()"
                            + " AND m.status='ACTIVE' FOR UPDATE OF s",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        Secrets.hash(rawRefresh));
        if (ids.isEmpty()) throw ApiException.unauthorized();
        var tokens = new Tokens(Secrets.token(), Secrets.token());
        jdbc.update(
                "UPDATE auth_sessions SET"
                        + " access_hash=?,refresh_hash=?,access_expires_at=LEAST(now()+interval '30"
                        + " minutes',refresh_expires_at) WHERE id=?",
                Secrets.hash(tokens.access()),
                Secrets.hash(tokens.refresh()),
                ids.getFirst());
        return tokens;
    }

    public void logout(String access, String refresh) {
        jdbc.update(
                "UPDATE auth_sessions SET revoked_at=now() WHERE access_hash=? OR refresh_hash=?",
                Secrets.hash(access == null ? "" : access),
                Secrets.hash(refresh == null ? "" : refresh));
    }

    public MerchantPrincipal authenticateSession(String token) {
        if (token == null || token.length() > 100) return null;
        var users =
                jdbc.query(
                        "SELECT s.user_id FROM auth_sessions s JOIN merchant_memberships mm ON"
                            + " mm.user_id=s.user_id JOIN merchants m ON m.id=mm.merchant_id WHERE"
                            + " s.access_hash=? AND s.revoked_at IS NULL AND"
                            + " s.access_expires_at>now() AND s.refresh_expires_at>now() AND"
                            + " m.status='ACTIVE'",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        Secrets.hash(token));
        if (users.isEmpty()) return null;
        var p = profile(users.getFirst());
        return new MerchantPrincipal(p.userId(), p.merchantId(), p.roles(), false);
    }

    public MerchantPrincipal authenticateKey(String token) {
        if (token == null || token.length() > 100) return null;
        var merchants =
                jdbc.query(
                        "SELECT k.merchant_id FROM merchant_api_keys k JOIN merchants m ON"
                            + " m.id=k.merchant_id WHERE k.key_hash=? AND k.revoked_at IS NULL AND"
                            + " m.status='ACTIVE'",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        Secrets.hash(token));
        return merchants.isEmpty()
                ? null
                : new MerchantPrincipal(null, merchants.getFirst(), Set.of("MERCHANT"), true);
    }

    public Profile profile(UUID user) {
        return jdbc.queryForObject(
                "SELECT u.id,u.email,m.id merchant_id,m.business_name FROM users u JOIN"
                        + " merchant_memberships mm ON mm.user_id=u.id JOIN merchants m ON"
                        + " m.id=mm.merchant_id WHERE u.id=?",
                (rs, n) ->
                        new Profile(
                                user,
                                rs.getObject("merchant_id", UUID.class),
                                rs.getString("email"),
                                rs.getString("business_name"),
                                roles(user)),
                user);
    }

    private Set<String> roles(UUID user) {
        return Set.copyOf(
                jdbc.query(
                        "SELECT role FROM user_roles WHERE user_id=?",
                        (rs, n) -> rs.getString(1),
                        user));
    }
}
