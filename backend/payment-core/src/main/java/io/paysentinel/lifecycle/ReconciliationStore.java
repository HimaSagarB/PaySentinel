package io.paysentinel.lifecycle;

import io.paysentinel.identity.Secrets;
import io.paysentinel.orders.OrderService;
import io.paysentinel.platform.ApiException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ReconciliationStore {
    private final FinancialSql sql;
    private final JdbcTemplate jdbc;

    public ReconciliationStore(FinancialSql sql) {
        this.sql = sql;
        this.jdbc = sql.jdbc;
    }

    public record ReportRow(
            String providerTransactionId,
            String merchantReference,
            UUID paymentReference,
            String transactionType,
            long amountPaise,
            String currency,
            String transactionStatus,
            UUID settlementReference,
            OffsetDateTime occurredAt) {}

    public record Report(
            UUID id,
            UUID merchantId,
            String source,
            String reportName,
            String sha256,
            OffsetDateTime createdAt,
            long rowCount) {}

    public record Run(
            UUID id,
            UUID merchantId,
            UUID reportId,
            int rowCount,
            int discrepancyCount,
            OffsetDateTime createdAt) {}

    private record Difference(String classification, String detail, String severity) {}

    @Transactional
    public Report importRows(
            UUID merchant,
            UUID actor,
            String source,
            String name,
            String raw,
            List<ReportRow> rows) {
        if (raw.length() > 1_000_000 || rows.size() > 10_000 || name.length() > 200)
            throw new IllegalArgumentException("Reconciliation report exceeds import bounds");
        String checksum = Secrets.hash(raw);
        var previous =
                jdbc.query(
                        "SELECT id FROM reconciliation_reports WHERE merchant_id=? AND sha256=?",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        merchant,
                        checksum);
        if (!previous.isEmpty()) return report(previous.getFirst(), merchant);
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO"
                    + " reconciliation_reports(id,merchant_id,source,report_name,sha256,raw_evidence,imported_by)"
                    + " VALUES (?,?,?,?,?,?,?)",
                id,
                merchant,
                source,
                name,
                checksum,
                raw,
                actor);
        int index = 0;
        for (var r : rows) {
            index++;
            jdbc.update(
                    """
                    INSERT INTO reconciliation_report_rows(id,report_id,row_number,provider_transaction_id,merchant_reference,
                      payment_reference,transaction_type,amount_paise,currency,transaction_status,settlement_reference,occurred_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                    """,
                    UUID.randomUUID(),
                    id,
                    index,
                    r.providerTransactionId(),
                    r.merchantReference(),
                    r.paymentReference(),
                    r.transactionType(),
                    r.amountPaise(),
                    r.currency(),
                    r.transactionStatus(),
                    r.settlementReference(),
                    r.occurredAt());
        }
        sql.audit.record(merchant, actor, "reconciliation.imported", id);
        return report(id, merchant);
    }

    public Report report(UUID id, UUID merchant) {
        var rows =
                jdbc.query(
                        """
                        SELECT r.id,r.merchant_id,r.source,r.report_name,r.sha256,r.created_at,count(x.id)
                        FROM reconciliation_reports r LEFT JOIN reconciliation_report_rows x ON x.report_id=r.id
                        WHERE r.id=? AND r.merchant_id=? GROUP BY r.id
                        """,
                        (rs, n) ->
                                new Report(
                                        rs.getObject(1, UUID.class),
                                        rs.getObject(2, UUID.class),
                                        rs.getString(3),
                                        rs.getString(4),
                                        rs.getString(5),
                                        rs.getObject(6, OffsetDateTime.class),
                                        rs.getLong(7)),
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }

    public OrderService.Page<Report> reports(UUID merchant, int limit, int offset) {
        OrderService.validatePage(limit, offset);
        var items =
                jdbc.query(
                        "SELECT id FROM reconciliation_reports WHERE merchant_id=? ORDER BY"
                                + " created_at DESC,id LIMIT ? OFFSET ?",
                        (rs, n) -> report(rs.getObject(1, UUID.class), merchant),
                        merchant,
                        limit,
                        offset);
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM reconciliation_reports WHERE merchant_id=?",
                        Long.class,
                        merchant);
        return new OrderService.Page<>(items, total, limit, offset);
    }

    public OrderService.Page<Map<String, Object>> discrepancies(
            UUID merchant, int limit, int offset) {
        OrderService.validatePage(limit, offset);
        var rows =
                jdbc.queryForList(
                        """
                        SELECT id,run_id,report_row_id,classification,reference,affected_amount_paise,severity,status,evidence,created_at,resolved_at
                        FROM reconciliation_discrepancies WHERE merchant_id=? ORDER BY created_at DESC,id LIMIT ? OFFSET ?
                        """,
                        merchant,
                        limit,
                        offset);
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM reconciliation_discrepancies WHERE merchant_id=?",
                        Long.class,
                        merchant);
        return new OrderService.Page<>(rows, total, limit, offset);
    }

    public List<Map<String, Object>> history(UUID merchant, UUID id) {
        if (jdbc.queryForObject(
                        "SELECT count(*) FROM reconciliation_discrepancies WHERE id=? AND"
                                + " merchant_id=?",
                        Integer.class,
                        id,
                        merchant)
                == 0) throw ApiException.missing();
        return jdbc.queryForList(
                "SELECT actor_id,action,detail,created_at FROM reconciliation_case_history WHERE"
                        + " discrepancy_id=? ORDER BY created_at,id",
                id);
    }

    @Transactional
    public Map<String, Object> resolve(
            UUID merchant, UUID actor, UUID id, String action, String reason) {
        if (!Set.of("ACKNOWLEDGE", "TIMING_RESOLVED", "ESCALATED").contains(action)
                || reason == null
                || reason.strip().length() < 10
                || reason.length() > 1000)
            throw new IllegalArgumentException(
                    "A recognized action and reason of 10-1000 characters are required");
        var rows =
                jdbc.queryForList(
                        "SELECT * FROM reconciliation_discrepancies WHERE id=? AND merchant_id=?"
                                + " FOR UPDATE",
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        var caseRow = rows.getFirst();
        if (caseRow.get("status").equals("RESOLVED"))
            throw ApiException.conflict("Investigation is already resolved");
        if (!action.equals("ESCALATED")) {
            jdbc.update(
                    "UPDATE reconciliation_discrepancies SET status='RESOLVED',resolved_at=now()"
                            + " WHERE id=?",
                    id);
            jdbc.update(
                    "INSERT INTO"
                        + " reconciliation_resolutions(id,discrepancy_id,resolved_by,action,reason)"
                        + " VALUES (?,?,?,?,?)",
                    UUID.randomUUID(),
                    id,
                    actor,
                    action,
                    reason.strip());
        }
        jdbc.update(
                "INSERT INTO reconciliation_case_history(id,discrepancy_id,actor_id,action,detail)"
                        + " VALUES (?,?,?,?,?)",
                UUID.randomUUID(),
                id,
                actor,
                action,
                reason.strip());
        sql.audit.record(merchant, actor, "reconciliation." + action.toLowerCase(Locale.ROOT), id);
        return jdbc.queryForMap(
                "SELECT id,classification,reference,severity,status,evidence,created_at,resolved_at"
                        + " FROM reconciliation_discrepancies WHERE id=?",
                id);
    }

    @Transactional
    public Run run(UUID merchant, UUID actor, UUID reportId) {
        report(reportId, merchant);
        jdbc.queryForObject(
                "SELECT id FROM reconciliation_reports WHERE id=? FOR UPDATE",
                UUID.class,
                reportId);
        var reportRows =
                jdbc.queryForList(
                        "SELECT * FROM reconciliation_report_rows WHERE report_id=? ORDER BY"
                                + " row_number",
                        reportId);
        UUID run = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO"
                    + " reconciliation_runs(id,merchant_id,report_id,row_count,discrepancy_count)"
                    + " VALUES (?,?,?,?,0)",
                run,
                merchant,
                reportId,
                reportRows.size());
        int failures = 0;
        Set<String> seenProviderIds = new HashSet<>();
        Set<String> seenLogical = new HashSet<>();
        for (var row : reportRows) {
            String kind = (String) row.get("transaction_type");
            String providerId = (String) row.get("provider_transaction_id");
            String unique = kind + ":" + providerId;
            if (!seenProviderIds.add(unique)) {
                issue(
                        merchant,
                        run,
                        (UUID) row.get("id"),
                        "DUPLICATE_REPORT_ENTRY",
                        providerId,
                        ((Number) row.get("amount_paise")).longValue(),
                        "HIGH",
                        Map.of("transactionType", kind));
                failures++;
                continue;
            }
            UUID payment = (UUID) row.get("payment_reference"),
                    settlement = (UUID) row.get("settlement_reference");
            String logical =
                    kind
                            + ":"
                            + (kind.equals("PAYMENT") || kind.equals("REMITTANCE")
                                    ? payment
                                    : settlement);
            seenLogical.add(logical);
            Difference difference = compare(merchant, row);
            if (difference != null) {
                issue(
                        merchant,
                        run,
                        (UUID) row.get("id"),
                        difference.classification(),
                        logical,
                        ((Number) row.get("amount_paise")).longValue(),
                        difference.severity(),
                        Map.of("detail", difference.detail(), "providerTransactionId", providerId));
                failures++;
            }
        }
        for (var p :
                jdbc.queryForList(
                        "SELECT id,amount_paise FROM payments WHERE merchant_id=? AND"
                                + " accounting_version=1 AND state='CAPTURED'",
                        merchant)) {
            if (!seenLogical.contains("PAYMENT:" + p.get("id"))) {
                issue(
                        merchant,
                        run,
                        null,
                        "MISSING_PROVIDER_TRANSACTION",
                        p.get("id").toString(),
                        ((Number) p.get("amount_paise")).longValue(),
                        "HIGH",
                        Map.of("detail", "Captured payment absent from report"));
                failures++;
            }
        }
        for (var r :
                jdbc.queryForList(
                        "SELECT id,amount_paise FROM refunds WHERE merchant_id=? AND status IN"
                                + " ('SUCCEEDED','FAILED')",
                        merchant)) {
            if (!seenLogical.contains("REFUND:" + r.get("id"))) {
                issue(
                        merchant,
                        run,
                        null,
                        "MISSING_REFUND",
                        r.get("id").toString(),
                        ((Number) r.get("amount_paise")).longValue(),
                        "HIGH",
                        Map.of("detail", "Definitive refund absent from report"));
                failures++;
            }
        }
        for (var r :
                jdbc.queryForList(
                        "SELECT payment_id,amount_paise FROM remittances WHERE merchant_id=? AND"
                                + " status='COMPLETED'",
                        merchant)) {
            if (!seenLogical.contains("REMITTANCE:" + r.get("payment_id"))) {
                issue(
                        merchant,
                        run,
                        null,
                        "SETTLEMENT_MISMATCH",
                        r.get("payment_id").toString(),
                        ((Number) r.get("amount_paise")).longValue(),
                        "MEDIUM",
                        Map.of("detail", "Remittance absent from report"));
                failures++;
            }
        }
        for (var s :
                jdbc.queryForList(
                        "SELECT id,amount_paise FROM settlements WHERE merchant_id=? AND status IN"
                                + " ('COMPLETED','FAILED')",
                        merchant)) {
            if (!seenLogical.contains("PAYOUT:" + s.get("id"))) {
                issue(
                        merchant,
                        run,
                        null,
                        "SETTLEMENT_MISMATCH",
                        s.get("id").toString(),
                        ((Number) s.get("amount_paise")).longValue(),
                        "HIGH",
                        Map.of("detail", "Definitive payout absent from report"));
                failures++;
            }
        }
        for (var account :
                jdbc.queryForList(
                        """
                        SELECT a.id,a.code FROM ledger_accounts a LEFT JOIN balance_projections b ON b.account_id=a.id
                        LEFT JOIN ledger_entries e ON e.account_id=a.id LEFT JOIN ledger_journals j ON j.id=e.journal_id AND j.status='POSTED'
                        WHERE a.merchant_id=? GROUP BY a.id,b.debit_paise,b.credit_paise
                        HAVING coalesce(b.debit_paise,0)<>coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='DEBIT' AND j.id IS NOT NULL),0)
                         OR coalesce(b.credit_paise,0)<>coalesce(sum(e.amount_paise) FILTER(WHERE e.direction='CREDIT' AND j.id IS NOT NULL),0)
                        """,
                        merchant)) {
            issue(
                    merchant,
                    run,
                    null,
                    "LEDGER_PROJECTION_MISMATCH",
                    account.get("id").toString(),
                    0,
                    "HIGH",
                    Map.of("accountCode", account.get("code")));
            failures++;
        }
        jdbc.update("UPDATE reconciliation_runs SET discrepancy_count=? WHERE id=?", failures, run);
        sql.audit.record(merchant, actor, "reconciliation.run", run);
        sql.event(
                merchant,
                "reconciliation",
                run,
                0,
                "reconciliation.completed",
                Map.of(
                        "reportId",
                        reportId,
                        "rowCount",
                        reportRows.size(),
                        "discrepancyCount",
                        failures));
        return getRun(run, merchant);
    }

    private Difference compare(UUID merchant, Map<String, Object> row) {
        String type = (String) row.get("transaction_type");
        UUID payment = (UUID) row.get("payment_reference"),
                reference = (UUID) row.get("settlement_reference");
        List<Map<String, Object>> internal;
        switch (type) {
            case "PAYMENT" ->
                    internal =
                            payment == null
                                    ? List.of()
                                    : jdbc.queryForList(
                                            "SELECT amount_paise,currency,state"
                                                + " status,provider_reference FROM payments WHERE"
                                                + " id=? AND merchant_id=?",
                                            payment,
                                            merchant);
            case "REFUND" ->
                    internal =
                            reference == null
                                    ? List.of()
                                    : jdbc.queryForList(
                                            "SELECT amount_paise,currency,status,provider_reference"
                                                    + " FROM refunds WHERE id=? AND merchant_id=?",
                                            reference,
                                            merchant);
            case "REMITTANCE" ->
                    internal =
                            payment == null
                                    ? List.of()
                                    : jdbc.queryForList(
                                            "SELECT amount_paise,currency,status,provider_reference"
                                                    + " FROM remittances WHERE payment_id=? AND"
                                                    + " merchant_id=?",
                                            payment,
                                            merchant);
            case "PAYOUT" ->
                    internal =
                            reference == null
                                    ? List.of()
                                    : jdbc.queryForList(
                                            "SELECT amount_paise,currency,status,provider_reference"
                                                + " FROM settlements WHERE id=? AND merchant_id=?",
                                            reference,
                                            merchant);
            default -> throw new IllegalArgumentException("Unknown report transaction type");
        }
        if (internal.isEmpty())
            return new Difference(
                    "MISSING_INTERNAL_TRANSACTION",
                    "Provider row has no tenant-scoped internal operation",
                    "HIGH");
        var value = internal.getFirst();
        if (((Number) value.get("amount_paise")).longValue()
                        != ((Number) row.get("amount_paise")).longValue()
                || !((String) value.get("currency"))
                        .strip()
                        .equals(((String) row.get("currency")).strip()))
            return new Difference(
                    "AMOUNT_MISMATCH",
                    "Amount or currency differs from internal operation",
                    "HIGH");
        String gateway = (String) value.get("status"),
                provider = (String) row.get("transaction_status");
        boolean match =
                switch (type) {
                    case "PAYMENT" ->
                            provider.equals("CAPTURED")
                                    ? gateway.equals("CAPTURED")
                                    : provider.equals("DECLINED")
                                            ? gateway.equals("FAILED")
                                            : Set.of(
                                                            "PROCESSING",
                                                            "AUTHORIZED",
                                                            "CAPTURE_PENDING",
                                                            "UNKNOWN")
                                                    .contains(gateway);
                    case "REFUND", "PAYOUT" ->
                            provider.equals("DECLINED")
                                    ? gateway.equals("FAILED")
                                    : provider.equals("SUCCEEDED") || provider.equals("COMPLETED")
                                            ? Set.of("SUCCEEDED", "COMPLETED").contains(gateway)
                                            : false;
                    case "REMITTANCE" ->
                            gateway.equals("COMPLETED") && provider.equals("COMPLETED");
                    default -> false;
                };
        if (!match) {
            boolean pending =
                    Set.of("PROCESSING", "UNKNOWN", "PENDING", "CAPTURE_PENDING").contains(gateway);
            return new Difference(
                    pending ? "PENDING_TIMING_DIFFERENCE" : "STATUS_MISMATCH",
                    "Gateway=" + gateway + ", provider=" + provider,
                    pending ? "LOW" : "HIGH");
        }
        if (value.get("provider_reference") != null
                && !value.get("provider_reference")
                        .toString()
                        .equals(row.get("provider_transaction_id")))
            return new Difference(
                    "UNMATCHED_REFERENCE", "Provider transaction identifier differs", "HIGH");
        return null;
    }

    private void issue(
            UUID merchant,
            UUID run,
            UUID row,
            String classification,
            String reference,
            long amount,
            String severity,
            Object evidence) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO reconciliation_discrepancies(id,merchant_id,run_id,report_row_id,classification,reference,affected_amount_paise,severity,evidence)
                VALUES (?,?,?,?,?,?,?,?,?::jsonb)
                """,
                id,
                merchant,
                run,
                row,
                classification,
                reference,
                amount,
                severity,
                sql.json(evidence));
        jdbc.update(
                "INSERT INTO reconciliation_case_history(id,discrepancy_id,action,detail) VALUES"
                        + " (?,?,'OPENED',?)",
                UUID.randomUUID(),
                id,
                classification);
        sql.event(
                merchant,
                "reconciliation",
                id,
                0,
                "reconciliation.discrepancy_detected",
                Map.of(
                        "discrepancyId",
                        id,
                        "classification",
                        classification,
                        "reference",
                        reference));
    }

    public Run getRun(UUID id, UUID merchant) {
        var rows =
                jdbc.query(
                        "SELECT id,merchant_id,report_id,row_count,discrepancy_count,created_at"
                                + " FROM reconciliation_runs WHERE id=? AND merchant_id=?",
                        (rs, n) ->
                                new Run(
                                        rs.getObject(1, UUID.class),
                                        rs.getObject(2, UUID.class),
                                        rs.getObject(3, UUID.class),
                                        rs.getInt(4),
                                        rs.getInt(5),
                                        rs.getObject(6, OffsetDateTime.class)),
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }
}
