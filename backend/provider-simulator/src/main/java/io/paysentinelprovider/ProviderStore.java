package io.paysentinelprovider;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
class ProviderStore {
    private final JdbcTemplate jdbc;

    ProviderStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record Transaction(
            UUID reference,
            UUID paymentReference,
            long amountPaise,
            String currency,
            String method,
            String state) {}

    record CaptureResult(Transaction transaction, boolean loseResponse) {}

    record RefundReceipt(
            UUID reference,
            UUID refundReference,
            UUID paymentReference,
            long amountPaise,
            String currency,
            String state) {}

    record RefundResult(RefundReceipt receipt, boolean loseResponse) {}

    record RemittanceReceipt(
            UUID reference,
            UUID paymentReference,
            long amountPaise,
            String currency,
            String state) {}

    record PayoutReceipt(
            UUID reference,
            UUID settlementReference,
            UUID merchantReference,
            long amountPaise,
            String currency,
            String state) {}

    record PayoutResult(PayoutReceipt receipt, boolean loseResponse) {}

    @Transactional
    Transaction authorize(ProviderController.Authorization req, boolean forcedDecline) {
        String expected = req.method().equals("UPI") ? "upi_" : "card_";
        if (!Set.of(expected + "success", expected + "decline", expected + "lost_response")
                .contains(req.instrument()))
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Only predefined synthetic instruments are accepted");
        jdbc.update(
                "INSERT INTO"
                    + " provider_transactions(id,payment_reference,authorization_key,amount_paise,currency,method,instrument,state)"
                    + " VALUES (?,?,?,?,'INR',?,?,?) ON CONFLICT(payment_reference) DO NOTHING",
                UUID.randomUUID(),
                req.paymentReference(),
                req.operationKey(),
                req.amountPaise(),
                req.method(),
                req.instrument(),
                req.instrument().endsWith("decline") || forcedDecline ? "DECLINED" : "AUTHORIZED");
        var stored =
                jdbc.queryForMap(
                        "SELECT * FROM provider_transactions WHERE payment_reference=? FOR UPDATE",
                        req.paymentReference());
        if (!stored.get("authorization_key").equals(req.operationKey())
                || ((Number) stored.get("amount_paise")).longValue() != req.amountPaise()
                || !stored.get("method").equals(req.method())
                || !stored.get("instrument").equals(req.instrument()))
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Provider idempotency content conflict");
        return view(stored);
    }

    @Transactional
    CaptureResult capture(UUID paymentReference, UUID captureKey) {
        var rows =
                jdbc.queryForList(
                        "SELECT * FROM provider_transactions WHERE payment_reference=? FOR UPDATE",
                        paymentReference);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var stored = rows.getFirst();
        String state = (String) stored.get("state");
        if (state.equals("DECLINED")) return new CaptureResult(view(stored), false);
        if (state.equals("CAPTURED")) {
            if (!captureKey.equals(stored.get("capture_key")))
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            return new CaptureResult(view(stored), false);
        }
        jdbc.update(
                "INSERT INTO"
                    + " customer_debits(id,transaction_id,payment_reference,amount_paise,currency)"
                    + " VALUES (?,?,?,?,'INR')",
                UUID.randomUUID(),
                stored.get("id"),
                paymentReference,
                stored.get("amount_paise"));
        jdbc.update(
                "UPDATE provider_transactions SET state='CAPTURED',capture_key=?,captured_at=now()"
                        + " WHERE id=?",
                captureKey,
                stored.get("id"));
        return new CaptureResult(
                query(paymentReference),
                ((String) stored.get("instrument")).endsWith("lost_response"));
    }

    Transaction query(UUID paymentReference) {
        var rows =
                jdbc.queryForList(
                        "SELECT * FROM provider_transactions WHERE payment_reference=?",
                        paymentReference);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return view(rows.getFirst());
    }

