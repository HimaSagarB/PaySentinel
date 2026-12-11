package io.paysentinel.ledger;

import io.paysentinel.identity.MerchantPrincipal;
import io.paysentinel.orders.OrderService;
import io.paysentinel.platform.ApiException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/ledger")
public class LedgerController {
    private final JdbcTemplate jdbc;

    public LedgerController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Account(
            UUID id, String code, String category, String normalDirection, String currency) {}

    public record Balance(
            UUID accountId,
            String code,
            String currency,
            String debitPaise,
            String creditPaise,
            String balancePaise,
            long version) {}

    public record Journal(
            UUID id,
            String sourceType,
            UUID sourceId,
            String currency,
            String status,
            String debitPaise,
            String creditPaise,
            int entryCount,
            String postedAt) {}

    public record Entry(
            UUID id, UUID accountId, String accountCode, String direction, String amountPaise) {}

    public record JournalDetail(Journal journal, List<Entry> entries) {}

    public record Check(String status, long checked, List<String> failures, String detail) {}

    public record Invariants(Map<String, Check> checks, long legacyCapturedExcluded) {}

    @GetMapping("/accounts")
    public List<Account> accounts(@AuthenticationPrincipal MerchantPrincipal principal) {
        return jdbc.query(
                "SELECT id,code,category,normal_direction,currency FROM ledger_accounts WHERE"
                        + " merchant_id=? ORDER BY code",
                (rs, n) ->
                        new Account(
                                rs.getObject(1, UUID.class),
                                rs.getString(2),
                                rs.getString(3),
                                rs.getString(4),
                                rs.getString(5).strip()),
                principal.merchantId());
    }

    @GetMapping("/balances")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Balance> balances(@AuthenticationPrincipal MerchantPrincipal principal) {
        return jdbc.query(
                """
                SELECT a.id,a.code,a.currency,coalesce(b.debit_paise,0),coalesce(b.credit_paise,0),
                 CASE WHEN a.normal_direction='DEBIT' THEN coalesce(b.debit_paise,0)-coalesce(b.credit_paise,0)
                 ELSE coalesce(b.credit_paise,0)-coalesce(b.debit_paise,0) END,coalesce(b.version,0)
                FROM ledger_accounts a LEFT JOIN balance_projections b ON b.account_id=a.id
                WHERE a.merchant_id=? ORDER BY a.code
                """,
                (rs, n) ->
                        new Balance(
                                rs.getObject(1, UUID.class),
                                rs.getString(2),
                                rs.getString(3).strip(),
                                rs.getString(4),
                                rs.getString(5),
                                rs.getString(6),
                                rs.getLong(7)),
                principal.merchantId());
    }

