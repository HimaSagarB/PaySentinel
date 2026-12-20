package io.paysentinel.platform;

import io.paysentinel.identity.MerchantPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class IntelligenceController {
    private final JdbcTemplate db;
    private final Intelligence ai;
    private final Audit audit;

    public IntelligenceController(JdbcTemplate db, Intelligence ai, Audit audit) {
        this.db = db;
        this.ai = ai;
        this.audit = audit;
    }

    // Independent, replay-safe projection. Never claims or acknowledges delivery rows.
    @Scheduled(fixedDelayString="${app.intelligence.delay:5000}")
    @Transactional
    public void project() {
        var merchants = db.queryForList("""
            INSERT INTO intelligence_events(id,merchant_id,kind,occurred,amount)
            SELECT o.id,o.merchant_id,o.event_type,o.created_at,
                   coalesce(p.amount_paise,r.amount_paise,s.amount_paise)
            FROM outbox_events o
            LEFT JOIN payments p ON o.event_type='payment.captured' AND p.id=o.aggregate_id AND p.merchant_id=o.merchant_id
            LEFT JOIN refunds r ON o.event_type='refund.succeeded' AND r.id=o.aggregate_id AND r.merchant_id=o.merchant_id
            LEFT JOIN settlements s ON o.event_type='settlement.completed' AND s.id=o.aggregate_id AND s.merchant_id=o.merchant_id
            WHERE o.schema_version=1 AND o.event_type IN ('payment.captured','refund.succeeded','settlement.completed')
              AND coalesce(p.amount_paise,r.amount_paise,s.amount_paise) IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM intelligence_events e WHERE e.id=o.id)
            ORDER BY o.created_at,o.id LIMIT 500 ON CONFLICT DO NOTHING RETURNING merchant_id
            """, UUID.class);
        for (UUID merchant : new HashSet<>(merchants)) {
            var features = db.queryForObject("""
                WITH w AS (SELECT kind,amount,occurred>now()-interval '1 day' AS recent
                  FROM intelligence_events WHERE merchant_id=? AND occurred>now()-interval '8 days')
                SELECT coalesce(sum(amount) FILTER(WHERE recent AND kind='payment.captured'),0),
                       coalesce(sum(amount) FILTER(WHERE NOT recent AND kind='payment.captured'),0)/7,
                       coalesce(sum(amount) FILTER(WHERE recent AND kind='refund.succeeded'),0),
                       coalesce(sum(amount) FILTER(WHERE recent AND kind='settlement.completed'),0)
                FROM w
                """, (rs,n) -> new double[]{rs.getDouble(1),rs.getDouble(2),rs.getDouble(3),rs.getDouble(4)}, merchant);
            double gross = Math.max(1,features[0]);
            double volume = features[1] > 0 ? gross/features[1] : 1;
            double refunds = features[2]/gross, payouts = features[3]/gross;
            double score = ai.anomaly(volume, refunds, payouts, 0);
            if (score >= .58 || refunds >= .30)
                db.update("""
                    INSERT INTO intelligence_cases(id,merchant_id,model,score,volume,refunds,payouts)
                    VALUES (?,?,?,?,?,?,?) ON CONFLICT (merchant_id) WHERE state='OPEN'
                    DO UPDATE SET score=excluded.score,volume=excluded.volume,refunds=excluded.refunds,
                        payouts=excluded.payouts,model=excluded.model WHERE excluded.score>intelligence_cases.score
                    """,UUID.randomUUID(),merchant,ai.version(),score,volume,refunds,payouts);
        }
    }

    @GetMapping("/overview/intelligence")
    public Map<String,Object> metrics(@AuthenticationPrincipal MerchantPrincipal p) {
        var data = new HashMap<>(db.queryForMap("""
            WITH advised AS (SELECT DISTINCT p.order_id FROM recovery_advice a
                JOIN payments p ON a.payment_id=p.id WHERE p.merchant_id=?)
            SELECT count(*) AS advised,count(c.id) AS recovered,coalesce(sum(c.amount_paise),0) AS recovered_paise
            FROM advised a LEFT JOIN payments c ON c.order_id=a.order_id AND c.state='CAPTURED'
            """, p.merchantId()));
        data.put("model",ai.version());
        return data;
    }

    @GetMapping("/overview/mix-yield")
    public Map<String,Object> mixYield(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "D2C_HIGH_AOV") String segment) {
        var seg = Intelligence.segment(segment);
        double health = db.queryForObject("""
            SELECT (count(*) FILTER(WHERE state='CAPTURED')+3.0)/(count(*)+5)
            FROM (SELECT state FROM payments WHERE merchant_id=? AND method='UPI'
                  AND state IN ('FAILED','CAPTURED') AND created_at>=now()-interval '1 hour'
                  ORDER BY created_at DESC LIMIT 100) recent
            """, Double.class, p.merchantId());
        var report = new HashMap<>(ai.mixYieldReport(seg, health));
        report.put("segments", Intelligence.SEGMENTS);
        return report;
    }

    private void officer(MerchantPrincipal p) {
        if (p.apiKey() || !p.roles().contains("FINANCE")) throw ApiException.missing();
    }

    @GetMapping("/operations/intelligence")
    @Transactional
    public List<Map<String,Object>> cases(@AuthenticationPrincipal MerchantPrincipal p) {
        officer(p);
        audit.record(p.merchantId(),p.userId(),"intelligence.view",p.merchantId());
        return db.queryForList("""
            SELECT * FROM intelligence_cases WHERE merchant_id=?
            ORDER BY (state='OPEN') DESC,score DESC,opened DESC LIMIT 50
            """,p.merchantId());
    }

    public record Review(@NotNull @Pattern(regexp="ESCALATED|DISMISSED") String state,
                          @NotBlank @Size(min=5,max=300) String reason) {}

    @PostMapping("/operations/intelligence/{id}")
    @Transactional
    public Map<String,String> review(@AuthenticationPrincipal MerchantPrincipal p,
            @PathVariable UUID id, @RequestBody @Valid Review review) {
        officer(p);
        if (db.update("""
            UPDATE intelligence_cases SET state=?,reason=?,reviewer=?,reviewed=now()
            WHERE id=? AND merchant_id=? AND state='OPEN'
            """,review.state(),review.reason(),p.userId(),id,p.merchantId()) != 1)
            throw ApiException.conflict("Case unavailable or already reviewed");
        audit.record(p.merchantId(),p.userId(),"intelligence."+review.state(),id);
        return Map.of("state",review.state());
    }
}
