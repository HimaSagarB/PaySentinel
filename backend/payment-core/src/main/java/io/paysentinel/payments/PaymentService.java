package io.paysentinel.payments;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.Set;
import java.util.UUID;

@Service
public class PaymentService {
    private final PaymentStore store;
    private final ProviderAdapter provider;
    private final RiskService risk;

    public PaymentService(PaymentStore store, ProviderAdapter provider, RiskService risk) {
        this.store = store;
        this.provider = provider;
        this.risk = risk;
    }

    // No DB transaction spans any provider HTTP call.
    public PaymentStore.Payment pay(
            UUID merchant, UUID order, String method, String instrument, String key) {
        return pay(merchant, order, method, instrument, key, "unknown");
    }

    public PaymentStore.Payment pay(
            UUID merchant, UUID order, String method, String instrument, String key, String ip) {
        risk.guard(merchant, order, method, instrument, key, ip);
        var reservation = store.reserve(order, merchant, method, instrument, key);
        if (!reservation.dispatch()) return reservation.payment();
        return reservation.recovering()
                ? recover(reservation.payment())
                : dispatch(reservation.payment());
    }

    private PaymentStore.Payment dispatch(PaymentStore.Payment p) {
        ProviderAdapter.Receipt receipt;
        if (p.state().equals("PROCESSING")) {
            try {
                receipt =
                        provider.authorize(
                                p.providerCode(),
                                p.id(),
                                p.amountPaise(),
                                p.method(),
                                p.instrument());
            } catch (RestClientException | CallNotPermittedException | BulkheadFullException ex) {
                return store.uncertain(p.id(), p.merchantId(), "AUTHORIZE");
            }
            try {
                p = store.authorized(p.id(), p.merchantId(), receipt);
            } catch (IllegalArgumentException ex) {
                return store.uncertain(p.id(), p.merchantId(), "AUTHORIZE");
            }
        }
        if (!p.state().equals("CAPTURE_PENDING")) return p;
        try {
            receipt = provider.capture(p.providerCode(), p.id());
        } catch (RestClientException | CallNotPermittedException | BulkheadFullException ex) {
            return store.uncertain(p.id(), p.merchantId(), "CAPTURE");
        }
        try {
            return store.confirmed(p.id(), p.merchantId(), receipt);
        } catch (IllegalArgumentException ex) {
            return store.uncertain(p.id(), p.merchantId(), "CAPTURE");
        }
    }

    public PaymentStore.Payment recheck(UUID merchant, UUID payment) {
        var p = store.find(payment, merchant);
        if (!Set.of("UNKNOWN", "PROCESSING", "AUTHORIZED", "CAPTURE_PENDING").contains(p.state()))
            return p;
        // Observing a final result is safe even while another dispatcher holds a lease.
        ProviderAdapter.Receipt receipt;
        try {
            receipt = provider.query(p.providerCode(), payment);
        } catch (HttpClientErrorException.NotFound absent) {
            if (p.state().equals("UNKNOWN"))
                return p; // Absence is not proof that an uncertain operation failed.
            if (store.claimRecovery(payment, merchant))
                return dispatch(store.find(payment, merchant));
            return p;
        } catch (RestClientException | CallNotPermittedException | BulkheadFullException ex) {
            return p;
        }
        try {
            if (Set.of("CAPTURED", "DECLINED").contains(receipt.state()))
                return store.confirmed(payment, merchant, receipt);
            if (receipt.state().equals("AUTHORIZED") && store.claimRecovery(payment, merchant)) {
                var authorized = store.authorized(payment, merchant, receipt);
                return dispatch(authorized);
            }
        } catch (IllegalArgumentException invalidReceipt) {
            // A mismatched provider response supplies no evidence for a final transition.
            return store.find(payment, merchant);
        }
        return store.find(payment, merchant);
    }

    private PaymentStore.Payment recover(PaymentStore.Payment p) {
        ProviderAdapter.Receipt receipt;
        try {
            receipt = provider.query(p.providerCode(), p.id());
        } catch (HttpClientErrorException.NotFound absent) {
            return dispatch(p);
        } catch (RestClientException | CallNotPermittedException | BulkheadFullException ex) {
            return store.uncertain(p.id(), p.merchantId(), "AUTHORIZE");
        }
        try {
            if (Set.of("CAPTURED", "DECLINED").contains(receipt.state()))
                return store.confirmed(p.id(), p.merchantId(), receipt);
            return dispatch(store.authorized(p.id(), p.merchantId(), receipt));
        } catch (IllegalArgumentException invalidReceipt) {
            return store.uncertain(p.id(), p.merchantId(), "AUTHORIZE");
        }
    }
}
