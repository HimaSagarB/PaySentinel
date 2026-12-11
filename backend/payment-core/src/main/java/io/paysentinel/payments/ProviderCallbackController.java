package io.paysentinel.payments;

import io.paysentinel.platform.ApiException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import java.util.UUID;

/**
 * Provider callbacks are hints. Final financial state always comes from the original provider
 * query.
 */
@RestController
class ProviderCallbackController {
    private final PaymentStore store;
    private final PaymentService service;
    private final JdbcTemplate jdbc;
    private final byte[] token;

    ProviderCallbackController(
            PaymentStore store,
            PaymentService service,
            JdbcTemplate jdbc,
            @Value("${app.provider.token}") String token) {
        this.store = store;
        this.service = service;
        this.jdbc = jdbc;
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    record Callback(String observedState) {}

    @PostMapping("/api/v1/internal/provider-callbacks/{provider}/{payment}")
    PaymentStore.Payment callback(
            @RequestHeader("X-Provider-Token") String supplied,
            @PathVariable String provider,
            @PathVariable UUID payment,
            @RequestBody Callback body) {
        if (!MessageDigest.isEqual(token, supplied.getBytes(StandardCharsets.UTF_8)))
            throw ApiException.unauthorized();
        if (body == null
                || !Set.of("AUTHORIZED", "CAPTURED", "DECLINED").contains(body.observedState()))
            throw new IllegalArgumentException("Invalid callback state");
        var merchants =
                jdbc.query(
                        "SELECT merchant_id FROM payments WHERE id=?",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        payment);
        if (merchants.isEmpty()) throw ApiException.missing();
        var original = store.find(payment, merchants.getFirst());
        if (!original.providerCode().equals(provider)) throw ApiException.missing();
        return service.recheck(original.merchantId(), payment);
    }
}
