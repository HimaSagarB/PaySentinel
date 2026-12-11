package io.paysentinelprovider;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/provider/v1")
class ProviderController {
    private final ProviderStore store;
    private final ProviderFaults faults;

    ProviderController(ProviderStore store, ProviderFaults faults) {
        this.store = store;
        this.faults = faults;
    }

    record Authorization(
            @NotNull UUID paymentReference,
            @NotNull UUID operationKey,
            @Min(1) @Max(100000000000L) long amountPaise,
            @NotNull @Pattern(regexp = "UPI|CARD") String method,
            @NotBlank @Size(max = 40) String instrument) {}

    record Capture(@NotNull UUID operationKey) {}

    record Refund(
            @NotNull UUID refundReference,
            @NotNull UUID operationKey,
            @Min(1) @Max(100000000000L) long amountPaise,
            @NotNull @Pattern(regexp = "success|decline|lost_response") String scenario) {}

    record Remittance(@NotNull UUID operationKey) {}

    record Payout(
            @NotNull UUID settlementReference,
            @NotNull UUID operationKey,
            @NotNull UUID merchantReference,
            @Min(1) @Max(100000000000L) long amountPaise,
            @NotNull @Pattern(regexp = "success|decline|lost_response") String scenario) {}

    @PostMapping("/authorizations")
    ProviderStore.Transaction authorize(@Valid @RequestBody Authorization req) {
        faults.before();
        return store.authorize(req, faults.decline(req.paymentReference()));
    }

    @PostMapping("/transactions/{paymentReference}/capture")
    ProviderStore.Transaction capture(
            @PathVariable UUID paymentReference, @Valid @RequestBody Capture req) {
        faults.before();
        var result = store.capture(paymentReference, req.operationKey());
        // The proxied service transaction has committed before this deterministic response loss.
        if (result.loseResponse() || faults.lose(paymentReference))
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT);
        return result.transaction();
    }

    @GetMapping("/transactions/{paymentReference}")
    ProviderStore.Transaction query(@PathVariable UUID paymentReference) {
        faults.before();
        return store.query(paymentReference);
    }

    @PostMapping("/transactions/{paymentReference}/refunds")
    ProviderStore.RefundReceipt refund(
            @PathVariable UUID paymentReference, @Valid @RequestBody Refund req) {
        faults.before();
        var result = store.refund(paymentReference, req);
        if (result.loseResponse()) throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT);
        return result.receipt();
    }

    @GetMapping("/refunds/{refundReference}")
    ProviderStore.RefundReceipt queryRefund(@PathVariable UUID refundReference) {
        faults.before();
        return store.queryRefund(refundReference);
    }

    @PostMapping("/transactions/{paymentReference}/remittance")
    ProviderStore.RemittanceReceipt remit(
            @PathVariable UUID paymentReference, @Valid @RequestBody Remittance req) {
        faults.before();
        return store.remit(paymentReference, req.operationKey());
    }

    @GetMapping("/remittances/{paymentReference}")
    ProviderStore.RemittanceReceipt queryRemittance(@PathVariable UUID paymentReference) {
        faults.before();
        return store.queryRemittance(paymentReference);
    }

    @PostMapping("/payouts")
    ProviderStore.PayoutReceipt payout(@Valid @RequestBody Payout req) {
        faults.before();
        var result = store.payout(req);
        if (result.loseResponse()) throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT);
        return result.receipt();
    }

    @GetMapping("/payouts/{settlementReference}")
    ProviderStore.PayoutReceipt queryPayout(@PathVariable UUID settlementReference) {
        faults.before();
        return store.queryPayout(settlementReference);
    }

    @GetMapping("/reports/settlement")
    java.util.List<java.util.Map<String, Object>> report() {
        faults.before();
        return faults.report(store.report());
    }

    @GetMapping("/health")
    java.util.Map<String, Object> health() {
        return faults.health();
    }

    @PutMapping("/behavior")
    ProviderFaults.Behavior behavior(@Valid @RequestBody ProviderFaults.Behavior body) {
        return faults.configure(body);
    }

    @GetMapping("/behavior")
    ProviderFaults.Behavior behavior() {
        return faults.current();
    }
}
