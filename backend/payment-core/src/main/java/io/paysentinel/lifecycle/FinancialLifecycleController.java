package io.paysentinel.lifecycle;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
public class FinancialLifecycleController {
    private final RemittanceStore remittances;
    private final RemittanceFlow remittanceFlow;
    private final SettlementStore settlements;
    private final SettlementFlow settlementFlow;
    private final SettlementSchedules schedules;

    public FinancialLifecycleController(
            RemittanceStore remittances,
            RemittanceFlow remittanceFlow,
            SettlementStore settlements,
            SettlementFlow settlementFlow,
            SettlementSchedules schedules) {
        this.remittances = remittances;
        this.remittanceFlow = remittanceFlow;
        this.settlements = settlements;
        this.settlementFlow = settlementFlow;
        this.schedules = schedules;
    }

    @GetMapping("/api/v1/operations/settlement-schedule")
    public SettlementSchedules.Schedule schedule(@AuthenticationPrincipal MerchantPrincipal p) {
        return schedules.get(p.merchantId());
    }

    @PutMapping("/api/v1/operations/settlement-schedule")
    public SettlementSchedules.Schedule configureSchedule(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestBody SettlementSchedules.Schedule request) {
        return schedules.configure(p.merchantId(), p.userId(), request);
    }

    public record RunSettlement(
            @NotBlank String businessReference,
            @Min(1) @Max(100000000000L) long amountPaise,
            @NotNull @Pattern(regexp = "success|decline|lost_response") String scenario) {}

    @GetMapping("/api/v1/remittances")
    public OrderService.Page<RemittanceStore.Remittance> remittances(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return remittances.list(p.merchantId(), limit, offset);
    }

    @GetMapping("/api/v1/remittances/{id}")
    public RemittanceStore.Remittance remittance(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return remittances.find(id, p.merchantId());
    }

    @PostMapping("/api/v1/operations/remittances/{paymentId}/run")
    public ResponseEntity<RemittanceStore.Remittance> remit(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID paymentId) {
        var r = remittanceFlow.run(p.merchantId(), paymentId);
        return ResponseEntity.status(
                        r.status().equals("COMPLETED") ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .body(r);
    }

    @PostMapping("/api/v1/operations/remittances/{id}/recheck")
    public ResponseEntity<RemittanceStore.Remittance> recheckRemittance(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        var r = remittanceFlow.recheck(p.merchantId(), id);
        return ResponseEntity.status(
                        r.status().equals("COMPLETED") ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .body(r);
    }

    @GetMapping("/api/v1/settlements")
    public OrderService.Page<SettlementStore.Settlement> settlements(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return settlements.list(p.merchantId(), limit, offset);
    }

    @GetMapping("/api/v1/settlements/{id}")
    public SettlementStore.Settlement settlement(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return settlements.find(id, p.merchantId());
    }

    @GetMapping("/api/v1/settlements/{id}/items")
    public List<SettlementStore.Item> items(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return settlements.items(p.merchantId(), id);
    }

    @GetMapping(value = "/api/v1/settlements/report.csv", produces = "text/csv")
    public ResponseEntity<String> report(@AuthenticationPrincipal MerchantPrincipal p) {
        var rows = settlements.list(p.merchantId(), 100, 0);
        var csv =
                new StringBuilder(
                        "settlement_id,business_reference,amount_paise,currency,status,provider_reference,created_at\n");
        for (var s : rows.items())
            csv.append(s.id())
                    .append(',')
                    .append(s.businessReference())
                    .append(',')
                    .append(s.amountPaise())
                    .append(',')
                    .append(s.currency())
                    .append(',')
                    .append(s.status())
                    .append(',')
                    .append(s.providerReference() == null ? "" : s.providerReference())
                    .append(',')
                    .append(s.createdAt())
                    .append('\n');
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=settlements.csv")
                .body(csv.toString());
    }

    @PostMapping("/api/v1/operations/settlements/run")
    public ResponseEntity<SettlementStore.Settlement> run(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody RunSettlement body) {
        var s =
                settlementFlow.run(
                        p.merchantId(),
                        body.businessReference(),
                        body.amountPaise(),
                        body.scenario(),
                        key);
        return ResponseEntity.status(
                        Set.of("COMPLETED", "FAILED").contains(s.status())
                                ? HttpStatus.OK
                                : HttpStatus.ACCEPTED)
                .body(s);
    }

    @PostMapping("/api/v1/operations/settlements/{id}/recheck")
    public ResponseEntity<SettlementStore.Settlement> recheckSettlement(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        var s = settlementFlow.recheck(p.merchantId(), id);
        return ResponseEntity.status(
                        Set.of("COMPLETED", "FAILED").contains(s.status())
                                ? HttpStatus.OK
                                : HttpStatus.ACCEPTED)
                .body(s);
    }
}