    @GetMapping("/journals")
    public OrderService.Page<Journal> journals(
            @AuthenticationPrincipal MerchantPrincipal principal,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        OrderService.validatePage(limit, offset);
        var items =
                jdbc.query(
                        """
                        SELECT j.id,j.source_type,j.source_id,j.currency,j.status,
                         coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='DEBIT'),0),
                         coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='CREDIT'),0),count(e.id),j.posted_at
                        FROM ledger_journals j LEFT JOIN ledger_entries e ON e.journal_id=j.id
                        WHERE j.merchant_id=? GROUP BY j.id ORDER BY j.created_at DESC,j.id LIMIT ? OFFSET ?
                        """,
                        (rs, n) -> journal(rs),
                        principal.merchantId(),
                        limit,
                        offset);
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM ledger_journals WHERE merchant_id=?",
                        Long.class,
                        principal.merchantId());
        return new OrderService.Page<>(items, total, limit, offset);
    }

    @GetMapping("/journals/{id}")
    public JournalDetail detail(
            @AuthenticationPrincipal MerchantPrincipal principal, @PathVariable UUID id) {
        var rows =
                jdbc.query(
                        """
                        SELECT j.id,j.source_type,j.source_id,j.currency,j.status,
                         coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='DEBIT'),0),
                         coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='CREDIT'),0),count(e.id),j.posted_at
                        FROM ledger_journals j LEFT JOIN ledger_entries e ON e.journal_id=j.id
                        WHERE j.id=? AND j.merchant_id=? GROUP BY j.id
                        """,
                        (rs, n) -> journal(rs),
                        id,
                        principal.merchantId());
        if (rows.isEmpty()) throw ApiException.missing();
        var entries =
                jdbc.query(
                        """
                        SELECT e.id,e.account_id,a.code,e.direction,e.amount_paise
                        FROM ledger_entries e JOIN ledger_accounts a ON a.id=e.account_id
                        WHERE e.journal_id=? AND e.merchant_id=? ORDER BY a.code
                        """,
                        (rs, n) ->
                                new Entry(
                                        rs.getObject(1, UUID.class),
                                        rs.getObject(2, UUID.class),
                                        rs.getString(3),
                                        rs.getString(4),
                                        rs.getString(5)),
                        id,
                        principal.merchantId());
        return new JournalDetail(rows.getFirst(), entries);
    }

    private Journal journal(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Journal(
                rs.getObject(1, UUID.class),
                rs.getString(2),
                rs.getObject(3, UUID.class),
                rs.getString(4).strip(),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getInt(8),
                rs.getObject(9) == null ? null : rs.getObject(9).toString());
    }

    @GetMapping("/invariants")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Invariants invariants(@AuthenticationPrincipal MerchantPrincipal principal) {
        UUID merchant = principal.merchantId();
        long legacy =
                jdbc.queryForObject(
                        "SELECT count(*) FROM payments WHERE merchant_id=? AND accounting_version=0"
                                + " AND state='CAPTURED'",
                        Long.class,
                        merchant);
        Map<String, Check> checks = new LinkedHashMap<>();
        checks.put(
                "journalBalance",
                check(
                        """
                        SELECT j.id::text FROM ledger_journals j LEFT JOIN ledger_entries e ON e.journal_id=j.id
                        WHERE j.merchant_id=? GROUP BY j.id HAVING j.status<>'POSTED' OR count(e.id)<2
                         OR coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='DEBIT'),0)
                            <>coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='CREDIT'),0)
                        """,
                        "SELECT count(*) FROM ledger_journals WHERE merchant_id=?",
                        merchant));
        checks.put(
                "captureBundle",
                check(
                        """
                        SELECT p.id::text FROM payments p LEFT JOIN ledger_journals j
                         ON j.source_type='PAYMENT_CAPTURE' AND j.source_id=p.id
                        LEFT JOIN outbox_events o ON o.aggregate_type='payment' AND o.aggregate_id=p.id
                         AND o.event_type='payment.captured' AND o.aggregate_version=p.version
                         AND o.merchant_id=p.merchant_id AND o.payload->>'journalId'=j.id::text
                         AND o.payload->>'amountPaise'=p.amount_paise::text AND o.payload->>'feePaise'=p.fee_paise::text
                        WHERE p.merchant_id=? AND p.accounting_version=1 GROUP BY p.id,j.id,j.status
                        HAVING (p.state='CAPTURED' AND (j.id IS NULL OR j.status<>'POSTED' OR count(o.id)<>1))
                         OR (p.state<>'CAPTURED' AND j.id IS NOT NULL)
                        """,
                        "SELECT count(*) FROM payments WHERE merchant_id=? AND"
                                + " accounting_version=1",
                        merchant));
        checks.put(
                "projections",
                check(
                        """
                        SELECT a.id::text FROM ledger_accounts a LEFT JOIN balance_projections b ON b.account_id=a.id
                        LEFT JOIN ledger_entries e ON e.account_id=a.id
                        LEFT JOIN ledger_journals j ON j.id=e.journal_id AND j.status='POSTED'
                        WHERE a.merchant_id=? GROUP BY a.id,b.debit_paise,b.credit_paise
                        HAVING coalesce(b.debit_paise,0)<>coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='DEBIT' AND j.id IS NOT NULL),0)
                         OR coalesce(b.credit_paise,0)<>coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='CREDIT' AND j.id IS NOT NULL),0)
                        """,
                        "SELECT count(*) FROM ledger_accounts WHERE merchant_id=?",
                        merchant));
        checks.put(
                "captureAllocation",
                check(
                        """
                        SELECT p.id::text FROM payments p JOIN ledger_journals j
                         ON j.source_type='PAYMENT_CAPTURE' AND j.source_id=p.id
                        LEFT JOIN ledger_entries e ON e.journal_id=j.id
                        LEFT JOIN ledger_accounts a ON a.id=e.account_id
                        WHERE p.merchant_id=? AND p.accounting_version=1 AND p.state='CAPTURED'
                        GROUP BY p.id
                        HAVING coalesce(sum(e.amount_paise) FILTER(WHERE a.code='PROVIDER_RECEIVABLE' AND e.direction='DEBIT'),0)<>p.amount_paise
                         OR coalesce(sum(e.amount_paise) FILTER(WHERE a.code='MERCHANT_PAYABLE' AND e.direction='CREDIT'),0)<>p.amount_paise-p.fee_paise
                         OR coalesce(sum(e.amount_paise) FILTER(WHERE a.code='PLATFORM_FEE_REVENUE' AND e.direction='CREDIT'),0)<>p.fee_paise
                         OR count(e.id)<>(1+CASE WHEN p.amount_paise>p.fee_paise THEN 1 ELSE 0 END+CASE WHEN p.fee_paise>0 THEN 1 ELSE 0 END)
                        """,
                        "SELECT count(*) FROM payments WHERE merchant_id=? AND accounting_version=1"
                                + " AND state='CAPTURED'",
                        merchant));
        checks.put(
                "providerDebit",
                new Check(
                        "INCONCLUSIVE",
                        0,
                        List.of(),
                        "Separate provider database requires the independent checker."));
        checks.put(
                "refundBounds",
                check(
                        """
                        SELECT p.id::text FROM payments p LEFT JOIN refunds r ON r.payment_id=p.id
                        WHERE p.merchant_id=? AND p.accounting_version=1 AND p.state='CAPTURED' GROUP BY p.id
                        HAVING coalesce(sum(r.amount_paise) FILTER(WHERE r.status IN ('RESERVED','PROCESSING','UNKNOWN','SUCCEEDED')),0)>p.amount_paise
                        """,
                        "SELECT count(*) FROM payments WHERE merchant_id=? AND accounting_version=1"
                                + " AND state='CAPTURED'",
                        merchant));
        checks.put(
                "refundJournals",
                check(
                        """
                        SELECT r.id::text FROM refunds r LEFT JOIN ledger_journals reserve ON reserve.source_type='REFUND_RESERVE' AND reserve.source_id=r.id
                        LEFT JOIN ledger_journals succeed ON succeed.source_type='REFUND_SUCCEED' AND succeed.source_id=r.id
                        LEFT JOIN ledger_journals release ON release.source_type='REFUND_RELEASE' AND release.source_id=r.id
                        WHERE r.merchant_id=? AND (reserve.id IS NULL
                         OR (r.status='SUCCEEDED' AND succeed.id IS NULL)
                         OR (r.status='FAILED' AND release.id IS NULL)
                         OR (r.status NOT IN ('SUCCEEDED','FAILED') AND (succeed.id IS NOT NULL OR release.id IS NOT NULL)))
                        """,
                        "SELECT count(*) FROM refunds WHERE merchant_id=?",
                        merchant));
        checks.put(
                "settlementFunding",
                check(
                        """
                        SELECT r.id::text FROM remittances r
                        WHERE r.merchant_id=? AND r.status='COMPLETED' AND r.funded_paise <
                         coalesce((SELECT sum(a.amount_paise) FROM refund_funding_allocations a JOIN refunds f ON f.id=a.refund_id
                           WHERE a.remittance_id=r.id AND f.status<>'FAILED'),0)
                         +coalesce((SELECT sum(i.amount_paise) FROM settlement_items i JOIN settlements s ON s.id=i.settlement_id
                           WHERE i.remittance_id=r.id AND s.status<>'FAILED'),0)
                        """,
                        "SELECT count(*) FROM remittances WHERE merchant_id=? AND"
                                + " status='COMPLETED'",
                        merchant));
        checks.put(
                "settlementJournals",
                check(
                        """
                        SELECT s.id::text FROM settlements s
                        LEFT JOIN ledger_journals reserve ON reserve.source_type='SETTLEMENT_RESERVE' AND reserve.source_id=s.id
                        LEFT JOIN ledger_journals done ON done.source_type='SETTLEMENT_COMPLETE' AND done.source_id=s.id
                        LEFT JOIN ledger_journals release ON release.source_type='SETTLEMENT_RELEASE' AND release.source_id=s.id
                        WHERE s.merchant_id=? AND (reserve.id IS NULL
                         OR (s.status='COMPLETED' AND done.id IS NULL)
                         OR (s.status='FAILED' AND release.id IS NULL)
                         OR (s.status NOT IN ('COMPLETED','FAILED') AND (done.id IS NOT NULL OR release.id IS NOT NULL)))
                        """,
                        "SELECT count(*) FROM settlements WHERE merchant_id=?",
                        merchant));
        return new Invariants(checks, legacy);
    }

    private Check check(String failuresSql, String countSql, UUID merchant) {
        var failures = jdbc.query(failuresSql, (rs, n) -> rs.getString(1), merchant);
        long count = jdbc.queryForObject(countSql, Long.class, merchant);
        return new Check(
                !failures.isEmpty() ? "FAIL" : count == 0 ? "NOT_APPLICABLE" : "PASS",
                count,
                failures.stream().limit(20).toList(),
                failures.size() > 20 ? failures.size() + " total failures; first 20 shown" : null);
    }
}
