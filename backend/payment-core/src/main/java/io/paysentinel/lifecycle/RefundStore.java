package io.paysentinel.lifecycle;

import io.paysentinel.money.Money;
import io.paysentinel.orders.OrderService;
import io.paysentinel.payments.PaymentStore;
import io.paysentinel.platform.ApiException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class RefundStore {
    private final FinancialSql sql;
    private final JdbcTemplate jdbc;
    private final PaymentStore payments;
    private final long creditLimit;

    public RefundStore(
            FinancialSql sql,
            PaymentStore payments,
            @Value("${app.refunds.credit-limit-paise:0}") long creditLimit) {
        if (creditLimit < 0 || creditLimit > Money.MAX_PAISE)
            throw new IllegalArgumentException("Invalid refund credit limit");
        this.sql = sql;
        this.jdbc = sql.jdbc;
        this.payments = payments;
        this.creditLimit = creditLimit;
    }

    public record Refund(
            UUID id,
            UUID paymentId,
            UUID merchantId,
            long amountPaise,
            String currency,
            String scenario,
            String status,
            String fundingStage,
            long payableConsumedPaise,
            long receivableCreatedPaise,
            UUID providerReference,
            long version,
            OffsetDateTime createdAt,
            UUID reservationJournalId,
            UUID outcomeJournalId) {}

    public record Reservation(Refund refund, boolean dispatch, boolean recovering) {}

    private record Canonical(UUID paymentId, long amountPaise, String scenario) {}

    public Refund find(UUID id, UUID merchant) {
        var rows =
                jdbc.query(
                        """
                        SELECT r.*,reserve.id reservation_journal_id,coalesce(succeed.id,release.id) outcome_journal_id
                        FROM refunds r LEFT JOIN ledger_journals reserve ON reserve.source_type='REFUND_RESERVE' AND reserve.source_id=r.id
                        LEFT JOIN ledger_journals succeed ON succeed.source_type='REFUND_SUCCEED' AND succeed.source_id=r.id
                        LEFT JOIN ledger_journals release ON release.source_type='REFUND_RELEASE' AND release.source_id=r.id
                        WHERE r.id=? AND r.merchant_id=?
                        """,
                        (rs, n) ->
                                new Refund(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("payment_id", UUID.class),
                                        rs.getObject("merchant_id", UUID.class),
                                        rs.getLong("amount_paise"),
                                        rs.getString("currency").strip(),
                                        rs.getString("scenario"),
                                        rs.getString("status"),
                                        rs.getString("funding_stage"),
                                        rs.getLong("payable_consumed_paise"),
                                        rs.getLong("receivable_created_paise"),
                                        rs.getObject("provider_reference", UUID.class),
                                        rs.getLong("version"),
                                        rs.getObject("created_at", OffsetDateTime.class),
                                        rs.getObject("reservation_journal_id", UUID.class),
                                        rs.getObject("outcome_journal_id", UUID.class)),
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }

    public OrderService.Page<Refund> list(UUID merchant, int limit, int offset) {
        OrderService.validatePage(limit, offset);
        var rows =
                jdbc.query(
                        "SELECT id FROM refunds WHERE merchant_id=? ORDER BY created_at DESC,id"
                                + " LIMIT ? OFFSET ?",
                        (rs, n) -> find(rs.getObject(1, UUID.class), merchant),
                        merchant,
                        limit,
                        offset);
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM refunds WHERE merchant_id=?", Long.class, merchant);
        return new OrderService.Page<>(rows, total, limit, offset);
    }

    @Transactional
    public Reservation reserve(
            UUID merchant, UUID paymentId, long amount, String scenario, String key) {
        Money.positive(amount);
        if (!Set.of("success", "decline", "lost_response").contains(scenario))
            throw new IllegalArgumentException("Invalid synthetic refund scenario");
        sql.lockMerchant(merchant);
        var payment = payments.find(paymentId, merchant);
        jdbc.queryForObject("SELECT id FROM payments WHERE id=? FOR UPDATE", UUID.class, paymentId);
        var record =
                sql.key(merchant, "refund.create", key, new Canonical(paymentId, amount, scenario));
        if (record.get("resource_id") != null) {
            if (record.get("status").equals("COMPLETED"))
                return new Reservation(sql.replay(record, Refund.class), false, false);
            var refund = find((UUID) record.get("resource_id"), merchant);
            boolean claim =
                    refund.status().equals("PROCESSING")
                            && jdbc.update(
                                            """
                                            UPDATE refunds SET dispatch_lease_until=now()+interval '30 seconds'
                                            WHERE id=? AND status='PROCESSING' AND dispatch_lease_until<now()
                                            """,
                                            refund.id())
                                    == 1;
            return new Reservation(refund, claim, true);
        }
        if (payment.accountingVersion() != 1 || !payment.state().equals("CAPTURED"))
            throw ApiException.conflict("Only a current-book captured payment can be refunded");
        var remittance =
                jdbc.queryForList("SELECT status FROM remittances WHERE payment_id=?", paymentId);
        if (!remittance.isEmpty() && !remittance.getFirst().get("status").equals("COMPLETED"))
            throw ApiException.conflict("Resolve provider remittance before reserving a refund");
        long outstanding =
                jdbc.queryForObject(
                        """
                        SELECT coalesce(sum(amount_paise),0) FROM refunds WHERE payment_id=?
                        AND status IN ('RESERVED','PROCESSING','UNKNOWN','SUCCEEDED')
                        """,
                        Long.class,
                        paymentId);
        if (amount > payment.amountPaise() - outstanding)
            throw ApiException.conflict("Refunded and reserved amounts exceed captured gross");
        String stage = remittance.isEmpty() ? "PROVIDER" : "CASH";
        BigDecimal available = sql.balance(merchant, "MERCHANT_PAYABLE").max(BigDecimal.ZERO);
        long fromPayable = available.min(BigDecimal.valueOf(amount)).longValueExact();
        long fromReceivable = amount - fromPayable;
        if (fromReceivable > 0) {
            BigDecimal outstandingCredit = sql.balance(merchant, "MERCHANT_RECEIVABLE");
            if (BigDecimal.valueOf(fromReceivable)
                                    .add(outstandingCredit)
                                    .compareTo(BigDecimal.valueOf(creditLimit))
                            > 0
                    || sql.balance(merchant, "PLATFORM_SETTLEMENT_CASH")
                                    .compareTo(BigDecimal.valueOf(fromReceivable))
                            < 0)
                throw ApiException.conflict(
                        "Refund needs merchant payable or explicitly funded credit");
        }
        if (stage.equals("CASH")) {
            if (sql.balance(merchant, "PLATFORM_SETTLEMENT_CASH")
                            .compareTo(BigDecimal.valueOf(amount))
                    < 0) throw ApiException.conflict("Refund requires available remitted cash");
        }
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO refunds(id,merchant_id,payment_id,amount_paise,scenario,status,funding_stage,
                 payable_consumed_paise,receivable_created_paise,dispatch_lease_until)
                VALUES (?,?,?,?,?,'REQUESTED',?,?,?,now()+interval '30 seconds')
                """,
                id,
                merchant,
                paymentId,
                amount,
                scenario,
                stage,
                fromPayable,
                fromReceivable);
        sql.history(merchant, "REFUND", id, null, "REQUESTED", 0, "Refund request received");
        jdbc.update("UPDATE refunds SET status='RESERVED',version=1 WHERE id=?", id);
        sql.history(
                merchant,
                "REFUND",
                id,
                "REQUESTED",
                "RESERVED",
                1,
                "Captured and merchant bounds reserved");
        jdbc.update(
                "INSERT INTO refund_reservations(id,refund_id,merchant_id,amount_paise,status)"
                        + " VALUES (?,?,?,?,'ACTIVE')",
                UUID.randomUUID(),
                id,
                merchant,
                amount);
        if (stage.equals("CASH")) allocateCash(id, merchant, amount);
        sql.post("post_refund_reserve", id);
        jdbc.update(
                "UPDATE refunds SET status='PROCESSING',version=2,updated_at=now() WHERE id=?", id);
        sql.history(
                merchant,
                "REFUND",
                id,
                "RESERVED",
                "PROCESSING",
                2,
                "Provider refund requested with stable operation key");
        sql.event(
                merchant,
                "refund",
                id,
                2,
                "refund.requested",
                Map.of("refundId", id, "paymentId", paymentId, "amountPaise", amount));
        sql.associateKey((UUID) record.get("id"), id);
        return new Reservation(find(id, merchant), true, false);
    }

    private void allocateCash(UUID refund, UUID merchant, long amount) {
        long remaining = amount;
        for (var row : fundingRows(merchant)) {
            long available = ((Number) row.get("available_paise")).longValue();
            long take = Math.min(remaining, Math.max(0, available));
            if (take > 0)
                jdbc.update(
                        "INSERT INTO"
                            + " refund_funding_allocations(refund_id,remittance_id,amount_paise)"
                            + " VALUES (?,?,?)",
                        refund,
                        row.get("id"),
                        take);
            remaining -= take;
            if (remaining == 0) break;
        }
        if (remaining > 0) throw ApiException.conflict("Refund exceeds remitted merchant funding");
    }

    public List<Map<String, Object>> fundingRows(UUID merchant) {
        return jdbc.queryForList(
                """
                SELECT r.id,r.funded_paise
                 -coalesce((SELECT sum(a.amount_paise) FROM refund_funding_allocations a JOIN refunds f ON f.id=a.refund_id
                    WHERE a.remittance_id=r.id AND f.status<>'FAILED'),0)
                 -coalesce((SELECT sum(i.amount_paise) FROM settlement_items i JOIN settlements s ON s.id=i.settlement_id
                    WHERE i.remittance_id=r.id AND s.status<>'FAILED'),0) available_paise
                FROM remittances r WHERE r.merchant_id=? AND r.status='COMPLETED'
                ORDER BY r.created_at,r.id
                """,
                merchant);
    }

    @Transactional
    public Refund confirm(UUID merchant, UUID id, FinancialProvider.RefundReceipt receipt) {
        sql.lockMerchant(merchant);
        var r = find(id, merchant);
        jdbc.queryForObject("SELECT id FROM refunds WHERE id=? FOR UPDATE", UUID.class, id);
        validate(r, receipt);
        if (Set.of("SUCCEEDED", "FAILED").contains(r.status())) return r;
        if (!Set.of("PROCESSING", "UNKNOWN").contains(r.status()))
            throw ApiException.conflict("Refund is not provider-pending");
        String next =
                receipt.state().equals("SUCCEEDED")
                        ? "SUCCEEDED"
                        : receipt.state().equals("DECLINED") ? "FAILED" : null;
        if (next == null) throw new IllegalArgumentException("Nonfinal refund receipt");
        jdbc.update(
                "UPDATE refunds SET"
                    + " status=?,provider_reference=?,version=version+1,dispatch_lease_until=NULL,updated_at=now()"
                    + " WHERE id=?",
                next,
                receipt.reference(),
                id);
        long version = r.version() + 1;
        sql.history(
                merchant,
                "REFUND",
                id,
                r.status(),
                next,
                version,
                "Original provider confirmed " + receipt.state());
        jdbc.update(
                "UPDATE refund_reservations SET status=?,updated_at=now() WHERE refund_id=?",
                next.equals("SUCCEEDED") ? "CONSUMED" : "RELEASED",
                id);
        UUID journal =
                sql.post(
                        next.equals("SUCCEEDED") ? "post_refund_succeed" : "post_refund_release",
                        id);
        sql.event(
                merchant,
                "refund",
                id,
                version,
                next.equals("SUCCEEDED") ? "refund.succeeded" : "refund.failed",
                Map.of(
                        "refundId",
                        id,
                        "paymentId",
                        r.paymentId(),
                        "amountPaise",
                        r.amountPaise(),
                        "journalId",
                        journal,
                        "providerReference",
                        receipt.reference()));
        var result = find(id, merchant);
        sql.completeKeys(merchant, "refund.create", id, result);
        return result;
    }

    private void validate(Refund r, FinancialProvider.RefundReceipt receipt) {
        if (receipt == null
                || receipt.reference() == null
                || !r.id().equals(receipt.refundReference())
                || !r.paymentId().equals(receipt.paymentReference())
                || r.amountPaise() != receipt.amountPaise()
                || !r.currency().equals(receipt.currency())
                || r.providerReference() != null
                        && !r.providerReference().equals(receipt.reference()))
            throw new IllegalArgumentException(
                    "Provider refund receipt does not match reserved operation");
    }

    @Transactional
    public Refund uncertain(UUID merchant, UUID id) {
        sql.lockMerchant(merchant);
        var r = find(id, merchant);
        if (r.status().equals("PROCESSING")) {
            jdbc.update(
                    "UPDATE refunds SET"
                        + " status='UNKNOWN',version=version+1,dispatch_lease_until=NULL,updated_at=now()"
                        + " WHERE id=?",
                    id);
            sql.history(
                    merchant,
                    "REFUND",
                    id,
                    "PROCESSING",
                    "UNKNOWN",
                    r.version() + 1,
                    "Original provider confirmation unavailable");
        }
        return find(id, merchant);
    }
}
