package io.paysentinel.payments;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.platform.ApiException;
import io.paysentinel.platform.Audit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@Service
public class ProviderRouter {
    private final JdbcTemplate jdbc;
    private final ProviderDirectory directory;
    private final Audit audit;
    private final boolean healthPolling;

    ProviderRouter(
            JdbcTemplate jdbc,
            ProviderDirectory directory,
            Audit audit,
            @Value("${app.routing.health-poll-enabled:false}") boolean healthPolling) {
        this.jdbc = jdbc;
        this.directory = directory;
        this.audit = audit;
        this.healthPolling = healthPolling;
    }

    public record Config(
            String providerCode,
            boolean enabled,
            List<String> supportedMethods,
            int weight,
            int costBasisPoints,
            int priority) {}

    public record Policy(String strategy, String preferredProvider) {}

    public record Choice(
            String providerCode, String strategy, String reason, Map<String, Double> scores) {}

    public Policy policy(UUID merchant) {
        var rows =
                jdbc.query(
                        "SELECT strategy,preferred_provider FROM routing_policies WHERE"
                                + " merchant_id=?",
                        (rs, n) -> new Policy(rs.getString(1), rs.getString(2)),
                        merchant);
        return rows.isEmpty() ? new Policy("STATIC", "ALPHA") : rows.getFirst();
    }

    public List<Config> configurations(UUID merchant) {
        var rows =
                jdbc.query(
                        "SELECT"
                            + " provider_code,enabled,supported_methods,weight,cost_basis_points,priority"
                            + " FROM provider_configurations WHERE merchant_id=? ORDER BY"
                            + " priority,provider_code",
                        (rs, n) ->
                                new Config(
                                        rs.getString(1),
                                        rs.getBoolean(2),
                                        Arrays.asList((String[]) rs.getArray(3).getArray()),
                                        rs.getInt(4),
                                        rs.getInt(5),
                                        rs.getInt(6)),
                        merchant);
        return rows.isEmpty()
                ? List.of(new Config("ALPHA", true, List.of("UPI", "CARD"), 100, 100, 100))
                : rows;
    }

    @Transactional
    public Choice choose(UUID merchant, String method) {
        var policy = policy(merchant);
        var eligible =
                configurations(merchant).stream()
                        .filter(
                                c ->
                                        c.enabled()
                                                && c.supportedMethods().contains(method)
                                                && directory.available(c.providerCode())
                                                && recentlyHealthy(c.providerCode()))
                        .toList();
        if (eligible.isEmpty())
            throw ApiException.conflict("No eligible provider; retry a new payment later");
        var scores = new LinkedHashMap<String, Double>();
        for (var c : eligible) scores.put(c.providerCode(), score(c));
        Config selected;
        String reason;
        switch (policy.strategy()) {
            case "STATIC" -> {
                selected =
                        eligible.stream()
                                .filter(c -> c.providerCode().equals(policy.preferredProvider()))
                                .findFirst()
                                .orElseGet(
                                        () ->
                                                eligible.stream()
                                                        .min(
                                                                Comparator.comparingInt(
                                                                        Config::priority))
                                                        .orElseThrow());
                reason =
                        selected.providerCode().equals(policy.preferredProvider())
                                ? "Preferred eligible provider"
                                : "Preferred unavailable; eligible priority fallback";
            }
            case "ROUND_ROBIN" -> {
                long index = counter(merchant);
                selected = eligible.get((int) Math.floorMod(index, eligible.size()));
                reason = "Round-robin eligible slot " + index;
            }
            case "HEALTH_AWARE" -> {
                long index = counter(merchant);
                if (index % 20 == 19) {
                    selected =
                            eligible.stream()
                                    .min(
                                            Comparator.comparingLong(
                                                    c -> sampleCount(c.providerCode())))
                                    .orElseThrow();
                    reason = "Exploration sample for eligible provider";
                } else {
                    selected =
                            eligible.stream()
                                    .max(
                                            Comparator.comparingDouble(
                                                    c -> scores.get(c.providerCode())))
                                    .orElseThrow();
                    reason = "Highest weighted recent health score";
                }
            }
            default -> throw new IllegalArgumentException("Unsupported routing strategy");
        }
        return new Choice(selected.providerCode(), policy.strategy(), reason, Map.copyOf(scores));
    }

