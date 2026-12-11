package io.paysentinel.lifecycle;

import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

@Service
public class SettlementFlow {
    private final SettlementStore store;
    private final FinancialProvider provider;

    public SettlementFlow(SettlementStore store, FinancialProvider provider) {
        this.store = store;
        this.provider = provider;
    }

    public SettlementStore.Settlement run(
            UUID merchant, String reference, long amount, String scenario, String key) {
        var reservation = store.reserve(merchant, reference, amount, scenario, key);
        var s = reservation.settlement();
        if (!reservation.dispatch()) return s;
        if (reservation.recovering()) {
            try {
                return finish(s, provider.queryPayout(s.id()));
            } catch (HttpClientErrorException.NotFound absent) {
                /* Stable operation has not reached provider yet. */
            } catch (RestClientException unavailable) {
                return store.uncertain(merchant, s.id());
            }
        }
        try {
            return finish(s, provider.payout(s.id(), merchant, s.amountPaise(), s.scenario()));
        } catch (RestClientException unavailable) {
            return store.uncertain(merchant, s.id());
        }
    }

    public SettlementStore.Settlement recheck(UUID merchant, UUID id) {
        var s = store.find(id, merchant);
        if (s.status().equals("COMPLETED") || s.status().equals("FAILED")) return s;
        try {
            return finish(s, provider.queryPayout(id));
        } catch (HttpClientErrorException.NotFound absent) {
            return s;
        } catch (RestClientException unavailable) {
            return s;
        }
    }

    private SettlementStore.Settlement finish(
            SettlementStore.Settlement s, FinancialProvider.PayoutReceipt r) {
        try {
            return store.confirm(s.merchantId(), s.id(), r);
        } catch (IllegalArgumentException invalid) {
            return store.uncertain(s.merchantId(), s.id());
        }
    }
}
