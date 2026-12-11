package io.paysentinel.payments;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/payments")
class PaymentController {
    private final PaymentStore store;
    private final PaymentService service;
    private final ObservationRegistry observations;

    PaymentController(PaymentStore store, PaymentService service, ObservationRegistry observations) {
        this.store = store;
        this.service = service;
        this.observations = observations;
    }

    record CreatePayment(
            @NotNull UUID orderId,
            @NotNull @Pattern(regexp = "UPI|CARD") String method,
            @NotBlank @Size(max = 40) String instrument) {}

    @PostMapping
    ResponseEntity<PaymentStore.Payment> pay(
            @AuthenticationPrincipal MerchantPrincipal p,
            HttpServletRequest request,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CreatePayment req) {
        return result(Observation.createNotStarted("paysentinel.payment.create", observations)
                .lowCardinalityKeyValue("method", req.method())
                .observe(() -> service.pay(
                        p.merchantId(),
                        req.orderId(),
                        req.method(),
                        req.instrument(),
                        key,
                        request.getRemoteAddr())));
    }

    @GetMapping
    OrderService.Page<PaymentStore.Payment> list(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return store.list(p.merchantId(), limit, offset);
    }

    @GetMapping("/{id}")
    PaymentStore.Payment get(@AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return store.find(id, p.merchantId());
    }

    @GetMapping("/{id}/timeline")
    List<Map<String, Object>> timeline(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return store.timeline(id, p.merchantId());
    }

    @PostMapping("/{id}/recheck")
    ResponseEntity<PaymentStore.Payment> recheck(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return result(Observation.createNotStarted("paysentinel.payment.recheck", observations)
                .observe(() -> service.recheck(p.merchantId(), id)));
    }

    public static ResponseEntity<PaymentStore.Payment> result(PaymentStore.Payment p) {
        return ResponseEntity.status(
                        Set.of("UNKNOWN", "PROCESSING", "CAPTURE_PENDING").contains(p.state())
                                ? HttpStatus.ACCEPTED
                                : HttpStatus.OK)
                .body(p);
    }
}
