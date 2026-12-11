package io.paysentinel.reliability;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.lifecycle.*;
import io.paysentinel.payments.PaymentService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.time.Duration;

@Service
public class RecoveryWorker {
    private final RecoveryStore store;
    private final PaymentService payments;
    private final RefundFlow refunds;
    private final RemittanceFlow remittances;
    private final SettlementFlow settlements;
    private final JdbcTemplate jdbc;
    private final Tracer tracer;
    private final Propagator propagator;
    private final MeterRegistry meters;
    private final boolean enabled;
    private final UUID worker = UUID.randomUUID();

    RecoveryWorker(
            RecoveryStore store,
            PaymentService payments,
            RefundFlow refunds,
            RemittanceFlow remittances,
            SettlementFlow settlements,
            JdbcTemplate jdbc,
            Tracer tracer,
            Propagator propagator,
            MeterRegistry meters,
            @Value("${app.reliability.enabled:false}") boolean enabled) {
        this.store = store;
        this.payments = payments;
        this.refunds = refunds;
        this.remittances = remittances;
        this.settlements = settlements;
        this.jdbc = jdbc;
        this.tracer = tracer;
        this.propagator = propagator;
        this.meters = meters;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${app.reliability.recovery-poll-ms:2000}")
    void poll() {
        if (!enabled) return;
        store.discover();
        for (var job : store.claim(worker, 10)) process(job);
    }

    public RecoveryStore.Job process(RecoveryStore.Job job) {
        long started = System.nanoTime();
        String traceparent = null;
        try {
            traceparent = jdbc.query("""
                    SELECT traceparent FROM outbox_events WHERE merchant_id=? AND aggregate_id=?
                     AND traceparent IS NOT NULL ORDER BY created_at DESC LIMIT 1
                    """, (rs, n) -> rs.getString(1), job.merchantId(), job.operationId())
                    .stream().findFirst().orElse(null);
        } catch (RuntimeException ignored) {
            // Recovery remains available when trace metadata is unavailable.
        }
        var parent = traceparent == null ? tracer.spanBuilder()
                : propagator.extract(Map.of("traceparent", traceparent), Map::get);
        var span = parent.name("paysentinel.recovery.recheck")
                .tag("operation.kind", job.kind()).start();
        try (var scope = tracer.withSpan(span)) {
        boolean done = false;
        String detail = "Provider has no definitive outcome";
        try {
            String state =
                    switch (job.kind()) {
                        case "PAYMENT" ->
                                payments.recheck(job.merchantId(), job.operationId()).state();
                        case "REFUND" ->
                                refunds.recheck(job.merchantId(), job.operationId()).status();
                        case "REMITTANCE" ->
                                remittances.recheck(job.merchantId(), job.operationId()).status();
                        case "SETTLEMENT" ->
                                settlements.recheck(job.merchantId(), job.operationId()).status();
                        default -> throw new IllegalArgumentException("Unknown recovery kind");
                    };
            done =
                    Set.of("CAPTURED", "FAILED", "CANCELLED", "SUCCEEDED", "COMPLETED")
                            .contains(state);
            detail = "Provider recheck returned " + state;
        } catch (Exception e) {
            detail = e.getClass().getSimpleName() + ": " + Objects.toString(e.getMessage(), "");
        }
        store.finish(job, worker, done, detail);
        return store.find(job.merchantId(), job.id());
        } catch (RuntimeException failure) {
            span.error(failure);
            throw failure;
        } finally {
            Timer.builder("paysentinel.recovery.duration")
                    .tag("kind", job.kind()).publishPercentileHistogram().register(meters)
                    .record(Duration.ofNanos(System.nanoTime() - started));
            span.end();
        }
    }

    public RecoveryStore.Job recheck(UUID merchant, UUID id) {
        return process(store.manualClaim(merchant, id, worker));
    }
}

@RestController
class EngineeringReliabilityController {
    private final RecoveryStore recovery;
    private final RecoveryWorker worker;
    private final OutboxStore outbox;

    EngineeringReliabilityController(
            RecoveryStore recovery, RecoveryWorker worker, OutboxStore outbox) {
        this.recovery = recovery;
        this.worker = worker;
        this.outbox = outbox;
    }

    @GetMapping("/api/v1/engineering/recovery-jobs")
    List<Map<String, Object>> jobs(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "50") int limit) {
        return recovery.recent(p.merchantId(), limit);
    }

    @GetMapping("/api/v1/engineering/recovery-jobs/{id}/attempts")
    List<Map<String, Object>> attempts(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return recovery.attempts(p.merchantId(), id);
    }

    @PostMapping("/api/v1/engineering/recovery-jobs/{id}/recheck")
    RecoveryStore.Job recheck(@AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return worker.recheck(p.merchantId(), id);
    }

    @GetMapping("/api/v1/engineering/outbox")
    Map<String, Object> outbox(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "50") int limit) {
        return Map.of(
                "metrics",
                outbox.metrics(p.merchantId()),
                "items",
                outbox.recent(p.merchantId(), limit));
    }

    @PostMapping("/api/v1/engineering/outbox/{id}/replay")
    Map<String, Object> replayOutbox(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return outbox.replay(p.merchantId(), id);
    }
}
