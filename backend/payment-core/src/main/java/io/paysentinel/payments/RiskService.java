package io.paysentinel.payments;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;
import io.paysentinel.platform.ApiException;
import io.paysentinel.platform.Audit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class RiskService {
    private static final String LUA =
            """
            local now=tonumber(ARGV[1]); local window=tonumber(ARGV[2]); local member=ARGV[3]
            for i,key in ipairs(KEYS) do
              redis.call('ZREMRANGEBYSCORE',key,'-inf',now-window)
              local count=redis.call('ZCARD',key)
              if count>=tonumber(ARGV[i+3]) and not redis.call('ZSCORE',key,member) then return i end
            end
            for i,key in ipairs(KEYS) do
              redis.call('ZADD',key,'NX',now,member)
              redis.call('EXPIRE',key,window+1)
            end
            return 0
            """;
    private final JdbcTemplate jdbc;
    private final OrderService orders;
    private final StringRedisTemplate redis;
    private final Audit audit;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final DefaultRedisScript<Long> script = new DefaultRedisScript<>(LUA, Long.class);

    RiskService(
            JdbcTemplate jdbc,
            OrderService orders,
            StringRedisTemplate redis,
            Audit audit,
            ObjectMapper mapper,
            @Value("${app.risk.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.redis = redis;
        this.audit = audit;
        this.mapper = mapper;
        this.enabled = enabled;
    }

    public record Policy(
            boolean enabled,
            long highAmountPaise,
            int reviewScore,
            int blockScore,
            int merchantLimit,
            int instrumentLimit,
            int ipLimit,
            int customerLimit,
            int windowSeconds) {}

    public record Decision(UUID id, String decision, int score, List<String> reasons) {}

    public Policy policy(UUID merchant) {
        return jdbc
                .query(
                        "SELECT"
                            + " enabled,high_amount_paise,review_score,block_score,merchant_limit,instrument_limit,ip_limit,customer_limit,window_seconds"
                            + " FROM risk_policies WHERE merchant_id=?",
                        (rs, n) ->
                                new Policy(
                                        rs.getBoolean(1),
                                        rs.getLong(2),
                                        rs.getInt(3),
                                        rs.getInt(4),
                                        rs.getInt(5),
                                        rs.getInt(6),
                                        rs.getInt(7),
                                        rs.getInt(8),
                                        rs.getInt(9)),
                        merchant)
                .stream()
                .findFirst()
                .orElse(new Policy(false, 100000000, 50, 100, 500, 300, 500, 300, 60));
    }

    public void guard(
            UUID merchant, UUID order, String method, String instrument, String key, String ip) {
        if (!enabled) return;
        if (key == null || !key.matches("[!-~]{8,200}"))
            throw new IllegalArgumentException("Invalid idempotency key");
        var previous =
                jdbc.queryForList(
                        "SELECT decision FROM risk_decisions WHERE merchant_id=? AND order_id=? AND"
                                + " request_key=?",
                        merchant,
                        order,
                        key);
        if (!previous.isEmpty()) {
            String verdict = (String) previous.getFirst().get("decision");
            if (verdict.equals("BLOCK"))
                throw new ApiException(
                        HttpStatus.FORBIDDEN, "RISK_BLOCKED", "Payment blocked by risk policy");
            if (verdict.equals("REVIEW")) {
                String status =
                        jdbc.queryForObject(
                                "SELECT status FROM risk_reviews WHERE merchant_id=? AND"
                                        + " order_id=?",
                                String.class,
                                merchant,
                                order);
                if (!"APPROVED".equals(status))
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "RISK_REVIEW",
                            "Payment requires approved risk review");
            }
            return;
        }
        var policy = policy(merchant);
        if (!policy.enabled()) return;
        var orderView = orders.find(order, merchant, false);
        String customer =
                orderView.metadata().getOrDefault("customerId", order.toString()).toString();
        String prefix = "risk:" + merchant + ":";
        var keys =
                List.of(
                        prefix + "merchant",
                        prefix + "instrument:" + hash(instrument),
                        prefix + "ip:" + hash(ip),
                        prefix + "customer:" + hash(customer));
        Long limited;
        try {
            limited =
                    redis.execute(
                            script,
                            keys,
                            Long.toString(System.currentTimeMillis()),
                            Integer.toString(policy.windowSeconds() * 1000),
                            hash(order + ":" + key),
                            Integer.toString(policy.merchantLimit()),
                            Integer.toString(policy.instrumentLimit()),
                            Integer.toString(policy.ipLimit()),
                            Integer.toString(policy.customerLimit()));
        } catch (RuntimeException unavailable) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE, "RISK_UNAVAILABLE", "Risk limiter unavailable");
        }
        int score = 0;
        var reasons = new ArrayList<String>();
        if (orderView.amountPaise() >= policy.highAmountPaise()) {
            score += 60;
            reasons.add("HIGH_AMOUNT");
        }
        if (limited == null || limited > 0) {
            score += 200;
            reasons.add(
                    "VELOCITY_"
                            + (limited == null
                                    ? "UNKNOWN"
                                    : List.of("MERCHANT", "INSTRUMENT", "IP", "CUSTOMER")
                                            .get(limited.intValue() - 1)));
        }
        String verdict =
                score >= policy.blockScore()
                        ? "BLOCK"
                        : score >= policy.reviewScore() ? "REVIEW" : "ALLOW";
        record(merchant, order, key, verdict, score, reasons);
        if (verdict.equals("BLOCK"))
            throw new ApiException(
                    HttpStatus.FORBIDDEN, "RISK_BLOCKED", "Payment blocked by risk policy");
        if (verdict.equals("REVIEW"))
            throw new ApiException(
                    HttpStatus.CONFLICT, "RISK_REVIEW", "Payment requires approved risk review");
    }

    @Transactional
    void record(
            UUID merchant,
            UUID order,
            String key,
            String verdict,
            int score,
            List<String> reasons) {
        UUID id = UUID.randomUUID();
        try {
            jdbc.update(
                    "INSERT INTO"
                        + " risk_decisions(id,merchant_id,order_id,request_key,decision,score,reasons)"
                        + " VALUES (?,?,?,?,?,?,?::jsonb) ON"
                        + " CONFLICT(merchant_id,order_id,request_key) DO NOTHING",
                    id,
                    merchant,
                    order,
                    key,
                    verdict,
                    score,
                    mapper.writeValueAsString(reasons));
        } catch (Exception e) {
            throw new IllegalStateException("Risk decision could not be persisted", e);
        }
        if (verdict.equals("REVIEW"))
            jdbc.update(
                    "INSERT INTO risk_reviews(id,merchant_id,order_id,risk_decision_id) SELECT"
                            + " ?,?,?,id FROM risk_decisions WHERE merchant_id=? AND order_id=? AND"
                            + " request_key=? ON CONFLICT(merchant_id,order_id) DO NOTHING",
                    UUID.randomUUID(),
                    merchant,
                    order,
                    merchant,
                    order,
                    key);
    }

    @Transactional
    public Policy setPolicy(UUID merchant, UUID actor, Policy p) {
        if (p.highAmountPaise() < 1
                || p.reviewScore() < 1
                || p.reviewScore() > 100
                || p.blockScore() <= p.reviewScore()
                || p.blockScore() > 200
                || p.merchantLimit() < 1
                || p.instrumentLimit() < 1
                || p.ipLimit() < 1
                || p.customerLimit() < 1
                || p.windowSeconds() < 1
                || p.windowSeconds() > 3600)
            throw new IllegalArgumentException("Invalid risk policy");
        jdbc.update(
                "INSERT INTO"
                    + " risk_policies(merchant_id,enabled,high_amount_paise,review_score,block_score,merchant_limit,instrument_limit,ip_limit,customer_limit,window_seconds)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT(merchant_id) DO UPDATE SET"
                    + " enabled=excluded.enabled,high_amount_paise=excluded.high_amount_paise,review_score=excluded.review_score,block_score=excluded.block_score,merchant_limit=excluded.merchant_limit,instrument_limit=excluded.instrument_limit,ip_limit=excluded.ip_limit,customer_limit=excluded.customer_limit,window_seconds=excluded.window_seconds,updated_at=now()",
                merchant,
                p.enabled(),
                p.highAmountPaise(),
                p.reviewScore(),
                p.blockScore(),
                p.merchantLimit(),
                p.instrumentLimit(),
                p.ipLimit(),
                p.customerLimit(),
                p.windowSeconds());
        audit.record(merchant, actor, "risk.policy.updated", merchant);
        return policy(merchant);
    }

    public List<Map<String, Object>> reviews(UUID merchant) {
        return jdbc.queryForList(
                "SELECT r.id,r.order_id,r.status,r.created_at,r.resolved_at,d.score,d.reasons FROM"
                        + " risk_reviews r JOIN risk_decisions d ON d.id=r.risk_decision_id WHERE"
                        + " r.merchant_id=? ORDER BY r.created_at DESC LIMIT 100",
                merchant);
    }

    @Transactional
    public Map<String, Object> resolve(
            UUID merchant, UUID actor, UUID id, boolean approve, String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 1000)
            throw new IllegalArgumentException("Review reason required");
        int count =
                jdbc.update(
                        "UPDATE risk_reviews SET status=?,resolved_by=?,reason=?,resolved_at=now()"
                                + " WHERE id=? AND merchant_id=? AND status='PENDING'",
                        approve ? "APPROVED" : "DENIED",
                        actor,
                        reason,
                        id,
                        merchant);
        if (count != 1) throw ApiException.conflict("Review is missing or already resolved");
        jdbc.update(
                "INSERT INTO risk_review_history(id,review_id,actor_id,action,reason) VALUES"
                        + " (?,?,?,?,?)",
                UUID.randomUUID(),
                id,
                actor,
                approve ? "APPROVED" : "DENIED",
                reason);
        audit.record(merchant, actor, approve ? "risk.review.approved" : "risk.review.denied", id);
        return jdbc.queryForMap(
                "SELECT id,order_id,status,reason,resolved_at FROM risk_reviews WHERE id=?", id);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

