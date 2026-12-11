package io.paysentinel.identity;

import io.paysentinel.platform.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/merchants")
class ApiKeyController {
    private final JdbcTemplate jdbc;
    private final Audit audit;

    ApiKeyController(JdbcTemplate jdbc, Audit audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    record KeyRequest(@NotBlank @Size(max = 80) String name) {}

    record IssuedKey(UUID id, String name, String prefix, String secret) {}

    record Key(
            UUID id,
            String name,
            String prefix,
            OffsetDateTime createdAt,
            OffsetDateTime revokedAt) {}

    @GetMapping("/me")
    Map<String, Object> merchant(@AuthenticationPrincipal MerchantPrincipal p) {
        return jdbc.queryForObject(
                "SELECT business_name,status FROM merchants WHERE id=?",
                (rs, n) ->
                        Map.of(
                                "id",
                                p.merchantId(),
                                "businessName",
                                rs.getString(1),
                                "status",
                                rs.getString(2)),
                p.merchantId());
    }

    @GetMapping("/api-keys")
    List<Key> list(@AuthenticationPrincipal MerchantPrincipal p) {
        return jdbc.query(
                "SELECT * FROM merchant_api_keys WHERE merchant_id=? ORDER BY created_at DESC",
                (rs, n) ->
                        new Key(
                                rs.getObject("id", UUID.class),
                                rs.getString("name"),
                                rs.getString("key_prefix"),
                                rs.getObject("created_at", OffsetDateTime.class),
                                rs.getObject("revoked_at", OffsetDateTime.class)),
                p.merchantId());
    }

    @PostMapping("/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    IssuedKey create(
            @AuthenticationPrincipal MerchantPrincipal p, @Valid @RequestBody KeyRequest body) {
        return issue(p, body.name());
    }

    @DeleteMapping("/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void revoke(@AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        if (jdbc.update(
                        "UPDATE merchant_api_keys SET revoked_at=coalesce(revoked_at,now()) WHERE"
                                + " id=? AND merchant_id=?",
                        id,
                        p.merchantId())
                == 0) throw ApiException.missing();
        audit.record(p.merchantId(), p.userId(), "api_key.revoked", id);
    }

    @PostMapping("/api-keys/{id}/rotate")
    @Transactional
    IssuedKey rotate(@AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        var names =
                jdbc.query(
                        "SELECT name FROM merchant_api_keys WHERE id=? AND merchant_id=? AND"
                                + " revoked_at IS NULL FOR UPDATE",
                        (rs, n) -> rs.getString(1),
                        id,
                        p.merchantId());
        if (names.isEmpty()) throw ApiException.missing();
        revoke(p, id);
        return issue(p, names.getFirst());
    }

    private IssuedKey issue(MerchantPrincipal p, String name) {
        var id = UUID.randomUUID();
        var secret = "ps_test_" + Secrets.token();
        var prefix = secret.substring(0, 16);
        jdbc.update(
                "INSERT INTO merchant_api_keys(id,merchant_id,name,key_prefix,key_hash) VALUES"
                        + " (?,?,?,?,?)",
                id,
                p.merchantId(),
                name,
                prefix,
                Secrets.hash(secret));
        audit.record(p.merchantId(), p.userId(), "api_key.created", id);
        return new IssuedKey(id, name, prefix, secret);
    }
}