    @Transactional
    RefundResult refund(UUID paymentReference, ProviderController.Refund req) {
        var transactions =
                jdbc.queryForList(
                        "SELECT * FROM provider_transactions WHERE payment_reference=? FOR UPDATE",
                        paymentReference);
        if (transactions.isEmpty() || !transactions.getFirst().get("state").equals("CAPTURED"))
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Only captured payments can be refunded");
        var previous =
                jdbc.queryForList(
                        "SELECT * FROM provider_refunds WHERE refund_reference=?",
                        req.refundReference());
        if (!previous.isEmpty()) {
            var r = previous.getFirst();
            if (!r.get("payment_reference").equals(paymentReference)
                    || !r.get("operation_key").equals(req.operationKey())
                    || ((Number) r.get("amount_paise")).longValue() != req.amountPaise()
                    || !r.get("scenario").equals(req.scenario()))
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Refund operation content conflict");
            return new RefundResult(refundView(r), false);
        }
        long completed =
                jdbc.queryForObject(
                        "SELECT coalesce(sum(amount_paise),0) FROM provider_refunds WHERE"
                                + " payment_reference=? AND state='SUCCEEDED'",
                        Long.class,
                        paymentReference);
        long gross = ((Number) transactions.getFirst().get("amount_paise")).longValue();
        if (req.amountPaise() > gross - completed)
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Provider refund exceeds captured amount");
        UUID id = UUID.randomUUID();
        boolean successful = !req.scenario().equals("decline");
        jdbc.update(
                "INSERT INTO"
                    + " provider_refunds(id,refund_reference,payment_reference,operation_key,amount_paise,scenario,state)"
                    + " VALUES (?,?,?,?,?,?,?)",
                id,
                req.refundReference(),
                paymentReference,
                req.operationKey(),
                req.amountPaise(),
                req.scenario(),
                successful ? "SUCCEEDED" : "DECLINED");
        if (successful)
            jdbc.update(
                    "INSERT INTO"
                        + " customer_credits(id,refund_id,refund_reference,payment_reference,amount_paise)"
                        + " VALUES (?,?,?,?,?)",
                    UUID.randomUUID(),
                    id,
                    req.refundReference(),
                    paymentReference,
                    req.amountPaise());
        return new RefundResult(
                queryRefund(req.refundReference()), req.scenario().equals("lost_response"));
    }

    RefundReceipt queryRefund(UUID refundReference) {
        var rows =
                jdbc.queryForList(
                        "SELECT * FROM provider_refunds WHERE refund_reference=?", refundReference);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return refundView(rows.getFirst());
    }

    private RefundReceipt refundView(Map<String, Object> r) {
        return new RefundReceipt(
                (UUID) r.get("id"),
                (UUID) r.get("refund_reference"),
                (UUID) r.get("payment_reference"),
                ((Number) r.get("amount_paise")).longValue(),
                ((String) r.get("currency")).strip(),
                (String) r.get("state"));
    }

    @Transactional
    RemittanceReceipt remit(UUID paymentReference, UUID operationKey) {
        var transactions =
                jdbc.queryForList(
                        "SELECT * FROM provider_transactions WHERE payment_reference=? FOR UPDATE",
                        paymentReference);
        if (transactions.isEmpty() || !transactions.getFirst().get("state").equals("CAPTURED"))
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Capture required for remittance");
        var existing =
                jdbc.queryForList(
                        "SELECT * FROM provider_remittances WHERE payment_reference=?",
                        paymentReference);
        if (!existing.isEmpty()) {
            if (!operationKey.equals(existing.getFirst().get("operation_key")))
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            return remittanceView(existing.getFirst());
        }
        long refunded =
                jdbc.queryForObject(
                        "SELECT coalesce(sum(amount_paise),0) FROM provider_refunds WHERE"
                                + " payment_reference=? AND state='SUCCEEDED'",
                        Long.class,
                        paymentReference);
        long gross = ((Number) transactions.getFirst().get("amount_paise")).longValue();
        long amount = gross - refunded;
        jdbc.update(
                "INSERT INTO provider_remittances(id,payment_reference,operation_key,amount_paise)"
                        + " VALUES (?,?,?,?)",
                UUID.randomUUID(),
                paymentReference,
                operationKey,
                amount);
        return queryRemittance(paymentReference);
    }

