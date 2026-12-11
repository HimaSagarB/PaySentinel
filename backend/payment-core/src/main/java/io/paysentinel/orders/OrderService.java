package io.paysentinel.orders;

import com.fasterxml.jackson.databind.*;

import io.paysentinel.identity.*;
import io.paysentinel.money.Money;
import io.paysentinel.platform.*;

import jakarta.validation.constraints.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class OrderService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Audit audit;

    public OrderService(JdbcTemplate jdbc, ObjectMapper mapper, Audit audit) {
        this.jdbc = jdbc;
        this.mapper = mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.audit = audit;
    }

    public record CreateOrder(
            @NotBlank @Size(max = 128) String merchantReference,
            @Min(1) @Max(Money.MAX_PAISE) long amountPaise,
            @NotNull @Pattern(regexp = "INR") String currency,
            @NotNull @Size(max = 500) String description,
            @NotNull @Size(max = 20) Map<String, Object> metadata,
            @Min(60) @Max(86400) int expiresInSeconds) {}

    public record OrderView(
            UUID id,
            UUID merchantId,
            String merchantReference,
            long amountPaise,
            String currency,
            String description,
            Map<String, Object> metadata,
            String status,
            OffsetDateTime createdAt,
            OffsetDateTime expiresAt) {}

    public record Page<T>(List<T> items, long total, int limit, int offset) {}

    @Transactional
    public OrderView create(MerchantPrincipal p, String key, CreateOrder request) {
        if (key == null || !key.matches("[!-~]{8,200}"))
            throw new IllegalArgumentException(
                    "Idempotency-Key must contain 8-200 visible ASCII characters");
        String metadata = json(request.metadata());
        if (metadata.length() > 4096) throw new IllegalArgumentException("Metadata too large");
        String hash = Secrets.hash(json(request));
        jdbc.update(
                "INSERT INTO"
                    + " idempotency_records(id,merchant_id,operation_scope,idempotency_key,request_hash,status,retain_until)"
                    + " VALUES (?,?,'order.create',?,?,'PROCESSING',now()+interval '30 days') ON"
                    + " CONFLICT(merchant_id,operation_scope,idempotency_key) DO NOTHING",
                UUID.randomUUID(),
                p.merchantId(),
                key,
                hash);
        var record =
                jdbc.queryForMap(
                        "SELECT * FROM idempotency_records WHERE merchant_id=? AND"
                            + " operation_scope='order.create' AND idempotency_key=? FOR UPDATE",
                        p.merchantId(),
                        key);
        if (!record.get("request_hash").equals(hash))
            throw ApiException.conflict("Idempotency key was used with different content");
        if (record.get("status").equals("COMPLETED")) {
            try {
                return mapper.readValue(record.get("safe_response").toString(), OrderView.class);
            } catch (Exception e) {
                throw new IllegalStateException("Stored order response invalid", e);
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO"
                    + " orders(id,merchant_id,merchant_reference,amount_paise,currency,description,metadata,expires_at)"
                    + " VALUES (?,?,?,?,?,?,?::jsonb,now()+make_interval(secs=>?))",
                id,
                p.merchantId(),
                request.merchantReference(),
                request.amountPaise(),
                request.currency(),
                request.description(),
                metadata,
                request.expiresInSeconds());
        var result = find(id, p.merchantId(), false);
        jdbc.update(
                "UPDATE idempotency_records SET"
                    + " status='COMPLETED',resource_id=?,response_status=201,safe_response=?::jsonb,completed_at=now()"
                    + " WHERE id=?",
                id,
                json(result),
                record.get("id"));
        audit.record(p.merchantId(), p.userId(), "order.created", id);
        jdbc.update(
                """
                INSERT INTO outbox_events(id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,payload,correlation_id,traceparent)
                VALUES (?,?,'order',?,0,'order.created',?::jsonb,?,?)
                """,
                UUID.randomUUID(),
                p.merchantId(),
                id,
                json(
                        Map.of(
                                "orderId",
                                id,
                                "merchantId",
                                p.merchantId(),
                                "amountPaise",
                                request.amountPaise(),
                                "currency",
                                request.currency())),
                audit.correlationId(),
                audit.traceparent());
        return result;
    }

    public OrderView find(UUID id, UUID merchant, boolean lock) {
        var rows =
                jdbc.query(
                        "SELECT * FROM orders WHERE id=? AND merchant_id=?"
                                + (lock ? " FOR UPDATE" : ""),
                        (rs, n) -> {
                            try {
                                return new OrderView(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("merchant_id", UUID.class),
                                        rs.getString("merchant_reference"),
                                        rs.getLong("amount_paise"),
                                        rs.getString("currency").strip(),
                                        rs.getString("description"),
                                        mapper.readValue(
                                                rs.getString("metadata"),
                                                mapper.getTypeFactory()
                                                        .constructMapType(
                                                                Map.class,
                                                                String.class,
                                                                Object.class)),
                                        rs.getString("status"),
                                        rs.getObject("created_at", OffsetDateTime.class),
                                        rs.getObject("expires_at", OffsetDateTime.class));
                            } catch (Exception e) {
                                throw new IllegalStateException("Stored order invalid", e);
                            }
                        },
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }

    public Page<OrderView> list(UUID merchant, int limit, int offset) {
        validatePage(limit, offset);
        var ids =
                jdbc.query(
                        "SELECT id FROM orders WHERE merchant_id=? ORDER BY created_at DESC,id"
                                + " LIMIT ? OFFSET ?",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        merchant,
                        limit,
                        offset);
        return new Page<>(
                ids.stream().map(id -> find(id, merchant, false)).toList(),
                jdbc.queryForObject(
                        "SELECT count(*) FROM orders WHERE merchant_id=?", Long.class, merchant),
                limit,
                offset);
    }

    @Transactional
    public OrderView cancel(MerchantPrincipal p, UUID id) {
        var order = find(id, p.merchantId(), true);
        if (!order.status().equals("CREATED"))
            throw ApiException.conflict("Only an unstarted order can be cancelled");
        jdbc.update("UPDATE orders SET status='CANCELLED',version=version+1 WHERE id=?", id);
        audit.record(p.merchantId(), p.userId(), "order.cancelled", id);
        return find(id, p.merchantId(), false);
    }

    public static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0 || offset > 10000)
            throw new IllegalArgumentException("Invalid pagination");
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid JSON", e);
        }
    }
}
