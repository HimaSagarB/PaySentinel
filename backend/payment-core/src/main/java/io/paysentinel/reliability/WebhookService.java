package io.paysentinel.reliability;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;
import io.paysentinel.platform.ApiException;
import io.paysentinel.platform.Audit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.OffsetDateTime;
import java.util.*;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

@Service
public class WebhookService {
    private static final Set<String> EVENTS =
            Set.of(
                    "order.created",
                    "payment.processing",
                    "payment.authorized",
                    "payment.captured",
                    "payment.failed",
                    "payment.unknown",
                    "payment.recovered",
                    "refund.requested",
                    "refund.succeeded",
                    "refund.failed",
                    "settlement.created",
                    "settlement.completed",
                    "reconciliation.discrepancy_detected",
                    "remittance.completed",
                    "reconciliation.completed");
    private final JdbcTemplate jdbc;
    private final Audit audit;
    private final byte[] encryptionKey;
    private final boolean allowLoopback;
    private final boolean allowLabReceiver;
    private final SecureRandom random = new SecureRandom();

    WebhookService(
            JdbcTemplate jdbc,
            Audit audit,
            @Value("${app.webhooks.encryption-key}") String key,
            @Value("${app.webhooks.allow-loopback:false}") boolean allowLoopback,
            @Value("${app.webhooks.allow-lab-receiver:false}") boolean allowLabReceiver)
            throws Exception {
        this.jdbc = jdbc;
        this.audit = audit;
        this.allowLoopback = allowLoopback;
        this.allowLabReceiver = allowLabReceiver;
        if (key.length() < 32)
            throw new IllegalArgumentException(
                    "Webhook encryption key must be at least 32 characters");
        this.encryptionKey =
                MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
    }

    public record Endpoint(
            UUID id,
            String url,
            List<String> subscribedEvents,
            String status,
            int secretVersion,
            OffsetDateTime createdAt) {}

    public record Issued(Endpoint endpoint, String signingSecret) {}

    public void validateDestination(String value) {
        resolveDestination(value);
    }

    public record ResolvedDestination(URI uri, InetAddress[] addresses) {}

    public ResolvedDestination resolveDestination(String value) {
        try {
            URI uri = URI.create(value);
            if (uri.getRawUserInfo() != null
                    || uri.getRawFragment() != null
                    || uri.getRawQuery() != null
                    || uri.getHost() == null
                    || uri.getPath() != null && !uri.getPath().startsWith("/")
                    || value.length() > 500)
                throw new IllegalArgumentException("Invalid webhook URL");
            boolean local = uri.getHost().equals("127.0.0.1") || uri.getHost().equals("[::1]");
            if (local && allowLoopback && uri.getScheme().equals("http") && uri.getPort() > 0)
                return new ResolvedDestination(uri, InetAddress.getAllByName(uri.getHost()));
            if (allowLabReceiver
                    && uri.getHost().equals("lab-receiver")
                    && uri.getScheme().equals("http")
                    && uri.getPort() == 8088)
                return new ResolvedDestination(uri, InetAddress.getAllByName(uri.getHost()));
            if (!uri.getScheme().equals("https") || uri.getPort() != -1 && uri.getPort() != 443)
                throw new IllegalArgumentException(
                        "Webhook destination must use HTTPS on port 443");
            InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
            if (addresses.length == 0)
                throw new IllegalArgumentException("Webhook destination could not be resolved");
            for (InetAddress address : addresses)
                if (!isPublicAddress(address))
                    throw new IllegalArgumentException(
                            "Private webhook destination is not allowed");
            return new ResolvedDestination(uri, addresses);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Webhook destination could not be resolved", ex);
        }
    }