    RemittanceReceipt queryRemittance(UUID paymentReference) {
        var rows =
                jdbc.queryForList(
                        "SELECT * FROM provider_remittances WHERE payment_reference=?",
                        paymentReference);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return remittanceView(rows.getFirst());
    }

    private RemittanceReceipt remittanceView(Map<String, Object> r) {
        return new RemittanceReceipt(
                (UUID) r.get("id"),
                (UUID) r.get("payment_reference"),
                ((Number) r.get("amount_paise")).longValue(),
                ((String) r.get("currency")).strip(),
                (String) r.get("state"));
    }

    @Transactional
    PayoutResult payout(ProviderController.Payout req) {
        var existing =
                jdbc.queryForList(
                        "SELECT * FROM provider_payouts WHERE settlement_reference=? FOR UPDATE",
                        req.settlementReference());
        if (!existing.isEmpty()) {
            var r = existing.getFirst();
            if (!r.get("operation_key").equals(req.operationKey())
                    || !r.get("merchant_reference").equals(req.merchantReference())
                    || ((Number) r.get("amount_paise")).longValue() != req.amountPaise()
                    || !r.get("scenario").equals(req.scenario()))
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Payout operation content conflict");
            return new PayoutResult(payoutView(r), false);
        }
        UUID id = UUID.randomUUID();
        boolean success = !req.scenario().equals("decline");
        jdbc.update(
                "INSERT INTO"
                    + " provider_payouts(id,settlement_reference,operation_key,merchant_reference,amount_paise,scenario,state)"
                    + " VALUES (?,?,?,?,?,?,?)",
                id,
                req.settlementReference(),
                req.operationKey(),
                req.merchantReference(),
                req.amountPaise(),
                req.scenario(),
                success ? "COMPLETED" : "DECLINED");
        if (success)
            jdbc.update(
                    "INSERT INTO"
                        + " merchant_credits(id,payout_id,settlement_reference,merchant_reference,amount_paise)"
                        + " VALUES (?,?,?,?,?)",
                    UUID.randomUUID(),
                    id,
                    req.settlementReference(),
                    req.merchantReference(),
                    req.amountPaise());
        return new PayoutResult(
                queryPayout(req.settlementReference()), req.scenario().equals("lost_response"));
    }

    PayoutReceipt queryPayout(UUID settlementReference) {
        var rows =
                jdbc.queryForList(
                        "SELECT * FROM provider_payouts WHERE settlement_reference=?",
                        settlementReference);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return payoutView(rows.getFirst());
    }

    private PayoutReceipt payoutView(Map<String, Object> r) {
        return new PayoutReceipt(
                (UUID) r.get("id"),
                (UUID) r.get("settlement_reference"),
                (UUID) r.get("merchant_reference"),
                ((Number) r.get("amount_paise")).longValue(),
                ((String) r.get("currency")).strip(),
                (String) r.get("state"));
    }

    List<Map<String, Object>> report() {
        return jdbc.queryForList(
                """
                SELECT id::text provider_transaction_id,payment_reference::text payment_reference,
                 'PAYMENT' transaction_type,amount_paise,currency,state transaction_status,
                 NULL::text settlement_reference,created_at occurred_at FROM provider_transactions
                UNION ALL SELECT id::text,payment_reference::text,'REFUND',amount_paise,currency,state,
                 refund_reference::text,created_at FROM provider_refunds
                UNION ALL SELECT id::text,payment_reference::text,'REMITTANCE',amount_paise,currency,state,
                 id::text,created_at FROM provider_remittances
                UNION ALL SELECT id::text,NULL::text,'PAYOUT',amount_paise,currency,state,
                 settlement_reference::text,created_at FROM provider_payouts
                ORDER BY occurred_at,provider_transaction_id
                """);
    }

    private Transaction view(Map<String, Object> row) {
        return new Transaction(
                (UUID) row.get("id"),
                (UUID) row.get("payment_reference"),
                ((Number) row.get("amount_paise")).longValue(),
                ((String) row.get("currency")).strip(),
                (String) row.get("method"),
                (String) row.get("state"));
    }
}
