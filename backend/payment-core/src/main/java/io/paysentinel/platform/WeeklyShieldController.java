package io.paysentinel.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.paysentinel.identity.MerchantPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** Pre-computed weekly money watchdog and responsible cross-sell gate (CQRS read model). */
@RestController
@RequestMapping("/api/v1/shield")
public class WeeklyShieldController {
    private final JdbcTemplate db;
    private final Intelligence ai;
    private final LlmAssistant llm;
    private final ObjectMapper mapper;
    private final Audit audit;

    public WeeklyShieldController(
            JdbcTemplate db, Intelligence ai, LlmAssistant llm, ObjectMapper mapper, Audit audit) {
        this.db = db;
        this.ai = ai;
        this.llm = llm;
        this.mapper = mapper;
        this.audit = audit;
    }

    public record MandateDecision(@NotNull @Pattern(regexp = "PAUSE|KEEP") String action) {}
    public record BriefingRequest(@Size(max = 10) String language, @Size(max = 300) String question) {}

    private LocalDate currentWeek() {
        return LocalDate.now(ZoneOffset.UTC).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private void requireInteractiveUser(MerchantPrincipal p) {
        if (p == null || p.apiKey()) throw ApiException.missing();
    }

    @GetMapping("/weekly")
    @Transactional
    public Map<String, Object> weekly(@AuthenticationPrincipal MerchantPrincipal p) {
        requireInteractiveUser(p);
        LocalDate week = currentWeek();
        var existing = db.queryForList(
                "SELECT * FROM weekly_shield_digests WHERE merchant_id=? AND week_start=?",
                p.merchantId(), week);
        if (existing.isEmpty()) recompute(p, week);
        return response(p, week);
    }

    @PostMapping("/seed-demo")
    @Transactional
    public Map<String, Object> seedDemo(@AuthenticationPrincipal MerchantPrincipal p) {
        requireInteractiveUser(p);
        // Synthetic Autopay snapshots only; never mutates real payments or ledger journals.
        int count = db.queryForObject(
                "SELECT count(*) FROM mandate_snapshots WHERE merchant_id=?",
                Integer.class, p.merchantId());
        if (count == 0) {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            db.update("""
                INSERT INTO mandate_snapshots(id,merchant_id,label,category,amount_paise,frequency,next_debit,status,unused_days,source)
                VALUES (?,?,?,?,?,?,?,?,?,'SYNTHETIC'),
                       (?,?,?,?,?,?,?,?,?,'SYNTHETIC'),
                       (?,?,?,?,?,?,?,?,?,'SYNTHETIC')
                """,
                    UUID.randomUUID(), p.merchantId(), "Cloud Storage Backup", "SOFTWARE", 29900L, "MONTHLY", today.plusDays(2), "FLAGGED", 68,
                    UUID.randomUUID(), p.merchantId(), "StreamPlus HD", "ENTERTAINMENT", 19900L, "MONTHLY", today.plusDays(4), "ACTIVE", 9,
                    UUID.randomUUID(), p.merchantId(), "Rail / Bus Pass Auto-Renew", "TRAVEL", 34900L, "MONTHLY", today.plusDays(6), "ACTIVE", 3);
            db.update("""
                INSERT INTO sentinel_alerts(id,merchant_id,alert_type,severity,channel,payload)
                VALUES (?,?,?,?,?,jsonb_build_object(
                    'summary','Synthetic Autopay renewal check: 1 unused mandate (₹299, 68 days idle) due in 2 days.',
                    'amountPaise',29900,
                    'integrationTarget','Paytm UPI Autopay Labels & Push',
                    'synthetic',true))
                """, UUID.randomUUID(), p.merchantId(), "RENEWAL_RADAR", "MEDIUM", "WEEKLY_SHIELD_HOOK");
        }
        LocalDate week = currentWeek();
        recompute(p, week);
        audit.record(p.merchantId(), p.userId(), "shield.demo.seeded", p.merchantId());
        return response(p, week);
    }

    @PostMapping("/mandates/{id}/decision")
    @Transactional
    public Map<String, Object> decide(
            @AuthenticationPrincipal MerchantPrincipal p,
            @PathVariable UUID id,
            @Valid @RequestBody MandateDecision body) {
        requireInteractiveUser(p);
        String nextStatus = body.action().equals("PAUSE") ? "PAUSED" : "ACTIVE";
        int updated = db.update(
                "UPDATE mandate_snapshots SET status=?, updated_at=now() WHERE id=? AND merchant_id=?",
                nextStatus, id, p.merchantId());
        if (updated != 1) throw ApiException.missing();
        LocalDate week = currentWeek();
        recompute(p, week);
        // Clear cached LLM briefing so the user knows to regenerate after changing evidence.
        db.update(
                "UPDATE weekly_shield_digests SET briefing_json=NULL, briefing_lang=NULL WHERE merchant_id=? AND week_start=?",
                p.merchantId(), week);
        audit.record(p.merchantId(), p.userId(), "shield.mandate." + body.action().toLowerCase(Locale.ROOT), id);
        return response(p, week);
    }

    @PostMapping("/weekly/briefing")
    @Transactional
    public LlmAssistant.Answer briefing(
            @AuthenticationPrincipal MerchantPrincipal p,
            @Valid @RequestBody BriefingRequest body) throws Exception {
        requireInteractiveUser(p);
        LocalDate week = currentWeek();
        if (db.queryForObject(
                "SELECT count(*) FROM weekly_shield_digests WHERE merchant_id=? AND week_start=?",
                Integer.class, p.merchantId(), week) == 0) {
            recompute(p, week);
        }
        var digest = db.queryForMap(
                "SELECT stuck_refund_paise,upcoming_mandates_paise,saved_paise,captured_week_paise,anomaly_score,leak_risk,week_start,pillars::text AS pillars FROM weekly_shield_digests WHERE merchant_id=? AND week_start=?",
                p.merchantId(), week);
        var mandates = db.queryForList(
                "SELECT id,label,category,amount_paise,next_debit,status,unused_days,source FROM mandate_snapshots WHERE merchant_id=? ORDER BY next_debit",
                p.merchantId());
        var alerts = db.queryForList(
                "SELECT id,alert_type,severity,channel,payload::text AS payload,created_at FROM sentinel_alerts WHERE merchant_id=? ORDER BY created_at DESC LIMIT 10",
                p.merchantId());
        var evidence = new ArrayList<LlmAssistant.Evidence>();
        evidence.add(new LlmAssistant.Evidence("digest", "WEEKLY_SHIELD_SNAPSHOT", digest));
        evidence.add(new LlmAssistant.Evidence("policy", "RESPONSIBLE_CROSS_SELL_RULE", Map.of(
                "creditSuppressedIf", "stuck_refund_paise > 0 OR anomaly_score >= 0.58 OR leak_risk == HIGH",
                "savingsRule", "Suggest micro Gold SIP/FD only from paused mandate savings or a calm week.",
                "note", "All mandate and preview data is SYNTHETIC. Do not claim real bank debits or execute any action.")));
        for (var m : mandates) {
            evidence.add(new LlmAssistant.Evidence("mandate-" + m.get("id"), "SYNTHETIC_UPI_AUTOPAY", m));
        }
        for (var a : alerts) {
            evidence.add(new LlmAssistant.Evidence("alert-" + a.get("id"), "SENTINEL_ALERT", a));
        }
        String lang = LlmAssistant.normalizeLanguage(body.language());
        String question = (body.question() == null || body.question().isBlank())
                ? "Summarize my weekly money check: what needs attention, which Autopay mandate should I review, what is saved, and why are credit or savings cards shown or paused?"
                : body.question().strip();
        var answer = llm.ask(
                "Explain this weekly money shield snapshot in calm, plain words. Highlight stuck refunds, unused upcoming mandates, paused savings, and why Credit is suppressed or shown. Use EXPLAIN as recommendation. Never invent numbers.",
                question, evidence, lang);
        db.update(
                "UPDATE weekly_shield_digests SET briefing_json=?::jsonb, briefing_lang=?, updated_at=now() WHERE merchant_id=? AND week_start=?",
                mapper.writeValueAsString(answer), lang, p.merchantId(), week);
        audit.record(p.merchantId(), p.userId(), "shield.ai.briefing", p.merchantId());
        return answer;
    }

    private void recompute(MerchantPrincipal p, LocalDate week) {
        long capturedWeek = db.queryForObject(
                "SELECT coalesce(sum(amount_paise),0) FROM payments WHERE merchant_id=? AND state='CAPTURED' AND created_at>=now()-interval '7 days'",
                Long.class, p.merchantId());
        long realRefunds = db.queryForObject(
                "SELECT coalesce(sum(amount_paise),0) FROM refunds WHERE merchant_id=? AND created_at>=now()-interval '7 days'",
                Long.class, p.merchantId());
        var mandates = db.queryForList(
                "SELECT label,category,amount_paise,status,unused_days,next_debit FROM mandate_snapshots WHERE merchant_id=?",
                p.merchantId());
        long upcoming = 0, saved = 0;
        boolean hasFlagged = false, hasTravel = false;
        LocalDate horizon = LocalDate.now(ZoneOffset.UTC).plusDays(7);
        for (var m : mandates) {
            long amt = ((Number) m.get("amount_paise")).longValue();
            String status = (String) m.get("status");
            LocalDate next = ((java.sql.Date) m.get("next_debit")).toLocalDate();
            if ("PAUSED".equals(status)) saved += amt;
            else if (!next.isAfter(horizon)) upcoming += amt;
            if ("FLAGGED".equals(status)) hasFlagged = true;
            if ("TRAVEL".equals(m.get("category"))) hasTravel = true;
        }
        double refundRatio = capturedWeek > 0 ? (double) realRefunds / capturedWeek : (realRefunds > 0 ? 1.0 : 0.0);
        double score = ai.anomaly(1.0, refundRatio, 0.0, 0);
        // Unresolved or recent refunds are surfaced clearly; no fake ledger entries are written.
        long stuckRefund = realRefunds;
        String leakRisk = (score >= 0.58 || refundRatio >= 0.30 || stuckRefund > 0 && capturedWeek > 0 && refundRatio >= 0.30)
                ? "HIGH"
                : (hasFlagged || upcoming >= 50000 ? "MEDIUM" : "LOW");
        boolean suppressCredit = stuckRefund > 0 && refundRatio >= 0.30 || score >= 0.58 || "HIGH".equals(leakRisk);
        var pillars = List.of(
                Map.of(
                        "pillar", "PAYMENTS",
                        "title", stuckRefund > 0 ? "Track refund status" : "Safe payment guard active",
                        "status", stuckRefund > 0 ? "ACTION" : "ACTIVE",
                        "detail", stuckRefund > 0
                                ? String.format("₹%.2f in refunds recorded in the last 7 days. Verify settlement before paying again.", stuckRefund / 100.0)
                                : "Deterministic UNKNOWN holds protect against duplicate debits across UPI and Card.",
                        "adapter", "Paytm Order History & Checkout Guard"),
                Map.of(
                        "pillar", "CREDIT",
                        "title", suppressCredit ? "Credit offer paused" : "Eligible: Postpaid / RuPay-on-UPI",
                        "status", suppressCredit ? "SUPPRESSED" : "ELIGIBLE_PREVIEW",
                        "detail", suppressCredit
                                ? "Held back by Sentinel safety gate while refund ratio or anomaly score is elevated. No unsolicited loan push."
                                : "Clean week with zero high-risk signals. Preview responsible limit check (simulation only).",
                        "adapter", "Paytm Postpaid & Lending Eligibility"),
                Map.of(
                        "pillar", "INSURANCE",
                        "title", hasTravel ? "Trip / commute micro-cover" : "Device & bill protection",
                        "status", hasTravel ? "CONTEXTUAL" : "PREVIEW",
                        "detail", hasTravel
                                ? "Recurring travel mandate detected in your weekly snapshot. Offer bite-sized ₹29 cover (simulation)."
                                : "Triggered only by real travel, clinic, or high-AOV electronics spends — never spam banners.",
                        "adapter", "Paytm Insurance Marketplace"),
                Map.of(
                        "pillar", "INVESTMENTS",
                        "title", saved > 0 ? String.format("Move ₹%.0f saved → Gold SIP", saved / 100.0) : "Start ₹50/week Gold gullak",
                        "status", saved > 0 ? "READY" : "PREVIEW",
                        "detail", saved > 0
                                ? String.format("You paused ₹%.2f of idle Autopay this week. Channel it into Paytm Gold SIP or FD (simulation).", saved / 100.0)
                                : "Calm week detected. Round up or set a tiny weekly goal once you trust the digest.",
                        "adapter", "Paytm Money / Digital Gold SIP"));
        try {
            db.update("""
                INSERT INTO weekly_shield_digests(id,merchant_id,user_id,week_start,stuck_refund_paise,upcoming_mandates_paise,saved_paise,captured_week_paise,anomaly_score,leak_risk,pillars)
                VALUES (?,?,?,?,?,?,?,?,?,?,?::jsonb)
                ON CONFLICT (merchant_id, week_start) DO UPDATE SET
                    stuck_refund_paise=excluded.stuck_refund_paise,
                    upcoming_mandates_paise=excluded.upcoming_mandates_paise,
                    saved_paise=excluded.saved_paise,
                    captured_week_paise=excluded.captured_week_paise,
                    anomaly_score=excluded.anomaly_score,
                    leak_risk=excluded.leak_risk,
                    pillars=excluded.pillars,
                    updated_at=now()
                """, UUID.randomUUID(), p.merchantId(), p.userId(), week,
                    stuckRefund, upcoming, saved, capturedWeek, score, leakRisk,
                    mapper.writeValueAsString(pillars));
        } catch (Exception e) {
            throw new IllegalStateException("Could not save weekly digest", e);
        }
    }

    private Map<String, Object> response(MerchantPrincipal p, LocalDate week) {
        var digest = new HashMap<>(db.queryForMap(
                "SELECT id,week_start,stuck_refund_paise,upcoming_mandates_paise,saved_paise,captured_week_paise,anomaly_score,leak_risk,pillars::text AS pillars,briefing_json::text AS briefing_json,briefing_lang,updated_at FROM weekly_shield_digests WHERE merchant_id=? AND week_start=?",
                p.merchantId(), week));
        try {
            digest.put("pillars", mapper.readValue((String) digest.get("pillars"), List.class));
            String b = (String) digest.remove("briefing_json");
            digest.put("briefing", b == null ? null : mapper.readValue(b, Map.class));
        } catch (Exception e) {
            throw ApiException.conflict("Digest serialization error");
        }
        var mandates = db.queryForList(
                "SELECT id,label,category,amount_paise,frequency,next_debit,status,unused_days,source FROM mandate_snapshots WHERE merchant_id=? ORDER BY next_debit",
                p.merchantId());
        var alertsRaw = db.queryForList(
                "SELECT id,alert_type,severity,channel,payload::text AS payload,created_at FROM sentinel_alerts WHERE merchant_id=? ORDER BY created_at DESC LIMIT 10",
                p.merchantId());
        var alerts = new ArrayList<Map<String, Object>>();
        for (var row : alertsRaw) {
            var copy = new HashMap<>(row);
            try {
                copy.put("payload", mapper.readValue((String) copy.get("payload"), Map.class));
            } catch (Exception ignored) {}
            alerts.add(copy);
        }
        return Map.of(
                "simulated", true,
                "configured", llm.configured(),
                "digest", digest,
                "mandates", mandates,
                "alerts", alerts,
                "adapters", List.of(
                        Map.of("name", "Event Source", "current", "PostgreSQL outbox_events", "paytm", "Kafka topics / AA FIP feed"),
                        Map.of("name", "Autopay Feed", "current", "mandate_snapshots (synthetic)", "paytm", "Paytm UPI Autopay Labels API"),
                        Map.of("name", "Family Safety", "current", "sentinel_alerts (UPI_CIRCLE_HOOK)", "paytm", "Paytm UPI Circle primary push"),
                        Map.of("name", "Cross-Sell Gate", "current", "Policy engine on digest row", "paytm", "Postpaid / Insurance / Paytm Money")));
    }
}
