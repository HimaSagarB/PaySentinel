package io.paysentinel.lifecycle;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ReconciliationFlow {
    private static final List<String> HEADERS =
            List.of(
                    "provider_transaction_id",
                    "merchant_reference",
                    "payment_reference",
                    "transaction_type",
                    "amount_paise",
                    "currency",
                    "transaction_status",
                    "settlement_reference",
                    "occurred_at");
    private final ReconciliationStore store;
    private final FinancialProvider provider;
    private final FinancialSql sql;
    private final JdbcTemplate jdbc;

    public ReconciliationFlow(
            ReconciliationStore store, FinancialProvider provider, FinancialSql sql) {
        this.store = store;
        this.provider = provider;
        this.sql = sql;
        this.jdbc = sql.jdbc;
    }

    public ReconciliationStore.Report importCsv(
            UUID merchant, UUID actor, String name, String csv) {
        if (csv == null || csv.length() > 1_000_000)
            throw new IllegalArgumentException("CSV report exceeds 1 MB");
        var records = parse(csv);
        if (records.isEmpty() || !records.getFirst().equals(HEADERS))
            throw new IllegalArgumentException("Unexpected reconciliation CSV header");
        if (records.size() > 10_001)
            throw new IllegalArgumentException("CSV report exceeds 10,000 rows");
        var rows = new ArrayList<ReconciliationStore.ReportRow>();
        for (int i = 1; i < records.size(); i++) {
            var record = records.get(i);
            if (record.size() == 1 && record.getFirst().isBlank()) continue;
            if (record.size() != HEADERS.size())
                throw new IllegalArgumentException("Invalid CSV row " + (i + 1));
            rows.add(
                    new ReconciliationStore.ReportRow(
                            record.get(0),
                            blankToNull(record.get(1)),
                            uuid(record.get(2)),
                            record.get(3),
                            Long.parseLong(record.get(4)),
                            record.get(5),
                            record.get(6),
                            uuid(record.get(7)),
                            OffsetDateTime.parse(record.get(8))));
        }
        validate(rows);
        return store.importRows(merchant, actor, "CSV_IMPORT", name, csv, rows);
    }

    public ReconciliationStore.Report fetch(UUID merchant, UUID actor) {
        // Each independent provider report is global; retain only tenant-linked rows.
        Set<String> providerCodes =
                new HashSet<>(
                        jdbc.queryForList(
                                "SELECT DISTINCT provider_code FROM payments WHERE merchant_id=?",
                                String.class,
                                merchant));
        Set<String> paymentIds =
                new HashSet<>(
                        jdbc.queryForList(
                                "SELECT id::text FROM payments WHERE merchant_id=?",
                                String.class,
                                merchant));
        Set<String> settlementIds =
                new HashSet<>(
                        jdbc.queryForList(
                                "SELECT id::text FROM settlements WHERE merchant_id=?",
                                String.class,
                                merchant));
        if (!settlementIds.isEmpty()) providerCodes.add("ALPHA");
        var selected = new ArrayList<Map<String, Object>>();
        for (var row : provider.report(providerCodes)) {
            Object payment = row.get("payment_reference"),
                    settlement = row.get("settlement_reference");
            if (payment != null && paymentIds.contains(payment.toString())
                    || row.get("transaction_type").equals("PAYOUT")
                            && settlement != null
                            && settlementIds.contains(settlement.toString())) selected.add(row);
        }
        var rows = new ArrayList<ReconciliationStore.ReportRow>();
        for (var row : selected)
            rows.add(
                    new ReconciliationStore.ReportRow(
                            Objects.toString(row.get("provider_transaction_id")),
                            null,
                            uuid(Objects.toString(row.get("payment_reference"), "")),
                            Objects.toString(row.get("transaction_type")),
                            ((Number) row.get("amount_paise")).longValue(),
                            Objects.toString(row.get("currency")).strip(),
                            Objects.toString(row.get("transaction_status")),
                            uuid(Objects.toString(row.get("settlement_reference"), "")),
                            OffsetDateTime.parse(Objects.toString(row.get("occurred_at")))));
        validate(rows);
        return store.importRows(
                merchant,
                actor,
                "PROVIDER_FETCH",
                "Provider Alpha report",
                sql.json(selected),
                rows);
    }

    private void validate(List<ReconciliationStore.ReportRow> rows) {
        for (var row : rows) {
            if (row.providerTransactionId() == null
                    || row.providerTransactionId().isBlank()
                    || row.providerTransactionId().length() > 128
                    || !Set.of("PAYMENT", "REFUND", "REMITTANCE", "PAYOUT")
                            .contains(row.transactionType())
                    || row.amountPaise() < 0
                    || row.amountPaise() > 100_000_000_000L
                    || !row.currency().equals("INR")
                    || row.transactionStatus() == null
                    || row.transactionStatus().isBlank()
                    || row.transactionStatus().length() > 24
                    || row.occurredAt() == null)
                throw new IllegalArgumentException("Invalid financial report row");
        }
    }

    private UUID uuid(String value) {
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    static List<List<String>> parse(String csv) {
        var rows = new ArrayList<List<String>>();
        var row = new ArrayList<String>();
        var cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else quoted = !quoted;
            } else if (c == ',' && !quoted) {
                row.add(cell.toString());
                cell.setLength(0);
            } else if ((c == '\n' || c == '\r') && !quoted) {
                if (c == '\r' && i + 1 < csv.length() && csv.charAt(i + 1) == '\n') i++;
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else cell.append(c);
        }
        if (quoted) throw new IllegalArgumentException("Unclosed CSV quote");
        if (!row.isEmpty() || !cell.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }
}