@RestController
class RiskController {
    private final RiskService risk;

    RiskController(RiskService risk) {
        this.risk = risk;
    }

    @GetMapping("/api/v1/operations/risk/policy")
    RiskService.Policy policy(@AuthenticationPrincipal MerchantPrincipal p) {
        return risk.policy(p.merchantId());
    }

    @PutMapping("/api/v1/operations/risk/policy")
    RiskService.Policy policy(
            @AuthenticationPrincipal MerchantPrincipal p, @RequestBody RiskService.Policy value) {
        return risk.setPolicy(p.merchantId(), p.userId(), value);
    }

    @GetMapping("/api/v1/operations/risk/reviews")
    List<Map<String, Object>> reviews(@AuthenticationPrincipal MerchantPrincipal p) {
        return risk.reviews(p.merchantId());
    }

    record Resolution(String reason) {}

    @PostMapping("/api/v1/operations/risk/reviews/{id}/approve")
    Map<String, Object> approve(
            @AuthenticationPrincipal MerchantPrincipal p,
            @PathVariable UUID id,
            @RequestBody Resolution body) {
        return risk.resolve(p.merchantId(), p.userId(), id, true, body.reason());
    }

    @PostMapping("/api/v1/operations/risk/reviews/{id}/deny")
    Map<String, Object> deny(
            @AuthenticationPrincipal MerchantPrincipal p,
            @PathVariable UUID id,
            @RequestBody Resolution body) {
        return risk.resolve(p.merchantId(), p.userId(), id, false, body.reason());
    }
}
