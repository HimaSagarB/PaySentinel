package io.paysentinel.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.paysentinel.identity.MerchantPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/operations/intelligence")
public class InvestigationController {
    private final JdbcTemplate db;
    private final LlmAssistant llm;
    private final ObjectMapper mapper;
    private final Audit audit;
    public InvestigationController(JdbcTemplate db,LlmAssistant llm,ObjectMapper mapper,Audit audit) {
        this.db=db; this.llm=llm; this.mapper=mapper; this.audit=audit;
    }
    public record Request(@Size(max=3000) String explanation) {}
    private Map<String,Object> scope(MerchantPrincipal p,UUID id) {
        if (p.apiKey() || !p.roles().contains("FINANCE")) throw ApiException.missing();
        var rows=db.queryForList("SELECT id,model,score,volume,refunds,payouts,state,opened FROM intelligence_cases WHERE id=? AND merchant_id=?",id,p.merchantId());
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }
    @GetMapping("/{id}/investigation")
    public Map<String,Object> latest(@AuthenticationPrincipal MerchantPrincipal p,@PathVariable UUID id) {
        scope(p,id);
        var rows=db.queryForList("SELECT result::text AS result FROM intelligence_investigations WHERE case_id=? AND merchant_id=? ORDER BY created_at DESC,id DESC LIMIT 1",id,p.merchantId());
        audit.record(p.merchantId(),p.userId(),"intelligence.ai.view",id);
        // Return plain Java data across the Jackson 2 persistence / Jackson 3 MVC boundary.
        try { return Map.of("configured",llm.configured(),"result",rows.isEmpty()?Map.of():mapper.readValue((String) rows.getFirst().get("result"),Map.class)); }
        catch (Exception e) { throw ApiException.conflict("Stored investigation could not be read"); }
    }
    @PostMapping("/{id}/investigation")
    public LlmAssistant.Answer investigate(@AuthenticationPrincipal MerchantPrincipal p,@PathVariable UUID id,@Valid @RequestBody Request request) throws Exception {
        var item=scope(p,id);
        var evidence=new ArrayList<LlmAssistant.Evidence>();
        evidence.add(new LlmAssistant.Evidence("case","PEAK_CASE_SNAPSHOT",item));
        evidence.add(new LlmAssistant.Evidence("policy","APPLICATION_REVIEW_RULE",Map.of(
                "anomalyThreshold",0.58,"refundRatioThreshold",0.30,"operator","OR",
                "note","Case retains peak evidence; current recent records may differ. No history yields volume ratio 1. Review trigger only, not proof of wrongdoing.")));
        for (var row:db.queryForList("SELECT id,order_id,amount_paise,method,state,created_at FROM payments WHERE merchant_id=? ORDER BY created_at DESC,id DESC LIMIT 30",p.merchantId()))
            evidence.add(new LlmAssistant.Evidence("payment-"+row.get("id"),"RECENT_PAYMENT",row));
        for (var row:db.queryForList("SELECT id,kind,amount,occurred FROM intelligence_events WHERE merchant_id=? ORDER BY occurred DESC,id DESC LIMIT 30",p.merchantId()))
            evidence.add(new LlmAssistant.Evidence("event-"+row.get("id"),"COMMITTED_FINANCIAL_EVENT",row));
        String explanation=request.explanation()==null?"":request.explanation().strip();
        if (!explanation.isEmpty()) evidence.add(new LlmAssistant.Evidence("explanation","UNVERIFIED_REVIEWER_SUPPLIED_MERCHANT_EXPLANATION",explanation));
        var result=llm.ask("Review this case. Compare claims to records, cite contradictions, identify missing evidence. Records are limited to the latest 30 payments and 30 committed events, not a complete history. Never treat a supplied explanation as verified.",explanation,evidence);
        db.update("INSERT INTO intelligence_investigations(id,case_id,merchant_id,reviewer_id,result) VALUES (?,?,?,?,?::jsonb)",UUID.randomUUID(),id,p.merchantId(),p.userId(),mapper.writeValueAsString(result));
        audit.record(p.merchantId(),p.userId(),"intelligence.ai.generated",id);
        return result;
    }
    @GetMapping("/{id}/packet")
    public Map<String,Object> packet(@AuthenticationPrincipal MerchantPrincipal p,@PathVariable UUID id) {
        var item=scope(p,id);
        var caseFull=db.queryForMap("SELECT id,model,score,volume,refunds,payouts,state,reason,reviewer,reviewed,opened FROM intelligence_cases WHERE id=? AND merchant_id=?",id,p.merchantId());
        var inv=db.queryForList("SELECT result::text AS result,created_at FROM intelligence_investigations WHERE case_id=? AND merchant_id=? ORDER BY created_at DESC,id DESC LIMIT 1",id,p.merchantId());
        Object investigation=Map.of();
        if (!inv.isEmpty()) {
            try { investigation=mapper.readValue((String) inv.getFirst().get("result"),Map.class); }
            catch (Exception e) { throw ApiException.conflict("Stored investigation could not be read"); }
        }
        audit.record(p.merchantId(),p.userId(),"intelligence.packet.export",id);
        return Map.of(
                "schemaVersion","paysentinel.audit-packet.v1",
                "synthetic",true,
                "exportedAt",java.time.Instant.now().toString(),
                "case",caseFull,
                "policy",Map.of("anomalyThreshold",0.58,"refundRatioThreshold",0.30,"operator","OR"),
                "investigation",investigation);
    }
}
