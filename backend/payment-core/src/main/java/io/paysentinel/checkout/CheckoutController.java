package io.paysentinel.checkout;

import io.paysentinel.identity.*;
import io.paysentinel.orders.OrderService;
import io.paysentinel.payments.*;
import io.paysentinel.platform.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
class CheckoutController {
    private final JdbcTemplate jdbc;
    private final OrderService orders;
    private final PaymentStore payments;
    private final PaymentService service;
    private final String frontend;
    private final Audit audit;
    private final Intelligence ai;
    private final LlmAssistant llm;

    CheckoutController(
            JdbcTemplate jdbc,
            OrderService orders,
            PaymentStore payments,
            PaymentService service,
            Audit audit, Intelligence ai, LlmAssistant llm,
            @Value("${app.frontend.url:http://127.0.0.1:5173}") String frontend) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.payments = payments;
        this.service = service;
        this.frontend = frontend;
        this.audit = audit;
        this.ai = ai;
        this.llm = llm;
    }

    record Session(UUID id, String checkoutUrl, OffsetDateTime expiresAt) {}

    record Scope(UUID merchant, UUID order) {}

    record Checkout(
            OrderService.OrderView order,
            String businessName,
            List<PaymentStore.Payment> payments) {}

    record Pay(
            @NotNull @Pattern(regexp = "UPI|CARD") String method,
            @NotBlank @Size(max = 40) String instrument) {}

    @PostMapping("/orders/{id}/checkout-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Session create(@AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        var order = orders.find(id, p.merchantId(), true);
        if (!Set.of("CREATED", "PAYMENT_PENDING").contains(order.status())
                || !order.expiresAt().isAfter(OffsetDateTime.now()))
            throw ApiException.conflict("Order is no longer payable");
        String token = Secrets.token();
        var session = UUID.randomUUID();
        var expiry = OffsetDateTime.now().plusMinutes(15);
        if (order.expiresAt().isBefore(expiry)) expiry = order.expiresAt();
        jdbc.update(
                "INSERT INTO checkout_sessions(id,merchant_id,order_id,token_hash,expires_at)"
                        + " VALUES (?,?,?,?,?)",
                session,
                p.merchantId(),
                id,
                Secrets.hash(token),
                expiry);
        audit.record(p.merchantId(), p.userId(), "checkout.created", session);
        return new Session(session, frontend + "/checkout#token=" + token, expiry);
    }

    @GetMapping("/checkout")
    Checkout view(@RequestHeader("X-Checkout-Token") String token) {
        var s = scope(token);
        var order = orders.find(s.order(), s.merchant(), false);
        return new Checkout(
                order,
                jdbc.queryForObject(
                        "SELECT business_name FROM merchants WHERE id=?",
                        String.class,
                        s.merchant()),
                payments.forOrder(s.order(), s.merchant()));
    }

    @PostMapping("/checkout/payments/{id}/advice")
    @Transactional
    Map<String,Object> advice(@RequestHeader("X-Checkout-Token") String token, @PathVariable UUID id) {
        var s = scope(token);
        var order = orders.find(s.order(), s.merchant(), true);
        var history = payments.forOrder(s.order(), s.merchant());
        if (!order.status().equals("CREATED") || !order.expiresAt().isAfter(OffsetDateTime.now())
                || history.isEmpty() || !history.getFirst().id().equals(id)
                || history.stream().anyMatch(p -> !p.state().equals("FAILED")))
            throw ApiException.conflict("Only the latest definitive failure is eligible");
        if (!ai.ready()) return Map.of("recommendation","MANUAL","model","rules");
        var last = history.getFirst();
        double health = jdbc.queryForObject("""
            SELECT (count(*) FILTER(WHERE state='CAPTURED')+3.0)/(count(*)+5)
            FROM (SELECT state FROM payments WHERE merchant_id=? AND method=?
                  AND state IN ('FAILED','CAPTURED') AND created_at>=now()-interval '1 hour'
                  ORDER BY created_at DESC LIMIT 100) recent
            """,Double.class,s.merchant(),last.method());
        double[] scores = ai.rank(health,last.amountPaise(),history.size(),last.method());
        String choice = history.size() >= 4 || scores[2] >= Math.max(scores[0],scores[1]) ?
                "STOP" : scores[1] > scores[0] ? "SWITCH" : "WAIT";
        jdbc.update("""
            INSERT INTO recovery_advice(payment_id,model,health,attempts,retry,alternative,organic,recommendation)
            VALUES (?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
            """,id,ai.version(),health,history.size(),scores[0],scores[1],scores[2],choice);
        if (history.size() >= 2) {
            jdbc.update("""
                INSERT INTO sentinel_alerts(id,merchant_id,ref_id,alert_type,severity,channel,payload)
                VALUES (?,?,?,?,?,?,jsonb_build_object(
                    'orderId',?::text, 'paymentId',?::text, 'attempts',?::int, 'amountPaise',?::bigint,
                    'integrationTarget','Paytm UPI Circle primary holder notification',
                    'synthetic',true))
                """, UUID.randomUUID(), s.merchant(), id, "GUARDIAN_ALERT", "MEDIUM", "UPI_CIRCLE_HOOK",
                    s.order().toString(), id.toString(), history.size(), last.amountPaise());
        }
        return jdbc.queryForMap("SELECT * FROM recovery_advice WHERE payment_id=?",id);
    }

    @GetMapping("/checkout/payments/{id}/timeline")
    List<Map<String, Object>> timeline(@RequestHeader("X-Checkout-Token") String token,
                                       @PathVariable UUID id) {
        var s = scope(token);
        var payment = payments.find(id, s.merchant());
        if (!payment.orderId().equals(s.order())) throw ApiException.missing();
        return payments.timeline(id, s.merchant()).stream().map(row -> {
            var event = new HashMap<String, Object>();
            event.put("state", row.get("to_state"));
            event.put("reason", row.get("reason"));
            event.put("createdAt", row.get("created_at"));
            return (Map<String, Object>) event;
        }).toList();
    }

    record Question(@NotBlank @Size(max=500) String question, @Size(max=10) String language) {}

    @PostMapping("/checkout/payments/{id}/assistant")
    LlmAssistant.Answer explain(@RequestHeader("X-Checkout-Token") String token,
            @PathVariable UUID id,@Valid @RequestBody Question request) {
        var s=scope(token);
        var payment=payments.find(id,s.merchant());
        if (!payment.orderId().equals(s.order())) throw ApiException.missing();
        var evidence=new ArrayList<LlmAssistant.Evidence>();
        evidence.add(new LlmAssistant.Evidence("payment","PAYMENT_SNAPSHOT",Map.of(
                "id",payment.id(),"state",payment.state(),"method",payment.method(),"amountPaise",payment.amountPaise())));
        evidence.add(new LlmAssistant.Evidence("timeline", "RECORDED_STATE_TRANSITIONS",
                payments.timeline(id, s.merchant()).stream()
                        .map(row -> Map.of("state", row.get("to_state"), "reason", row.get("reason")))
                        .toList()));
        evidence.add(new LlmAssistant.Evidence("safety","APPLICATION_POLICY",
                "FAILED means a definitive gateway failure, not an unresolved gateway outcome. UNKNOWN, PROCESSING and CAPTURE_PENDING are unresolved and require original-provider verification before any new attempt. Never promise no bank debit solely from a failed gateway record. All actions require current backend checks and customer confirmation."));
        var advice=jdbc.queryForList("SELECT model,recommendation,alternative,retry,organic FROM recovery_advice WHERE payment_id=?",id);
        if (!advice.isEmpty()) { var details=new HashMap<String,Object>(advice.getFirst()); details.put("alternativeMethod",payment.method().equals("UPI") ? "CARD" : "UPI"); details.put("definitions","SWITCH selects alternativeMethod. alternative estimates completion after switching; retry estimates completion after waiting and retrying the same method; organic estimates completion without prompting. All are synthetic model estimates, not guarantees. Actual eligibility is checked again by the backend."); evidence.add(new LlmAssistant.Evidence("advice","HISTORICAL_SYNTHETIC_MODEL_ESTIMATE",details)); }
        return llm.ask("Explain the payment snapshot and advice, if present, in simple language. Do not authorize an action. Use EXPLAIN as recommendation. Advice is historical; payment status may change after this snapshot.",request.question(),evidence,LlmAssistant.normalizeLanguage(request.language()));
    }

    @PostMapping("/checkout/payments")
    ResponseEntity<PaymentStore.Payment> pay(
            jakarta.servlet.http.HttpServletRequest request,
            @RequestHeader("X-Checkout-Token") String token,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Pay req) {
        var s = scope(token);
        return result(
                service.pay(
                        s.merchant(),
                        s.order(),
                        req.method(),
                        req.instrument(),
                        key,
                        request.getRemoteAddr()));
    }

    @PostMapping("/checkout/payments/{id}/recheck")
    ResponseEntity<PaymentStore.Payment> recheck(
            @RequestHeader("X-Checkout-Token") String token, @PathVariable UUID id) {
        var s = scope(token);
        var payment = payments.find(id, s.merchant());
        if (!payment.orderId().equals(s.order())) throw ApiException.missing();
        return result(service.recheck(s.merchant(), id));
    }

    private ResponseEntity<PaymentStore.Payment> result(PaymentStore.Payment p) {
        boolean unresolved = Set.of("UNKNOWN", "PROCESSING", "CAPTURE_PENDING").contains(p.state());
        if (unresolved) {
            jdbc.update("""
                INSERT INTO sentinel_alerts(id,merchant_id,ref_id,alert_type,severity,channel,payload)
                VALUES (?,?,?,?,?,?,jsonb_build_object(
                    'orderId',?::text, 'paymentId',?::text, 'state',?::text, 'amountPaise',?::bigint,
                    'integrationTarget','Paytm UPI Circle primary holder notification',
                    'synthetic',true))
                """, UUID.randomUUID(), p.merchantId(), p.id(), "GUARDIAN_ALERT", "HIGH", "UPI_CIRCLE_HOOK",
                    p.orderId().toString(), p.id().toString(), p.state(), p.amountPaise());
        }
        return ResponseEntity.status(unresolved ? 202 : 200).body(p);
    }

    private Scope scope(String token) {
        if (token.length() > 100) throw ApiException.missing();
        var rows =
                jdbc.query(
                        "SELECT cs.merchant_id,cs.order_id FROM checkout_sessions cs JOIN merchants"
                                + " m ON m.id=cs.merchant_id WHERE cs.token_hash=? AND"
                                + " cs.expires_at>now() AND m.status='ACTIVE'",
                        (rs, n) ->
                                new Scope(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
                        Secrets.hash(token));
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }
}

