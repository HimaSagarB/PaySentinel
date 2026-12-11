package io.paysentinel.payments;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
class RoutedProvider implements ProviderAdapter {
    private final ProviderDirectory directory;

    RoutedProvider(ProviderDirectory directory) {
        this.directory = directory;
    }

    @Override
    public Receipt authorize(
            String provider, UUID payment, long amount, String method, String instrument) {
        return directory.call(
                provider,
                "AUTHORIZE",
                () ->
                        directory
                                .client(provider)
                                .post()
                                .uri("/provider/v1/authorizations")
                                .body(
                                        Map.of(
                                                "paymentReference",
                                                payment,
                                                "operationKey",
                                                key("authorize", payment),
                                                "amountPaise",
                                                amount,
                                                "method",
                                                method,
                                                "instrument",
                                                instrument))
                                .retrieve()
                                .body(Receipt.class));
    }

    @Override
    public Receipt capture(String provider, UUID payment) {
        return directory.call(
                provider,
                "CAPTURE",
                () ->
                        directory
                                .client(provider)
                                .post()
                                .uri("/provider/v1/transactions/{id}/capture", payment)
                                .body(Map.of("operationKey", key("capture", payment)))
                                .retrieve()
                                .body(Receipt.class));
    }

    @Override
    public Receipt query(String provider, UUID payment) {
        return directory.call(
                provider,
                "QUERY",
                () ->
                        directory
                                .client(provider)
                                .get()
                                .uri("/provider/v1/transactions/{id}", payment)
                                .retrieve()
                                .body(Receipt.class));
    }

    static UUID key(String operation, UUID payment) {
        return UUID.nameUUIDFromBytes((operation + ":" + payment).getBytes(StandardCharsets.UTF_8));
    }
}
