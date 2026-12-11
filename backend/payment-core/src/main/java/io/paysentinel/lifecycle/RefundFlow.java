package io.paysentinel.lifecycle;

import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.Set;
import java.util.UUID;

@Service
public class RefundFlow {
    private final RefundStore store;
    private final FinancialProvider provider;

    public RefundFlow(RefundStore store, FinancialProvider provider) {
        this.store = store;
        this.provider = provider;
    }

    public RefundStore.Refund create(
            UUID merchant, UUID payment, long amount, String scenario, String key) {
        var reservation = store.reserve(merchant, payment, amount, scenario, key);
        if (!reservation.dispatch()) return reservation.refund();
        var r = reservation.refund();
        if (reservation.recovering()) {
            try {
                return finish(r, provider.queryRefund(r.id()));
            } catch (HttpClientErrorException.NotFound absent) {
                /* Original operation has no provider record. */
            } catch (RestClientException unavailable) {
                return store.uncertain(merchant, r.id());
            }
        }
        try {
            return finish(r, provider.refund(r.paymentId(), r.id(), r.amountPaise(), r.scenario()));
        } catch (RestClientException unavailable) {
            return store.uncertain(merchant, r.id());
        }
    }

    public RefundStore.Refund recheck(UUID merchant, UUID id) {
        var r = store.find(id, merchant);
        if (Set.of("SUCCEEDED", "FAILED").contains(r.status())) return r;
        try {
            return finish(r, provider.queryRefund(id));
        } catch (HttpClientErrorException.NotFound absent) {
            return r;
        } catch (RestClientException unavailable) {
            return r;
        }
    }

    private RefundStore.Refund finish(
            RefundStore.Refund r, FinancialProvider.RefundReceipt receipt) {
        try {
            return store.confirm(r.merchantId(), r.id(), receipt);
        } catch (IllegalArgumentException invalid) {
            return store.uncertain(r.merchantId(), r.id());
        }
    }
}
