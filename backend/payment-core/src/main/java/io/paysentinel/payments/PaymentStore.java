package io.paysentinel.payments;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import io.paysentinel.identity.Secrets;
import io.paysentinel.money.Money;
import io.paysentinel.orders.OrderService;
import io.paysentinel.platform.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class PaymentStore {
    private final JdbcTemplate jdbc;
    private final OrderService orders;
    private final Audit audit;
    private final ObjectMapper mapper;
    private final int feeBasisPoints;
    private final ProviderRouter router;
    private final ObservationRegistry observations;

    public PaymentStore(
            JdbcTemplate jdbc,
            OrderService orders,
            Audit audit,
            ObjectMapper mapper,
            ProviderRouter router,
            ObservationRegistry observations,
            @Value("${app.fees.basis-points:200}") int feeBasisPoints) {
        if (feeBasisPoints < 0 || feeBasisPoints > 10000)
            throw new IllegalArgumentException("Invalid fee policy");
        this.jdbc = jdbc;
        this.orders = orders;
        this.audit = audit;
        this.mapper = mapper;
        this.router = router;
        this.observations = observations;
        this.feeBasisPoints = feeBasisPoints;
    }

    public record Payment(
            UUID id,
            UUID orderId,
            UUID merchantId,
            long amountPaise,
            String currency,
            String method,
            String instrument,
            String providerCode,
            String state,
            UUID providerReference,
            long version,
            OffsetDateTime createdAt,
            int accountingVersion,
            Integer feeBasisPoints,
            Long feePaise,
            UUID journalId) {}

    public record Reservation(Payment payment, boolean dispatch, boolean recovering) {}

    private record CanonicalPayment(UUID orderId, String method, String instrument) {}

    public Payment find(UUID id, UUID merchant) {
        var rows =
                jdbc.query(
                        """
                        SELECT p.*,j.id journal_id FROM payments p LEFT JOIN ledger_journals j
                         ON j.source_type='PAYMENT_CAPTURE' AND j.source_id=p.id AND j.status='POSTED'
                         WHERE p.id=? AND p.merchant_id=?
                        """,
                        (rs, n) ->
                                new Payment(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("order_id", UUID.class),
                                        rs.getObject("merchant_id", UUID.class),
                                        rs.getLong("amount_paise"),
                                        rs.getString("currency").strip(),
                                        rs.getString("method"),
                                        rs.getString("instrument"),
                                        rs.getString("provider_code"),
                                        rs.getString("state"),
                                        rs.getObject("provider_reference", UUID.class),
                                        rs.getLong("version"),
                                        rs.getObject("created_at", OffsetDateTime.class),
                                        rs.getInt("accounting_version"),
                                        rs.getObject("fee_basis_points", Integer.class),
                                        rs.getObject("fee_paise", Long.class),
                                        rs.getObject("journal_id", UUID.class)),
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }

    public List<Payment> forOrder(UUID order, UUID merchant) {
        return jdbc.query(
                "SELECT id FROM payments WHERE order_id=? AND merchant_id=? ORDER BY created_at"
                        + " DESC,id",
                (rs, n) -> find(rs.getObject(1, UUID.class), merchant),
                order,
                merchant);
    }

    public OrderService.Page<Payment> list(UUID merchant, int limit, int offset) {
        OrderService.validatePage(limit, offset);
        var rows =
                jdbc.query(
                        "SELECT id FROM payments WHERE merchant_id=? ORDER BY created_at DESC,id"
                                + " LIMIT ? OFFSET ?",
                        (rs, n) -> find(rs.getObject(1, UUID.class), merchant),
                        merchant,
                        limit,
                        offset);
        return new OrderService.Page<>(
                rows,
                jdbc.queryForObject(
                        "SELECT count(*) FROM payments WHERE merchant_id=?", Long.class, merchant),
                limit,
                offset);
    }

    @Transactional
    public Reservation reserve(
            UUID orderId, UUID merchant, String method, String instrument, String key) {
        validateInstrument(method, instrument);
        if (key == null || !key.matches("[!-~]{8,200}"))
            throw new IllegalArgumentException(
                    "Idempotency-Key must contain 8-200 visible ASCII characters");
        var order = orders.find(orderId, merchant, true);
        String hash = Secrets.hash(json(new CanonicalPayment(orderId, method, instrument)));
        // Atomically associate the durable key with the logical operation before any network call.
        jdbc.update(
                """
                INSERT INTO idempotency_records(id,merchant_id,operation_scope,idempotency_key,request_hash,status,retain_until)
                 VALUES (?,?,'payment.create',?,?,'PROCESSING',now()+interval '30 days')
                 ON CONFLICT(merchant_id,operation_scope,idempotency_key) DO NOTHING
                """,
                UUID.randomUUID(),
                merchant,
                key,
                hash);
        var record =
                jdbc.queryForMap(
                        "SELECT * FROM idempotency_records WHERE merchant_id=? AND"
                            + " operation_scope='payment.create' AND idempotency_key=? FOR UPDATE",
                        merchant,
                        key);
        if (!record.get("request_hash").equals(hash))
            throw ApiException.conflict("Idempotency key was used with different payment content");
        if (record.get("resource_id") != null) {
            if (record.get("status").equals("COMPLETED")) {
                try {
                    return new Reservation(
                            mapper.readValue(record.get("safe_response").toString(), Payment.class),
                            false,
                            false);
                } catch (Exception e) {
                    throw new IllegalStateException("Stored payment response invalid", e);
                }
            }
            var p = find((UUID) record.get("resource_id"), merchant);
            return new Reservation(p, claimExpired(p), true);
        }
        var active =
                forOrder(orderId, merchant).stream()
                        .filter(p -> !Set.of("FAILED", "CANCELLED").contains(p.state()))
                        .findFirst();
        if (active.isPresent()) {
            var p = active.get();
            if (!p.method().equals(method) || !Objects.equals(p.instrument(), instrument))
                throw ApiException.conflict("An existing payment blocks a different attempt");
            associate((UUID) record.get("id"), p.id());
            if (terminal(p)) completeIdempotency(p);
            return new Reservation(p, claimExpired(p), true);
        }
        if (!order.status().equals("CREATED") || !order.expiresAt().isAfter(OffsetDateTime.now()))
            throw ApiException.conflict("Order is no longer payable");
        UUID id = UUID.randomUUID();
        var choice = router.choose(merchant, method);
        long fee = Money.positive(order.amountPaise()).fee(feeBasisPoints).paise();
        jdbc.update(
                """
                INSERT INTO payments(id,merchant_id,order_id,amount_paise,currency,method,instrument,provider_code,state,
                    fee_basis_points,fee_paise,dispatch_lease_until) VALUES (?,?,?,?,?,?,?,?,'CREATED',?,?,now()+interval '30 seconds')
                """,
                id,
                merchant,
                orderId,
                order.amountPaise(),
                order.currency(),
                method,
                instrument,
                choice.providerCode(),
                feeBasisPoints,
                fee);
        router.record(merchant, id, choice);
        history(id, null, "CREATED", 0, "Payment operation and idempotency key reserved");
        transition(
                find(id, merchant),
                PaymentState.PROCESSING,
                false,
                "Provider authorization requested");
        jdbc.update(
                "UPDATE orders SET status='PAYMENT_PENDING',version=version+1 WHERE id=?", orderId);
        attempt(id, "AUTHORIZE");
        associate((UUID) record.get("id"), id);
        return new Reservation(find(id, merchant), true, false);
    }

    private boolean claimExpired(Payment p) {
        if (!Set.of("PROCESSING", "AUTHORIZED", "CAPTURE_PENDING").contains(p.state()))
            return false;
        return jdbc.update(
                        """
                        UPDATE payments SET dispatch_lease_until=now()+interval '30 seconds'
                         WHERE id=? AND state IN ('PROCESSING','AUTHORIZED','CAPTURE_PENDING')
                         AND (dispatch_lease_until IS NULL OR dispatch_lease_until<now())
                        """,
                        p.id())
                == 1;
    }

    @Transactional
    public boolean claimRecovery(UUID id, UUID merchant) {
        var p = lock(id, merchant);
        if (p.state().equals("UNKNOWN"))
            return jdbc.update(
                            "UPDATE payments SET dispatch_lease_until=now()+interval '30 seconds'"
                                    + " WHERE id=? AND (dispatch_lease_until IS NULL OR"
                                    + " dispatch_lease_until<now())",
                            id)
                    == 1;
        return claimExpired(p);
    }

    private void associate(UUID record, UUID payment) {
        jdbc.update("UPDATE idempotency_records SET resource_id=? WHERE id=?", payment, record);
    }

    @Transactional
    public Payment authorized(UUID id, UUID merchant, ProviderAdapter.Receipt receipt) {
        var p = lock(id, merchant);
        validateReceipt(p, receipt);
        if (terminal(p) || p.state().equals("CAPTURE_PENDING")) return p;
        if (!Set.of("PROCESSING", "UNKNOWN", "AUTHORIZED").contains(p.state())) return p;
        jdbc.update("UPDATE payments SET provider_reference=? WHERE id=?", receipt.reference(), id);
        completeAttempt(
                id,
                "AUTHORIZE",
                receipt.state().equals("DECLINED") ? "FAILED" : "SUCCEEDED",
                receipt.reference());
        if (receipt.state().equals("DECLINED")) {
            transition(
                    p, PaymentState.FAILED, true, "Provider definitively declined authorization");
            releaseOrder(p.orderId());
            return finish(id, merchant);
        }
        if (!receipt.state().equals("AUTHORIZED"))
            throw new IllegalArgumentException("Unexpected authorization receipt");
        if (!p.state().equals("AUTHORIZED"))
            transition(
                    p, PaymentState.AUTHORIZED, true, "Original provider authorization confirmed");
        transition(
                find(id, merchant),
                PaymentState.CAPTURE_PENDING,
                false,
                "Provider capture requested with stable operation key");
        attempt(id, "CAPTURE");
        return find(id, merchant);
    }

    @Transactional
    public Payment confirmed(UUID id, UUID merchant, ProviderAdapter.Receipt receipt) {
        var p = lock(id, merchant);
        validateReceipt(p, receipt);
        if (terminal(p)) return finish(id, merchant);
        if (!Set.of("CAPTURED", "DECLINED").contains(receipt.state())) return p;
        var target =
                receipt.state().equals("CAPTURED") ? PaymentState.CAPTURED : PaymentState.FAILED;
        if (p.state().equals("PROCESSING") && target == PaymentState.CAPTURED) {
            transition(
                    p,
                    PaymentState.UNKNOWN,
                    false,
                    "Original provider query observed a completed debit");
            p = find(id, merchant);
        }
        boolean recovered = p.state().equals("UNKNOWN");
        transition(p, target, true, "Original provider confirmed " + receipt.state());
        jdbc.update("UPDATE payments SET provider_reference=? WHERE id=?", receipt.reference(), id);
        completeAttempt(
                id,
                "CAPTURE",
                target == PaymentState.CAPTURED ? "SUCCEEDED" : "FAILED",
                receipt.reference());
        if (target == PaymentState.CAPTURED) {
            jdbc.update(
                    "UPDATE orders SET status='PAID',version=version+1 WHERE id=?", p.orderId());
            if (p.accountingVersion() == 1) {
                Observation.createNotStarted("paysentinel.ledger.capture", observations)
                        .observe(() -> jdbc.queryForObject(
                                "SELECT post_payment_capture(?,?)", UUID.class, id,
                                audit.correlationId()));
                jdbc.update("""
                        UPDATE outbox_events SET traceparent=?
                        WHERE aggregate_id=? AND event_type='payment.captured' AND traceparent IS NULL
                        """, audit.traceparent(), id);
            }
        } else releaseOrder(p.orderId());
        if (recovered)
            event(
                    p.merchantId(),
                    id,
                    p.version() + 1,
                    "payment.recovered",
                    Map.of(
                            "paymentId",
                            id,
                            "state",
                            target.name(),
                            "providerReference",
                            receipt.reference()));
        return finish(id, merchant);
    }

    private Payment finish(UUID id, UUID merchant) {
        jdbc.update("UPDATE payments SET dispatch_lease_until=NULL WHERE id=?", id);
        var result = find(id, merchant);
        completeIdempotency(result);
        return result;
    }

    private void completeIdempotency(Payment p) {
        if (!terminal(p)) return;
        jdbc.update(
                """
                UPDATE idempotency_records SET status='COMPLETED',response_status=200,safe_response=?::jsonb,completed_at=now()
                 WHERE merchant_id=? AND operation_scope='payment.create' AND resource_id=? AND status='PROCESSING'
                """,
                json(p),
                p.merchantId(),
                p.id());
    }

    @Transactional
    public Payment uncertain(UUID id, UUID merchant, String operation) {
        var p = lock(id, merchant);
        if (Set.of("PROCESSING", "CAPTURE_PENDING").contains(p.state())) {
            transition(
                    p,
                    PaymentState.UNKNOWN,
                    false,
                    "Provider confirmation unavailable; original operation requires recheck");
            completeAttempt(id, operation, "UNKNOWN", null);
        }
        jdbc.update("UPDATE payments SET dispatch_lease_until=NULL WHERE id=?", id);
        return find(id, merchant);
    }

    public List<Map<String, Object>> timeline(UUID id, UUID merchant) {
        find(id, merchant);
        return jdbc.queryForList(
                "SELECT from_state,to_state,aggregate_version,reason,correlation_id,created_at FROM"
                        + " payment_state_history WHERE payment_id=? ORDER BY aggregate_version",
                id);
    }

    private Payment lock(UUID id, UUID merchant) {
        var p = find(id, merchant);
        orders.find(p.orderId(), merchant, true);
        jdbc.queryForObject("SELECT id FROM payments WHERE id=? FOR UPDATE", UUID.class, id);
        return find(id, merchant);
    }

    private void validateReceipt(Payment p, ProviderAdapter.Receipt r) {
        if (r == null
                || r.reference() == null
                || !p.id().equals(r.paymentReference())
                || p.amountPaise() != r.amountPaise()
                || !p.currency().equals(r.currency())
                || !p.method().equals(r.method())
                || (p.providerReference() != null && !p.providerReference().equals(r.reference())))
            throw new IllegalArgumentException(
                    "Provider receipt does not match the original payment");
    }

    private void transition(Payment p, PaymentState target, boolean evidence, String reason) {
        PaymentState.valueOf(p.state()).transitionTo(target, evidence);
        if (jdbc.update(
                        "UPDATE payments SET state=?,version=version+1,updated_at=now() WHERE id=?"
                                + " AND version=?",
                        target.name(),
                        p.id(),
                        p.version())
                != 1) throw ApiException.conflict("Payment changed concurrently");
        history(p.id(), p.state(), target.name(), p.version() + 1, reason);
        audit.record(
                p.merchantId(), null, "payment." + target.name().toLowerCase(Locale.ROOT), p.id());
        String type = "payment." + target.name().toLowerCase(Locale.ROOT);
        if (Set.of("payment.processing", "payment.authorized", "payment.failed", "payment.unknown")
                .contains(type))
            event(
                    p.merchantId(),
                    p.id(),
                    p.version() + 1,
                    type,
                    Map.of("paymentId", p.id(), "orderId", p.orderId(), "state", target.name()));
    }

    private void event(UUID merchant, UUID payment, long version, String type, Object payload) {
        jdbc.update(
                """
                INSERT INTO outbox_events(id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,payload,correlation_id,traceparent)
                VALUES (?,?,'payment',?,?,?,?::jsonb,?,?)
                """,
                UUID.randomUUID(),
                merchant,
                payment,
                version,
                type,
                json(payload),
                audit.correlationId(),
                audit.traceparent());
    }

    private void history(UUID id, String from, String to, long version, String reason) {
        jdbc.update(
                "INSERT INTO"
                    + " payment_state_history(id,payment_id,from_state,to_state,aggregate_version,reason,correlation_id)"
                    + " VALUES (?,?,?,?,?,?,?)",
                UUID.randomUUID(),
                id,
                from,
                to,
                version,
                reason,
                audit.correlationId());
    }

    private void attempt(UUID payment, String operation) {
        jdbc.update(
                "INSERT INTO"
                    + " payment_attempts(id,payment_id,provider,operation,provider_operation_key,outcome)"
                    + " VALUES (?,?,?,?,?,'PENDING') ON CONFLICT(provider_operation_key) DO"
                    + " NOTHING",
                UUID.randomUUID(),
                payment,
                jdbc.queryForObject(
                        "SELECT provider_code FROM payments WHERE id=?", String.class, payment),
                operation,
                RoutedProvider.key(operation.toLowerCase(Locale.ROOT), payment));
    }

    private void completeAttempt(UUID id, String operation, String outcome, UUID reference) {
        jdbc.update(
                "UPDATE payment_attempts SET"
                        + " outcome=?,provider_reference=coalesce(?,provider_reference) WHERE"
                        + " payment_id=? AND operation=?",
                outcome,
                reference == null ? null : reference.toString(),
                id,
                operation);
    }

    private void releaseOrder(UUID id) {
        jdbc.update("UPDATE orders SET status='CREATED',version=version+1 WHERE id=?", id);
    }

    private boolean terminal(Payment p) {
        return Set.of("CAPTURED", "FAILED", "CANCELLED").contains(p.state());
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid payment JSON", e);
        }
    }

    private void validateInstrument(String method, String instrument) {
        if (method == null || instrument == null)
            throw new IllegalArgumentException("Missing instrument");
        String prefix = method.equals("UPI") ? "upi_" : "card_";
        if (!Set.of("UPI", "CARD").contains(method)
                || !Set.of(prefix + "success", prefix + "decline", prefix + "lost_response")
                        .contains(instrument))
            throw new IllegalArgumentException(
                    "Use a synthetic instrument matching the payment method");
    }
}
