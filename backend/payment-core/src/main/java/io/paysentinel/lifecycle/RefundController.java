package io.paysentinel.lifecycle;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
public class RefundController {
    private final RefundStore store;
    private final RefundFlow flow;

    public RefundController(RefundStore store, RefundFlow flow) {
        this.store = store;
        this.flow = flow;
    }

    public record Create(
            @Min(1) @Max(100000000000L) long amountPaise,
            @NotNull @Pattern(regexp = "success|decline|lost_response") String scenario) {}

    @PostMapping("/api/v1/payments/{paymentId}/refunds")
    public ResponseEntity<RefundStore.Refund> create(
            @AuthenticationPrincipal MerchantPrincipal p,
            @PathVariable UUID paymentId,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Create body) {
        return result(
                flow.create(p.merchantId(), paymentId, body.amountPaise(), body.scenario(), key));
    }

    @GetMapping("/api/v1/refunds")
    public OrderService.Page<RefundStore.Refund> list(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return store.list(p.merchantId(), limit, offset);
    }

    @GetMapping("/api/v1/refunds/{id}")
    public RefundStore.Refund get(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return store.find(id, p.merchantId());
    }

    @PostMapping("/api/v1/refunds/{id}/recheck")
    public ResponseEntity<RefundStore.Refund> recheck(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return result(flow.recheck(p.merchantId(), id));
    }

    private ResponseEntity<RefundStore.Refund> result(RefundStore.Refund r) {
        return ResponseEntity.status(
                        r.status().equals("SUCCEEDED") || r.status().equals("FAILED")
                                ? HttpStatus.OK
                                : HttpStatus.ACCEPTED)
                .body(r);
    }
}
