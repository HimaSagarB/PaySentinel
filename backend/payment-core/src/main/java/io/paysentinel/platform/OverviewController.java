package io.paysentinel.platform;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/overview")
public class OverviewController {
    private final JdbcTemplate jdbc;

    public OverviewController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> overview(@AuthenticationPrincipal MerchantPrincipal principal) {
        UUID merchant = principal.merchantId();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("payments", jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE state='CAPTURED') AS successful,
                       count(*) FILTER (WHERE state='FAILED') AS failed,
                       count(*) FILTER (WHERE state IN ('CREATED','PROCESSING','AUTHORIZED','CAPTURE_PENDING','UNKNOWN')) AS pending,
                       coalesce(sum(amount_paise) FILTER (WHERE state='CAPTURED'),0) AS gross_captured_paise,
                       count(*) AS total
                FROM payments WHERE merchant_id=?
                """, merchant));
        result.put("refunds", jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE status='SUCCEEDED') AS successful,
                       coalesce(sum(amount_paise) FILTER (WHERE status='SUCCEEDED'),0) AS refunded_paise,
                       count(*) FILTER (WHERE status IN ('REQUESTED','RESERVED','PROCESSING','UNKNOWN')) AS pending
                FROM refunds WHERE merchant_id=?
                """, merchant));
        result.put("settlements", jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE status='COMPLETED') AS completed,
                       count(*) FILTER (WHERE status IN ('CREATED','RESERVED','PROCESSING','UNKNOWN')) AS pending,
                       coalesce(sum(amount_paise) FILTER (WHERE status='COMPLETED'),0) AS settled_paise
                FROM settlements WHERE merchant_id=?
                """, merchant));
        result.put("availableSettlementPaise", jdbc.queryForObject("""
                SELECT coalesce(sum(coalesce(b.credit_paise,0)-coalesce(b.debit_paise,0)),0)
                FROM ledger_accounts a LEFT JOIN balance_projections b ON b.account_id=a.id
                WHERE a.merchant_id=? AND a.code='MERCHANT_PAYABLE'
                """, Long.class, merchant));
        result.put("reconciliation", jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE status<>'RESOLVED') AS open_discrepancies,
                       coalesce(sum(affected_amount_paise) FILTER (WHERE status<>'RESOLVED'),0) AS affected_paise
                FROM reconciliation_discrepancies WHERE merchant_id=?
                """, merchant));
        return result;
    }

    @GetMapping("/payments/{id}/trace")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> trace(
            @AuthenticationPrincipal MerchantPrincipal principal, @PathVariable UUID id) {
        UUID merchant = principal.merchantId();
        var payment = jdbc.queryForList("""
                SELECT p.id,p.order_id,p.state,p.amount_paise,p.method,p.created_at,p.updated_at,
                       o.merchant_reference
                FROM payments p JOIN orders o ON o.id=p.order_id
                WHERE p.id=? AND p.merchant_id=?
                """, id, merchant);
        if (payment.isEmpty()) throw ApiException.missing();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("payment", payment.getFirst());
        result.put("risk", jdbc.queryForList("""
                SELECT d.decision,d.score,d.reasons::text AS reasons,d.created_at
                FROM risk_decisions d WHERE d.merchant_id=? AND d.order_id=?
                ORDER BY d.created_at,d.id
                """, merchant, payment.getFirst().get("order_id")));
        result.put("routing", jdbc.queryForList("""
                SELECT provider_code,strategy,reason,created_at FROM provider_routing_decisions
                WHERE merchant_id=? AND payment_id=?
                """, merchant, id));
        result.put("attempts", jdbc.queryForList("""
                SELECT a.id,a.provider,a.operation,a.outcome,a.provider_reference,a.created_at
                FROM payment_attempts a JOIN payments p ON p.id=a.payment_id
                WHERE a.payment_id=? AND p.merchant_id=? ORDER BY a.created_at,a.id
                """, id, merchant));
        result.put("states", jdbc.queryForList("""
                SELECT h.from_state,h.to_state,h.reason,h.correlation_id,h.created_at
                FROM payment_state_history h JOIN payments p ON p.id=h.payment_id
                WHERE h.payment_id=? AND p.merchant_id=? ORDER BY h.aggregate_version
                """, id, merchant));
        result.put("journals", jdbc.queryForList("""
                SELECT j.id,j.source_type,j.status,j.posted_at FROM ledger_journals j
                WHERE j.merchant_id=? AND (j.source_id=? OR j.source_id IN
                  (SELECT id FROM refunds WHERE payment_id=? AND merchant_id=?))
                ORDER BY j.created_at,j.id
                """, merchant, id, id, merchant));
        result.put("refunds", jdbc.queryForList("""
                SELECT id,amount_paise,status,provider_reference,created_at,updated_at FROM refunds
                WHERE merchant_id=? AND payment_id=? ORDER BY created_at,id
                """, merchant, id));
        result.put("events", jdbc.queryForList("""
                SELECT e.id,e.event_type,e.status,e.attempts,e.correlation_id,e.traceparent,e.created_at,e.published_at
                FROM outbox_events e WHERE e.merchant_id=? AND e.aggregate_id=?
                ORDER BY e.created_at,e.id
                """, merchant, id));
        result.put("webhooks", jdbc.queryForList("""
                SELECT d.id,d.status,d.attempts,d.last_status,d.last_error,d.created_at,d.delivered_at
                FROM webhook_deliveries d JOIN outbox_events e ON e.id=d.event_id
                WHERE d.merchant_id=? AND e.merchant_id=? AND e.aggregate_id=?
                ORDER BY d.created_at,d.id
                """, merchant, merchant, id));
        result.put("recovery", jdbc.queryForList("""
                SELECT r.id,r.status,r.attempts,r.last_error,r.created_at,r.resolved_at
                FROM recovery_jobs r WHERE r.merchant_id=? AND r.operation_kind='PAYMENT' AND r.operation_id=?
                """, merchant, id));
        return result;
    }

    @GetMapping("/payments")
    public OrderService.Page<Map<String, Object>> payments(
            @AuthenticationPrincipal MerchantPrincipal principal,
            @RequestParam(defaultValue = "") String reference,
            @RequestParam(defaultValue = "") String state,
            @RequestParam(defaultValue = "") String method,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        OrderService.validatePage(limit, offset);
        var query = search(principal.merchantId(), reference, state, method, from, to);
        long total = jdbc.queryForObject("SELECT count(*) " + query.from(), Long.class, query.args().toArray());
        var args = new ArrayList<>(query.args());
        args.add(limit);
        args.add(offset);
        var items = jdbc.queryForList("""
                SELECT p.id,p.order_id,o.merchant_reference,p.amount_paise,p.method,p.state,p.created_at,
                       (SELECT a.provider FROM payment_attempts a WHERE a.payment_id=p.id
                        ORDER BY a.created_at DESC,a.id DESC LIMIT 1) AS provider
                """ + query.from() + " ORDER BY p.created_at DESC,p.id DESC LIMIT ? OFFSET ?", args.toArray());
        return new OrderService.Page<>(items, total, limit, offset);
    }

    @GetMapping(value = "/payments/export.csv", produces = "text/csv")
    public ResponseEntity<String> exportPayments(
            @AuthenticationPrincipal MerchantPrincipal principal,
            @RequestParam(defaultValue = "") String reference,
            @RequestParam(defaultValue = "") String state,
            @RequestParam(defaultValue = "") String method,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        var query = search(principal.merchantId(), reference, state, method, from, to);
        var rows = jdbc.queryForList("""
                SELECT p.id,o.merchant_reference,p.amount_paise,p.method,p.state,p.created_at
                """ + query.from() + " ORDER BY p.created_at DESC,p.id DESC LIMIT 10000", query.args().toArray());
        var csv = new StringBuilder("payment_id,merchant_reference,amount_paise,method,state,created_at\n");
        for (var row : rows) {
            csv.append(row.get("id")).append(',')
                    .append(csvCell(row.get("merchant_reference"))).append(',')
                    .append(row.get("amount_paise")).append(',')
                    .append(row.get("method")).append(',')
                    .append(row.get("state")).append(',')
                    .append(row.get("created_at")).append('\n');
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=payments.csv")
                .header("X-Export-Limit", "10000")
                .body(csv.toString());
    }

    private record Search(String from, List<Object> args) {}

    private Search search(UUID merchant, String reference, String state, String method,
                          LocalDate from, LocalDate to) {
        if (reference.length() > 128 || !state.matches("|CREATED|PROCESSING|AUTHORIZED|CAPTURE_PENDING|CAPTURED|FAILED|UNKNOWN|CANCELLED")
                || !method.matches("|UPI|CARD") || (from != null && to != null && from.isAfter(to))) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_FILTER", "Invalid payment search filter");
        }
        var sql = new StringBuilder(" FROM payments p JOIN orders o ON o.id=p.order_id WHERE p.merchant_id=?");
        var args = new ArrayList<Object>();
        args.add(merchant);
        if (!reference.isBlank()) { sql.append(" AND o.merchant_reference ILIKE ?"); args.add("%" + reference.trim() + "%"); }
        if (!state.isBlank()) { sql.append(" AND p.state=?"); args.add(state); }
        if (!method.isBlank()) { sql.append(" AND p.method=?"); args.add(method); }
        if (from != null) { sql.append(" AND p.created_at>=?"); args.add(from.atStartOfDay().atOffset(ZoneOffset.UTC)); }
        if (to != null) { sql.append(" AND p.created_at<?"); args.add(to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC)); }
        return new Search(sql.toString(), args);
    }

    private String csvCell(Object value) {
        String text = String.valueOf(value);
        if (!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
