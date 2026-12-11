package io.paysentinel.platform;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.paysentinel.payments.ProviderDirectory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class BusinessMetrics {
    private final JdbcTemplate jdbc;
    private final ProviderDirectory providers;

    BusinessMetrics(JdbcTemplate jdbc, ProviderDirectory providers, MeterRegistry registry) {
        this.jdbc = jdbc;
        this.providers = providers;
        for (String state : new String[] {"CAPTURED", "FAILED", "UNKNOWN", "PROCESSING"}) {
            Gauge.builder("paysentinel.payment.total", this,
                            self -> self.count("SELECT count(*) FROM payments WHERE state=?", state))
                    .tag("state", state).register(registry);
        }
        gauge(registry, "paysentinel.outbox.pending",
                "SELECT count(*) FROM outbox_events WHERE status IN ('PENDING','CLAIMED')");
        gauge(registry, "paysentinel.outbox.dead",
                "SELECT count(*) FROM outbox_events WHERE status='DEAD_LETTERED'");
        gauge(registry, "paysentinel.outbox.oldest.seconds",
                "SELECT coalesce(extract(epoch FROM now()-min(created_at)),0) FROM outbox_events WHERE status IN ('PENDING','CLAIMED')");
        gauge(registry, "paysentinel.webhook.retry.pending",
                "SELECT count(*) FROM webhook_deliveries WHERE status='RETRY_SCHEDULED'");
        gauge(registry, "paysentinel.webhook.retry.total",
                "SELECT coalesce(sum(greatest(attempts-1,0)),0) FROM webhook_deliveries");
        gauge(registry, "paysentinel.webhook.dead",
                "SELECT count(*) FROM webhook_deliveries WHERE status='DEAD_LETTERED'");
        gauge(registry, "paysentinel.webhook.delivery.latency.ms",
                "SELECT coalesce(avg(duration_ms),0) FROM (SELECT duration_ms FROM webhook_delivery_attempts ORDER BY attempted_at DESC LIMIT 100) recent");
        gauge(registry, "paysentinel.recovery.pending",
                "SELECT count(*) FROM recovery_jobs WHERE status IN ('PENDING','CLAIMED','ESCALATED')");
        gauge(registry, "paysentinel.recovery.attempts",
                "SELECT count(*) FROM recovery_attempts");
        gauge(registry, "paysentinel.reconciliation.open",
                "SELECT count(*) FROM reconciliation_discrepancies WHERE status='OPEN'");
        gauge(registry, "paysentinel.ledger.unbalanced",
                "SELECT count(*) FROM (SELECT j.id FROM ledger_journals j JOIN ledger_entries e ON e.journal_id=j.id WHERE j.status='POSTED' GROUP BY j.id HAVING sum(e.amount_paise) FILTER (WHERE e.direction='DEBIT') <> sum(e.amount_paise) FILTER (WHERE e.direction='CREDIT')) bad");
        Gauge.builder("paysentinel.financial.invariant.violations", this,
                        self -> self.count("SELECT count(*) FROM payments p WHERE p.state='CAPTURED' AND p.accounting_version=1 AND NOT EXISTS (SELECT 1 FROM ledger_journals j WHERE j.source_type='PAYMENT_CAPTURE' AND j.source_id=p.id AND j.status='POSTED')"))
                .tag("check", "capture_journal").register(registry);
        Gauge.builder("paysentinel.financial.invariant.violations", this,
                        self -> self.count("SELECT count(*) FROM payments p WHERE p.state='CAPTURED' AND p.accounting_version=1 AND NOT EXISTS (SELECT 1 FROM outbox_events e WHERE e.aggregate_id=p.id AND e.event_type='payment.captured')"))
                .tag("check", "capture_outbox").register(registry);
        Gauge.builder("paysentinel.financial.invariant.violations", this,
                        self -> self.count("""
                                SELECT count(*) FROM (SELECT r.payment_id FROM refunds r JOIN payments p ON p.id=r.payment_id
                                WHERE r.status IN ('RESERVED','PROCESSING','UNKNOWN','SUCCEEDED')
                                GROUP BY r.payment_id,p.amount_paise HAVING sum(r.amount_paise)>p.amount_paise) bad
                                """))
                .tag("check", "refund_bound").register(registry);
        for (String operation : new String[] {"AUTHORIZE", "CAPTURE", "QUERY"}) {
            Gauge.builder("paysentinel.payment.operation.total", this,
                            self -> self.count("SELECT count(*) FROM payment_attempts WHERE operation=?", operation))
                    .tag("operation", operation).register(registry);
        }
        for (String code : providers.codes()) {
            Gauge.builder("paysentinel.provider.circuit.open", providers,
                            p -> p.circuitState(code).equals("OPEN") ? 1 : 0)
                    .tag("provider", code).register(registry);
            Gauge.builder("paysentinel.provider.recent.success.ratio", this,
                            self -> self.count("""
                                    SELECT coalesce(avg(CASE WHEN outcome='SUCCESS' THEN 1.0 ELSE 0.0 END),0)
                                    FROM (SELECT outcome FROM provider_health_samples WHERE provider_code=? AND operation<>'HEALTH'
                                          ORDER BY created_at DESC LIMIT 100) recent
                                    """, code))
                    .tag("provider", code).register(registry);
            Gauge.builder("paysentinel.provider.availability", this,
                            self -> self.count("""
                                    SELECT CASE WHEN outcome='HEALTHY' THEN 1.0 ELSE 0.0 END
                                    FROM provider_health_samples WHERE provider_code=? AND operation='HEALTH'
                                    ORDER BY created_at DESC LIMIT 1
                                    """, code))
                    .tag("provider", code).register(registry);
            Gauge.builder("paysentinel.provider.recent.latency.ms", this,
                            self -> self.count("""
                                    SELECT coalesce(avg(latency_ms),0)
                                    FROM (SELECT latency_ms FROM provider_health_samples WHERE provider_code=?
                                          ORDER BY created_at DESC LIMIT 100) recent
                                    """, code))
                    .tag("provider", code).register(registry);
        }
    }

    private void gauge(MeterRegistry registry, String name, String sql) {
        Gauge.builder(name, this, self -> self.count(sql)).register(registry);
    }

    private double count(String sql, Object... parameters) {
        try {
            Number value = jdbc.queryForObject(sql, Number.class, parameters);
            return value == null ? 0 : value.doubleValue();
        } catch (RuntimeException ignored) {
            return Double.NaN;
        }
    }
}
