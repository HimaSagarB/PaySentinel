package io.paysentinel.lifecycle;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/operations/reconciliation")
public class ReconciliationController {
    private final ReconciliationFlow flow;
    private final ReconciliationStore store;

    public ReconciliationController(ReconciliationFlow flow, ReconciliationStore store) {
        this.flow = flow;
        this.store = store;
    }

    public record RunRequest(@NotNull UUID reportId) {}

    public record Resolution(@NotNull String action, @NotBlank String reason) {}

    @PostMapping(value = "/import", consumes = "text/csv")
    public ReconciliationStore.Report importCsv(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestHeader(value = "X-Report-Name", defaultValue = "Imported provider report")
                    String name,
            @RequestBody String csv) {
        return flow.importCsv(p.merchantId(), p.userId(), name, csv);
    }

    @PostMapping("/fetch")
    public ReconciliationStore.Report fetch(@AuthenticationPrincipal MerchantPrincipal p) {
        return flow.fetch(p.merchantId(), p.userId());
    }

    @GetMapping("/reports")
    public OrderService.Page<ReconciliationStore.Report> reports(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return store.reports(p.merchantId(), limit, offset);
    }

    @PostMapping("/run")
    public ReconciliationStore.Run run(
            @AuthenticationPrincipal MerchantPrincipal p, @Valid @RequestBody RunRequest body) {
        return store.run(p.merchantId(), p.userId(), body.reportId());
    }

    @GetMapping("/runs/{id}")
    public ReconciliationStore.Run getRun(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return store.getRun(id, p.merchantId());
    }

    @GetMapping("/discrepancies")
    public OrderService.Page<Map<String, Object>> discrepancies(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return store.discrepancies(p.merchantId(), limit, offset);
    }

    @GetMapping("/discrepancies/{id}/history")
    public List<Map<String, Object>> history(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return store.history(p.merchantId(), id);
    }

    @PostMapping("/discrepancies/{id}/resolve")
    public Map<String, Object> resolve(
            @AuthenticationPrincipal MerchantPrincipal p,
            @PathVariable UUID id,
            @Valid @RequestBody Resolution body) {
        return store.resolve(p.merchantId(), p.userId(), id, body.action(), body.reason());
    }
}