    static boolean isPublicAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) return false;
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int a = bytes[0] & 255, b = bytes[1] & 255;
            return a != 0 && a != 10 && a != 127 && a < 224
                    && !(a == 100 && b >= 64 && b <= 127)
                    && !(a == 169 && b == 254)
                    && !(a == 172 && b >= 16 && b <= 31)
                    && !(a == 192 && b == 168)
                    && !(a == 198 && (b == 18 || b == 19));
        }
        return bytes.length == 16 && (bytes[0] & 0xfe) != 0xfc;
    }

    @Transactional
    public Issued create(UUID merchant, UUID actor, String url, List<String> events) {
        validateDestination(url);
        if (events == null || events.isEmpty() || events.size() > 30 || !EVENTS.containsAll(events))
            throw new IllegalArgumentException("Select recognized webhook event types");
        UUID id = UUID.randomUUID();
        String secret = newSecret();
        jdbc.update(
                "INSERT INTO"
                    + " webhook_endpoints(id,merchant_id,url,subscribed_events,secret_ciphertext)"
                    + " VALUES (?,?,?,?::text[],?)",
                id,
                merchant,
                url,
                "{" + String.join(",", events) + "}",
                encrypt(secret));
        audit.record(merchant, actor, "webhook.endpoint.created", id);
        return new Issued(find(merchant, id), secret);
    }

    @Transactional
    public Issued rotate(UUID merchant, UUID actor, UUID id) {
        String secret = newSecret();
        if (jdbc.update(
                        "UPDATE webhook_endpoints SET"
                            + " secret_ciphertext=?,secret_version=secret_version+1,updated_at=now()"
                            + " WHERE id=? AND merchant_id=?",
                        encrypt(secret),
                        id,
                        merchant)
                != 1) throw ApiException.missing();
        audit.record(merchant, actor, "webhook.secret.rotated", id);
        return new Issued(find(merchant, id), secret);
    }

    @Transactional
    public Endpoint disable(UUID merchant, UUID actor, UUID id) {
        if (jdbc.update(
                        "UPDATE webhook_endpoints SET status='DISABLED',updated_at=now() WHERE id=?"
                                + " AND merchant_id=?",
                        id,
                        merchant)
                != 1) throw ApiException.missing();
        audit.record(merchant, actor, "webhook.endpoint.disabled", id);
        return find(merchant, id);
    }

    public Endpoint find(UUID merchant, UUID id) {
        var rows =
                jdbc.query(
                        "SELECT id,url,subscribed_events,status,secret_version,created_at FROM"
                                + " webhook_endpoints WHERE id=? AND merchant_id=?",
                        (rs, n) ->
                                new Endpoint(
                                        rs.getObject(1, UUID.class),
                                        rs.getString(2),
                                        Arrays.asList((String[]) rs.getArray(3).getArray()),
                                        rs.getString(4),
                                        rs.getInt(5),
                                        rs.getObject(6, OffsetDateTime.class)),
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }

    public List<Endpoint> list(UUID merchant) {
        return jdbc.query(
                "SELECT id FROM webhook_endpoints WHERE merchant_id=? ORDER BY created_at DESC,id",
                (rs, n) -> find(merchant, rs.getObject(1, UUID.class)),
                merchant);
    }

    public String secret(UUID endpoint) {
        String ciphertext =
                jdbc.queryForObject(
                        "SELECT secret_ciphertext FROM webhook_endpoints WHERE id=?",
                        String.class,
                        endpoint);
        return decrypt(ciphertext);
    }

    private String newSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String encrypt(String secret) {
        try {
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(encryptionKey, "AES"),
                    new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[nonce.length + encrypted.length];
            System.arraycopy(nonce, 0, combined, 0, nonce.length);
            System.arraycopy(encrypted, 0, combined, nonce.length, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("Webhook secret encryption failed", e);
        }
    }

    private String decrypt(String stored) {
        try {
            byte[] combined = Base64.getDecoder().decode(stored);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    new SecretKeySpec(encryptionKey, "AES"),
                    new GCMParameterSpec(128, Arrays.copyOfRange(combined, 0, 12)));
            return new String(
                    cipher.doFinal(combined, 12, combined.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Webhook secret decryption failed", e);
        }
    }

    public static String signature(String secret, String timestamp, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8));
            return "v1=" + HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Webhook signing failed", e);
        }
    }
}

@RestController
class WebhookController {
    private final WebhookService service;
    private final WebhookDeliveryWorker deliveries;

    WebhookController(WebhookService service, WebhookDeliveryWorker deliveries) {
        this.service = service;
        this.deliveries = deliveries;
    }

    record Create(@NotBlank String url, @NotEmpty List<String> eventTypes) {}

    @PostMapping("/api/v1/webhooks/endpoints")
    WebhookService.Issued create(
            @AuthenticationPrincipal MerchantPrincipal p, @Valid @RequestBody Create body) {
        return service.create(p.merchantId(), p.userId(), body.url(), body.eventTypes());
    }

    @GetMapping("/api/v1/webhooks/endpoints")
    List<WebhookService.Endpoint> list(@AuthenticationPrincipal MerchantPrincipal p) {
        return service.list(p.merchantId());
    }

    @PostMapping("/api/v1/webhooks/endpoints/{id}/rotate")
    WebhookService.Issued rotate(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return service.rotate(p.merchantId(), p.userId(), id);
    }

    @PostMapping("/api/v1/webhooks/endpoints/{id}/disable")
    WebhookService.Endpoint disable(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return service.disable(p.merchantId(), p.userId(), id);
    }

    @GetMapping("/api/v1/webhooks/deliveries")
    OrderService.Page<Map<String, Object>> deliveries(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return deliveries.list(p.merchantId(), limit, offset);
    }

    @GetMapping("/api/v1/webhooks/deliveries/{id}/attempts")
    List<Map<String, Object>> attempts(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return deliveries.attempts(p.merchantId(), id);
    }

    @PostMapping("/api/v1/webhooks/deliveries/{id}/replay")
    Map<String, Object> replay(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return deliveries.replay(p.merchantId(), p.userId(), id);
    }
}
