package io.paysentinel.lifecycle;

import io.paysentinel.money.Money;
import io.paysentinel.orders.OrderService;
import io.paysentinel.platform.ApiException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class SettlementStore {
    private final FinancialSql sql;
    private final JdbcTemplate jdbc;
    private final RefundStore refunds;

    public SettlementStore(FinancialSql sql, RefundStore refunds) {
        this.sql = sql;
        this.jdbc = sql.jdbc;
        this.refunds = refunds;
    }

    public record Settlement(
            UUID id,
            UUID merchantId,
            String businessReference,
            long amountPaise,
            String currency,
            String scenario,
            String status,
            UUID providerReference,
            long version,
            OffsetDateTime createdAt,
            UUID reservationJournalId,
            UUID outcomeJournalId) {}

    public record Reservation(Settlement settlement, boolean dispatch, boolean recovering) {}

    public record Item(UUID remittanceId, long amountPaise) {}

    private record Canonical(String businessReference, long amountPaise, String scenario) {}

    public Settlement find(UUID id, UUID merchant) {
        var rows =
                jdbc.query(
                        """
                        SELECT s.*,reserve.id reservation_journal_id,coalesce(done.id,release.id) outcome_journal_id
                        FROM settlements s LEFT JOIN ledger_journals reserve ON reserve.source_type='SETTLEMENT_RESERVE' AND reserve.source_id=s.id
                        LEFT JOIN ledger_journals done ON done.source_type='SETTLEMENT_COMPLETE' AND done.source_id=s.id
                        LEFT JOIN ledger_journals release ON release.source_type='SETTLEMENT_RELEASE' AND release.source_id=s.id
                        WHERE s.id=? AND s.merchant_id=?
                        """,
                        (rs, n) ->
                                new Settlement(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("merchant_id", UUID.class),
                                        rs.getString("business_reference"),
                                        rs.getLong("amount_paise"),
                                        rs.getString("currency").strip(),
                                        rs.getString("scenario"),
                                        rs.getString("status"),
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

    public List<Item> items(UUID merchant, UUID id) {
        find(id, merchant);
        return jdbc.query(
                "SELECT remittance_id,amount_paise FROM settlement_items WHERE settlement_id=?"
                        + " ORDER BY remittance_id",
                (rs, n) -> new Item(rs.getObject(1, UUID.class), rs.getLong(2)),
                id);
    }

    public OrderService.Page<Settlement> list(UUID merchant, int limit, int offset) {
        OrderService.validatePage(limit, offset);
        var rows =
                jdbc.query(
                        "SELECT id FROM settlements WHERE merchant_id=? ORDER BY created_at DESC,id"
                                + " LIMIT ? OFFSET ?",
                        (rs, n) -> find(rs.getObject(1, UUID.class), merchant),
                        merchant,
                        limit,
                        offset);
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM settlements WHERE merchant_id=?",
                        Long.class,
                        merchant);
        return new OrderService.Page<>(rows, total, limit, offset);
    }

    @Transactional
    public Reservation reserve(
            UUID merchant, String reference, long amount, String scenario, String key) {
        Money.positive(amount);
        if (reference == null || !reference.matches("[A-Za-z0-9._-]{4,128}"))
            throw new IllegalArgumentException(
                    "Settlement reference must contain 4-128 safe characters");
        if (!Set.of("success", "decline", "lost_response").contains(scenario))
            throw new IllegalArgumentException("Invalid synthetic payout scenario");
        sql.lockMerchant(merchant);
        var record =
                sql.key(
                        merchant,
                        "settlement.run",
                        key,
                        new Canonical(reference, amount, scenario));
        if (record.get("resource_id") != null) {
            if (record.get("status").equals("COMPLETED"))
                return new Reservation(sql.replay(record, Settlement.class), false, false);
            var previous = find((UUID) record.get("resource_id"), merchant);
            boolean claim =
                    previous.status().equals("PROCESSING")
                            && jdbc.update(
                                            """
                                            UPDATE settlements SET dispatch_lease_until=now()+interval '30 seconds'
                                            WHERE id=? AND status='PROCESSING' AND dispatch_lease_until<now()
                                            """,
                                            previous.id())
                                    == 1;
            return new Reservation(previous, claim, true);
        }
        var previous =
                jdbc.query(
                        "SELECT id FROM settlements WHERE merchant_id=? AND business_reference=?",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        merchant,
                        reference);
        if (!previous.isEmpty()) {
            var existing = find(previous.getFirst(), merchant);
            if (existing.amountPaise() != amount || !existing.scenario().equals(scenario))
                throw ApiException.conflict("Settlement reference content conflict");
            sql.associateKey((UUID) record.get("id"), existing.id());
            if (Set.of("COMPLETED", "FAILED").contains(existing.status()))
                sql.completeKeys(merchant, "settlement.run", existing.id(), existing);
            return new Reservation(existing, false, true);
        }
        if (sql.balance(merchant, "MERCHANT_PAYABLE").compareTo(BigDecimal.valueOf(amount)) < 0)
            throw ApiException.conflict("Settlement exceeds available merchant payable");
        if (sql.balance(merchant, "PLATFORM_SETTLEMENT_CASH").compareTo(BigDecimal.valueOf(amount))
                < 0) throw ApiException.conflict("Settlement is not backed by remitted cash");
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO"
                    + " settlements(id,merchant_id,business_reference,amount_paise,scenario,status,dispatch_lease_until)"
                    + " VALUES (?,?,?,?,?,'CREATED',now()+interval '30 seconds')",
                id,
                merchant,
                reference,
                amount,
                scenario);
        sql.history(merchant, "SETTLEMENT", id, null, "CREATED", 0, "Settlement batch created");
        long remaining = amount;
        for (var row : refunds.fundingRows(merchant)) {
            long available = ((Number) row.get("available_paise")).longValue();
            long take = Math.min(remaining, Math.max(0, available));
            if (take > 0)
                jdbc.update(
                        "INSERT INTO settlement_items(settlement_id,remittance_id,amount_paise)"
                                + " VALUES (?,?,?)",
                        id,
                        row.get("id"),
                        take);
            remaining -= take;
            if (remaining == 0) break;
        }
        if (remaining > 0)
            throw ApiException.conflict("Settlement exceeds unallocated provider funding");
        jdbc.update("UPDATE settlements SET status='RESERVED',version=1 WHERE id=?", id);
        sql.history(
                merchant,
                "SETTLEMENT",
                id,
                "CREATED",
                "RESERVED",
                1,
                "Merchant obligation and provider funding reserved");
        UUID journal = sql.post("post_settlement_reserve", id);
        jdbc.update(
                "UPDATE settlements SET status='PROCESSING',version=2,updated_at=now() WHERE id=?",
                id);
        sql.history(
                merchant,
                "SETTLEMENT",
                id,
                "RESERVED",
                "PROCESSING",
                2,
                "Original payout operation requested");
        sql.event(
                merchant,
                "settlement",
                id,
                2,
                "settlement.created",
                Map.of("settlementId", id, "amountPaise", amount, "reservationJournalId", journal));
        sql.associateKey((UUID) record.get("id"), id);
        return new Reservation(find(id, merchant), true, false);
    }

    @Transactional
    public Settlement confirm(UUID merchant, UUID id, FinancialProvider.PayoutReceipt receipt) {
        sql.lockMerchant(merchant);
        var s = find(id, merchant);
        jdbc.queryForObject("SELECT id FROM settlements WHERE id=? FOR UPDATE", UUID.class, id);
        if (receipt == null
                || receipt.reference() == null
                || !id.equals(receipt.settlementReference())
                || !merchant.equals(receipt.merchantReference())
                || s.amountPaise() != receipt.amountPaise()
                || !s.currency().equals(receipt.currency())
                || s.providerReference() != null
                        && !s.providerReference().equals(receipt.reference()))
            throw new IllegalArgumentException("Payout receipt does not match reserved settlement");
        if (Set.of("COMPLETED", "FAILED").contains(s.status())) return s;
        if (!Set.of("PROCESSING", "UNKNOWN").contains(s.status()))
            throw ApiException.conflict("Settlement is not provider-pending");
        String next =
                receipt.state().equals("COMPLETED")
                        ? "COMPLETED"
                        : receipt.state().equals("DECLINED") ? "FAILED" : null;
        if (next == null) throw new IllegalArgumentException("Nonfinal payout receipt");
        jdbc.update(
                "UPDATE settlements SET"
                    + " status=?,provider_reference=?,version=version+1,dispatch_lease_until=NULL,updated_at=now()"
                    + " WHERE id=?",
                next,
                receipt.reference(),
                id);
        sql.history(
                merchant,
                "SETTLEMENT",
                id,
                s.status(),
                next,
                s.version() + 1,
                "Original provider payout confirmed " + receipt.state());
        UUID journal =
                sql.post(
                        next.equals("COMPLETED")
                                ? "post_settlement_complete"
                                : "post_settlement_release",
                        id);
        sql.event(
                merchant,
                "settlement",
                id,
                s.version() + 1,
                next.equals("COMPLETED") ? "settlement.completed" : "settlement.failed",
                Map.of(
                        "settlementId",
                        id,
                        "amountPaise",
                        s.amountPaise(),
                        "journalId",
                        journal,
                        "providerReference",
                        receipt.reference()));
        var result = find(id, merchant);
        sql.completeKeys(merchant, "settlement.run", id, result);
        return result;
    }

    @Transactional
    public Settlement uncertain(UUID merchant, UUID id) {
        sql.lockMerchant(merchant);
        var s = find(id, merchant);
        if (s.status().equals("PROCESSING")) {
            jdbc.update(
                    "UPDATE settlements SET"
                        + " status='UNKNOWN',version=version+1,dispatch_lease_until=NULL,updated_at=now()"
                        + " WHERE id=?",
                    id);
            sql.history(
                    merchant,
                    "SETTLEMENT",
                    id,
                    "PROCESSING",
                    "UNKNOWN",
                    s.version() + 1,
                    "Payout confirmation unavailable");
        }
        return find(id, merchant);
    }
}
