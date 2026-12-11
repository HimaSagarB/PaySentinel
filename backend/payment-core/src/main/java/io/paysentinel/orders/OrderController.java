package io.paysentinel.orders;

import io.paysentinel.identity.MerchantPrincipal;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
class OrderController {
    private final OrderService service;

    OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    OrderService.OrderView create(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody OrderService.CreateOrder body) {
        return service.create(p, key, body);
    }

    @GetMapping
    OrderService.Page<OrderService.OrderView> list(
            @AuthenticationPrincipal MerchantPrincipal p,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.list(p.merchantId(), limit, offset);
    }

    @GetMapping("/{id}")
    OrderService.OrderView get(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return service.find(id, p.merchantId(), false);
    }

    @PostMapping("/{id}/cancel")
    OrderService.OrderView cancel(
            @AuthenticationPrincipal MerchantPrincipal p, @PathVariable UUID id) {
        return service.cancel(p, id);
    }
}
