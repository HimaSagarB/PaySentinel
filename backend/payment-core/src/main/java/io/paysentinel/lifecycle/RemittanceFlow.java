package io.paysentinel.lifecycle;

import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

@Service
public class RemittanceFlow {
    private final RemittanceStore store;
    private final FinancialProvider provider;

    public RemittanceFlow(RemittanceStore store, FinancialProvider provider) {
        this.store = store;
        this.provider = provider;
    }

    public RemittanceStore.Remittance run(UUID merchant, UUID payment) {
        var reservation = store.reserve(merchant, payment);
        var r = reservation.remittance();
        if (!reservation.dispatch()) return r;
        if (reservation.recovering()) {
            try {
                return store.confirm(merchant, r.id(), provider.queryRemittance(payment));
            } catch (HttpClientErrorException.NotFound absent) {
                if (r.status().equals("UNKNOWN")) return r;
            } catch (RestClientException unavailable) {
                return store.uncertain(merchant, r.id());
            } catch (IllegalArgumentException invalid) {
                return store.uncertain(merchant, r.id());
            }
        }
        try {
            return store.confirm(merchant, r.id(), provider.remit(payment));
        } catch (RestClientException unavailable) {
            return store.uncertain(merchant, r.id());
        } catch (IllegalArgumentException invalid) {
            return store.uncertain(merchant, r.id());
        }
    }

    public RemittanceStore.Remittance recheck(UUID merchant, UUID id) {
        var r = store.find(id, merchant);
        if (r.status().equals("COMPLETED")) return r;
        try {
            return store.confirm(merchant, id, provider.queryRemittance(r.paymentId()));
        } catch (HttpClientErrorException.NotFound absent) {
            return r;
        } catch (RestClientException unavailable) {
            return r;
        } catch (IllegalArgumentException invalid) {
            return store.uncertain(merchant, id);
        }
    }
}
