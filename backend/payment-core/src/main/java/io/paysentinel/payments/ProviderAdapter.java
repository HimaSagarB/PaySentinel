package io.paysentinel.payments;

import java.util.UUID;

public interface ProviderAdapter {
    record Receipt(
            UUID reference,
            UUID paymentReference,
            long amountPaise,
            String currency,
            String method,
            String state) {}

    Receipt authorize(String provider, UUID payment, long amount, String method, String instrument);

    Receipt capture(String provider, UUID payment);

    Receipt query(String provider, UUID payment);
}
