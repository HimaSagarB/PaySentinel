package io.paysentinel.lifecycle;

import io.paysentinel.payments.ProviderDirectory;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
public class FinancialProvider {
    private final ProviderDirectory directory;
    private final JdbcTemplate jdbc;

    public FinancialProvider(ProviderDirectory directory, JdbcTemplate jdbc) {
        this.directory = directory;
        this.jdbc = jdbc;
    }

    private RestClient paymentClient(UUID payment) {
        String code =
                jdbc.queryForObject(
                        "SELECT provider_code FROM payments WHERE id=?", String.class, payment);
        return directory.client(code);
    }

    private RestClient refundClient(UUID refund) {
        String code =
                jdbc.queryForObject(
                        "SELECT p.provider_code FROM payments p JOIN refunds r ON r.payment_id=p.id"
                                + " WHERE r.id=?",
                        String.class,
                        refund);
        return directory.client(code);
    }

    public record RefundReceipt(
            UUID reference,
            UUID refundReference,
            UUID paymentReference,
            long amountPaise,
            String currency,
            String state) {}

    public record RemittanceReceipt(
            UUID reference,
            UUID paymentReference,
            long amountPaise,
            String currency,
            String state) {}

    public record PayoutReceipt(
            UUID reference,
            UUID settlementReference,
            UUID merchantReference,
            long amountPaise,
            String currency,
            String state) {}

    public RefundReceipt refund(UUID payment, UUID refund, long amount, String scenario) {
        return paymentClient(payment)
                .post()
                .uri("/provider/v1/transactions/{id}/refunds", payment)
                .body(
                        Map.of(
                                "refundReference",
                                refund,
                                "operationKey",
                                key("refund", refund),
                                "amountPaise",
                                amount,
                                "scenario",
                                scenario))
                .retrieve()
                .body(RefundReceipt.class);
    }

    public RefundReceipt queryRefund(UUID refund) {
        return refundClient(refund)
                .get()
                .uri("/provider/v1/refunds/{id}", refund)
                .retrieve()
                .body(RefundReceipt.class);
    }

    public RemittanceReceipt remit(UUID payment) {
        return paymentClient(payment)
                .post()
                .uri("/provider/v1/transactions/{id}/remittance", payment)
                .body(Map.of("operationKey", key("remittance", payment)))
                .retrieve()
                .body(RemittanceReceipt.class);
    }

    public RemittanceReceipt queryRemittance(UUID payment) {
        return paymentClient(payment)
                .get()
                .uri("/provider/v1/remittances/{id}", payment)
                .retrieve()
                .body(RemittanceReceipt.class);
    }

    public PayoutReceipt payout(UUID settlement, UUID merchant, long amount, String scenario) {
        return directory
                .client("ALPHA")
                .post()
                .uri("/provider/v1/payouts")
                .body(
                        Map.of(
                                "settlementReference",
                                settlement,
                                "operationKey",
                                key("payout", settlement),
                                "merchantReference",
                                merchant,
                                "amountPaise",
                                amount,
                                "scenario",
                                scenario))
                .retrieve()
                .body(PayoutReceipt.class);
    }

    public PayoutReceipt queryPayout(UUID settlement) {
        return directory
                .client("ALPHA")
                .get()
                .uri("/provider/v1/payouts/{id}", settlement)
                .retrieve()
                .body(PayoutReceipt.class);
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> report(Set<String> providers) {
        var rows = new ArrayList<Map<String, Object>>();
        for (String code : providers) {
            var result =
                    directory
                            .client(code)
                            .get()
                            .uri("/provider/v1/reports/settlement")
                            .retrieve()
                            .body(List.class);
            if (result != null) rows.addAll((List<Map<String, Object>>) (List<?>) result);
        }
        return rows;
    }

    private UUID key(String operation, UUID id) {
        return UUID.nameUUIDFromBytes((operation + ":" + id).getBytes(StandardCharsets.UTF_8));
    }
}