    private long counter(UUID merchant) {
        return jdbc.queryForObject(
                """
                INSERT INTO provider_routing_counters(merchant_id,next_value) VALUES (?,1)
                ON CONFLICT(merchant_id) DO UPDATE SET next_value=provider_routing_counters.next_value+1
                RETURNING next_value-1
                """,
                Long.class,
                merchant);
    }

    private long sampleCount(String provider) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM provider_health_samples WHERE provider_code=? AND operation"
                        + " IN ('AUTHORIZE','CAPTURE') AND created_at>now()-interval '5 minutes'",
                Long.class,
                provider);
    }

    private boolean recentlyHealthy(String provider) {
        return jdbc
                .query(
                        "SELECT outcome FROM provider_health_samples WHERE provider_code=? AND"
                            + " operation='HEALTH' AND created_at>now()-interval '20 seconds' ORDER"
                            + " BY created_at DESC LIMIT 1",
                        (rs, n) -> rs.getString(1),
                        provider)
                .stream()
                .findFirst()
                .map("HEALTHY"::equals)
                .orElse(true);
    }

    private double score(Config config) {
        var samples =
                jdbc.queryForList(
                        "SELECT outcome,latency_ms FROM provider_health_samples WHERE"
                                + " provider_code=? AND operation IN ('AUTHORIZE','CAPTURE') AND"
                                + " created_at>now()-interval '5 minutes' ORDER BY created_at DESC"
                                + " LIMIT 50",
                        config.providerCode());
        double success =
                samples.size() < 5
                        ? .8
                        : samples.stream()
                                        .filter(s -> !s.get("outcome").equals("INFRA_FAILURE"))
                                        .count()
                                / (double) samples.size();
        double average =
                samples.isEmpty()
                        ? 100
                        : samples.stream()
                                .mapToInt(s -> ((Number) s.get("latency_ms")).intValue())
                                .average()
                                .orElse(100);
        double latency = 1.0 / (1.0 + average / 250.0);
        String health =
                jdbc
                        .query(
                                "SELECT outcome FROM provider_health_samples WHERE provider_code=?"
                                    + " AND operation='HEALTH' ORDER BY created_at DESC LIMIT 1",
                                (rs, n) -> rs.getString(1),
                                config.providerCode())
                        .stream()
                        .findFirst()
                        .orElse("HEALTHY");
        double availability = health.equals("INFRA_FAILURE") ? 0 : 1;
        double cost = Math.max(0, 1.0 - config.costBasisPoints() / 500.0);
        return (.45 * success + .25 * latency + .20 * availability + .10 * cost)
                * config.weight()
                / 100.0;
    }

    @Transactional
    public void record(UUID merchant, UUID payment, Choice choice) {
        jdbc.update(
                "INSERT INTO"
                    + " provider_routing_decisions(payment_id,merchant_id,provider_code,strategy,reason,scores)"
                    + " VALUES (?,?,?,?,?,?::jsonb)",
                payment,
                merchant,
                choice.providerCode(),
                choice.strategy(),
                choice.reason(),
                json(choice.scores()));
    }

    @Transactional
    public Policy setPolicy(UUID merchant, UUID actor, Policy policy) {
        if (!Set.of("STATIC", "ROUND_ROBIN", "HEALTH_AWARE").contains(policy.strategy())
                || !directory.codes().contains(policy.preferredProvider()))
            throw new IllegalArgumentException("Invalid routing policy");
        jdbc.update(
                "INSERT INTO routing_policies(merchant_id,strategy,preferred_provider) VALUES"
                    + " (?,?,?) ON CONFLICT(merchant_id) DO UPDATE SET"
                    + " strategy=excluded.strategy,preferred_provider=excluded.preferred_provider,updated_at=now()",
                merchant,
                policy.strategy(),
                policy.preferredProvider());
        audit.record(merchant, actor, "routing.policy.updated", merchant);
        return policy(merchant);
    }

    @Transactional
    public Config setConfig(UUID merchant, UUID actor, Config config) {
        if (!directory.codes().contains(config.providerCode())
                || config.weight() < 1
                || config.weight() > 1000
                || config.costBasisPoints() < 0
                || config.costBasisPoints() > 10000
                || config.priority() < 1
                || config.priority() > 1000
                || config.supportedMethods() == null
                || config.supportedMethods().isEmpty()
                || !Set.of("UPI", "CARD").containsAll(config.supportedMethods()))
            throw new IllegalArgumentException("Invalid provider configuration");
        jdbc.update(
                """
                INSERT INTO provider_configurations(merchant_id,provider_code,enabled,supported_methods,weight,cost_basis_points,priority)
                VALUES (?,?,?,?::text[],?,?,?) ON CONFLICT(merchant_id,provider_code) DO UPDATE SET
                 enabled=excluded.enabled,supported_methods=excluded.supported_methods,weight=excluded.weight,
                 cost_basis_points=excluded.cost_basis_points,priority=excluded.priority,updated_at=now()
                """,
                merchant,
                config.providerCode(),
                config.enabled(),
                "{" + String.join(",", config.supportedMethods()) + "}",
                config.weight(),
                config.costBasisPoints(),
                config.priority());
        audit.record(merchant, actor, "routing.provider.updated", merchant);
        return config;
    }

    public Map<String, Object> inspect(UUID merchant) {
        var decisions =
                jdbc.queryForList(
                        "SELECT payment_id,provider_code,strategy,reason,scores,created_at FROM"
                            + " provider_routing_decisions WHERE merchant_id=? ORDER BY created_at"
                            + " DESC LIMIT 50",
                        merchant);
        return Map.of(
                "policy",
                policy(merchant),
                "configurations",
                configurations(merchant),
                "recentDecisions",
                decisions,
                "circuits",
                directory.codes().stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        c -> c, c -> directory.circuitState(c))));
    }

    @Scheduled(fixedDelayString = "${app.routing.health-poll-ms:5000}")
    public void pollHealth() {
        if (!healthPolling) return;
        for (String code : directory.codes()) {
            long start = System.nanoTime();
            boolean healthy = directory.healthy(code);
            long ms = Math.max(0, (System.nanoTime() - start) / 1_000_000);
            jdbc.update(
                    "INSERT INTO"
                        + " provider_health_samples(id,provider_code,operation,outcome,latency_ms)"
                        + " VALUES (?,?, 'HEALTH',?,?)",
                    UUID.randomUUID(),
                    code,
                    healthy ? "HEALTHY" : "INFRA_FAILURE",
                    (int) Math.min(Integer.MAX_VALUE, ms));
        }
    }

    private String json(Object value) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Routing score encoding failed", e);
        }
    }
}

