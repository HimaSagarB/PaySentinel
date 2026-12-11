package io.paysentinel.lifecycle;

import io.paysentinel.orders.OrderService;
import io.paysentinel.payments.PaymentStore;
import io.paysentinel.platform.ApiException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class RemittanceStore {
    private final FinancialSql sql;
    private final JdbcTemplate jdbc;
    private final PaymentStore payments;

    public RemittanceStore(FinancialSql sql, PaymentStore payments) {
        this.sql = sql;
        this.jdbc = sql.jdbc;
        this.payments = payments;
    }

    public record Remittance(
            UUID id,
            UUID merchantId,
            UUID paymentId,
            long amountPaise,
            long fundedPaise,
            String currency,
            String status,
            UUID providerReference,
            long version,
            OffsetDateTime createdAt,
            UUID journalId) {}

    public record Reservation(Remittance remittance, boolean dispatch, boolean recovering) {}

    public Remittance find(UUID id, UUID merchant) {
        var rows =
                jdbc.query(
                        """
                        SELECT r.*,j.id journal_id FROM remittances r LEFT JOIN ledger_journals j
                         ON j.source_type='PROVIDER_REMITTANCE' AND j.source_id=r.id
                        WHERE r.id=? AND r.merchant_id=?
                        """,
                        (rs, n) ->
                                new Remittance(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("merchant_id", UUID.class),
                                        rs.getObject("payment_id", UUID.class),
                                        rs.getLong("amount_paise"),
                                        rs.getLong("funded_paise"),
                                        rs.getString("currency").strip(),
                                        rs.getString("status"),
                                        rs.getObject("provider_reference", UUID.class),
                                        rs.getLong("version"),
                                        rs.getObject("created_at", OffsetDateTime.class),
                                        rs.getObject("journal_id", UUID.class)),
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }

    public OrderService.Page<Remittance> list(UUID merchant, int limit, int offset) {
        OrderService.validatePage(limit, offset);
        var rows =
                jdbc.query(
                        "SELECT id FROM remittances WHERE merchant_id=? ORDER BY created_at DESC,id"
                                + " LIMIT ? OFFSET ?",
                        (rs, n) -> find(rs.getObject(1, UUID.class), merchant),
                        merchant,
                        limit,
                        offset);
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM remittances WHERE merchant_id=?",
                        Long.class,
                        merchant);
        return new OrderService.Page<>(rows, total, limit, offset);
    }

    @Transactional
    public Reservation reserve(UUID merchant, UUID paymentId) {
        sql.lockMerchant(merchant);
        var payment = payments.find(paymentId, merchant);
        jdbc.queryForObject("SELECT id FROM payments WHERE id=? FOR UPDATE", UUID.class, paymentId);
        if (payment.accountingVersion() != 1 || !payment.state().equals("CAPTURED"))
            throw ApiException.conflict("Only a current-book capture can be remitted");
        var previous =
                jdbc.query(
                        "SELECT id FROM remittances WHERE payment_id=?",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        paymentId);
        if (!previous.isEmpty()) {
            var r = find(previous.getFirst(), merchant);
            return new Reservation(r, !r.status().equals("COMPLETED"), true);
        }
        long pending =
                jdbc.queryForObject(
                        "SELECT count(*) FROM refunds WHERE payment_id=? AND status IN"
                                + " ('REQUESTED','RESERVED','PROCESSING','UNKNOWN')",
                        Long.class,
                        paymentId);
        if (pending > 0)
            throw ApiException.conflict("Resolve pending refunds before provider remittance");
        long refunded =
                jdbc.queryForObject(
                        "SELECT coalesce(sum(amount_paise),0) FROM refunds WHERE payment_id=? AND"
                                + " status='SUCCEEDED'",
                        Long.class,
                        paymentId);
        long amount = payment.amountPaise() - refunded;
        long funded = Math.max(0, amount - payment.feePaise());
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO"
                        + " remittances(id,merchant_id,payment_id,amount_paise,funded_paise,status)"
                        + " VALUES (?,?,?,?,?,'PENDING')",
                id,
                merchant,
                paymentId,
                amount,
                funded);
        sql.history(
                merchant,
                "REMITTANCE",
                id,
                null,
                "PENDING",
                0,
                "Original provider remittance requested");
        return new Reservation(find(id, merchant), true, false);
    }

    @Transactional
    public Remittance confirm(UUID merchant, UUID id, FinancialProvider.RemittanceReceipt receipt) {
        sql.lockMerchant(merchant);
        var r = find(id, merchant);
        jdbc.queryForObject("SELECT id FROM remittances WHERE id=? FOR UPDATE", UUID.class, id);
        if (receipt == null
                || receipt.reference() == null
                || !r.paymentId().equals(receipt.paymentReference())
                || r.amountPaise() != receipt.amountPaise()
                || !r.currency().equals(receipt.currency())
                || !receipt.state().equals("COMPLETED")
                || r.providerReference() != null
                        && !r.providerReference().equals(receipt.reference()))
            throw new IllegalArgumentException("Provider remittance receipt mismatch");
        if (r.status().equals("COMPLETED")) return r;
        jdbc.update(
                "UPDATE remittances SET"
                    + " status='COMPLETED',provider_reference=?,version=version+1,updated_at=now()"
                    + " WHERE id=?",
                receipt.reference(),
                id);
        sql.history(
                merchant,
                "REMITTANCE",
                id,
                r.status(),
                "COMPLETED",
                r.version() + 1,
                "Provider remittance confirmed");
        UUID journal = r.amountPaise() > 0 ? sql.post("post_provider_remittance", id) : null;
        var payload = new LinkedHashMap<String, Object>();
        payload.put("remittanceId", id);
        payload.put("paymentId", r.paymentId());
        payload.put("amountPaise", r.amountPaise());
        payload.put("journalId", journal);
        payload.put("providerReference", receipt.reference());
        sql.event(merchant, "remittance", id, r.version() + 1, "remittance.completed", payload);
        return find(id, merchant);
    }

    @Transactional
    public Remittance uncertain(UUID merchant, UUID id) {
        sql.lockMerchant(merchant);
        var r = find(id, merchant);
        if (r.status().equals("PENDING")) {
            jdbc.update(
                    "UPDATE remittances SET status='UNKNOWN',version=version+1,updated_at=now()"
                            + " WHERE id=?",
                    id);
            sql.history(
                    merchant,
                    "REMITTANCE",
                    id,
                    "PENDING",
                    "UNKNOWN",
                    r.version() + 1,
                    "Provider remittance confirmation unavailable");
        }
        return find(id, merchant);
    }
}
