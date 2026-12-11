package io.paysentinel.platform;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Component
public class Audit {
    private final JdbcTemplate jdbc;
    private final Tracer tracer;
    private final Propagator propagator;

    public Audit(JdbcTemplate jdbc, Tracer tracer, Propagator propagator) {
        this.jdbc = jdbc;
        this.tracer = tracer;
        this.propagator = propagator;
    }

    public void record(UUID merchant, UUID actor, String action, UUID resource) {
        jdbc.update(
                "INSERT INTO"
                        + " audit_events(id,merchant_id,actor_id,action,resource_id,correlation_id)"
                        + " VALUES (?,?,?,?,?,?)",
                UUID.randomUUID(),
                merchant,
                actor,
                action,
                resource,
                CorrelationFilter.current());
    }

    public UUID correlationId() {
        return CorrelationFilter.current();
    }

    public String traceparent() {
        var span = tracer.currentSpan();
        if (span == null) return null;
        var carrier = new HashMap<String, String>();
        propagator.inject(span.context(), carrier, Map::put);
        return carrier.get("traceparent");
    }
}

@RestController
class AuditController {
    private final JdbcTemplate jdbc;

    AuditController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/api/v1/operations/audit")
    OrderService.Page<Map<String, Object>> list(
            @AuthenticationPrincipal MerchantPrincipal principal,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        OrderService.validatePage(limit, offset);
        var items = jdbc.queryForList("""
                SELECT id,actor_id,action,resource_id,correlation_id,created_at
                FROM audit_events WHERE merchant_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?
                """, principal.merchantId(), limit, offset);
        long total = jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE merchant_id=?",
                Long.class, principal.merchantId());
        return new OrderService.Page<>(items, total, limit, offset);
    }
}