@RestController
class ProviderRoutingController {
    private final ProviderRouter router;
    private final JdbcTemplate jdbc;

    ProviderRoutingController(ProviderRouter router, JdbcTemplate jdbc) {
        this.router = router;
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/operations/providers/routing")
    Map<String, Object> inspect(@AuthenticationPrincipal MerchantPrincipal p) {
        return router.inspect(p.merchantId());
    }

    @PostMapping("/api/v1/operations/providers/policy")
    ProviderRouter.Policy policy(
            @AuthenticationPrincipal MerchantPrincipal p,
            @Valid @RequestBody ProviderRouter.Policy value) {
        return router.setPolicy(p.merchantId(), p.userId(), value);
    }

    @PostMapping("/api/v1/operations/providers/configurations")
    ProviderRouter.Config config(
            @AuthenticationPrincipal MerchantPrincipal p,
            @Valid @RequestBody ProviderRouter.Config value) {
        return router.setConfig(p.merchantId(), p.userId(), value);
    }

    @GetMapping("/api/v1/engineering/providers/health")
    Map<String, Object> health(@AuthenticationPrincipal MerchantPrincipal p) {
        return Map.of(
                "routing",
                router.inspect(p.merchantId()),
                "samples",
                jdbc.queryForList(
                        "SELECT provider_code,operation,outcome,latency_ms,created_at FROM"
                                + " provider_health_samples ORDER BY created_at DESC LIMIT 100"),
                "circuitEvents",
                jdbc.queryForList(
                        "SELECT provider_code,from_state,to_state,reason,created_at FROM"
                                + " provider_circuit_events ORDER BY created_at DESC LIMIT 50"));
    }
}
