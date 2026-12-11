package io.paysentinel.lifecycle;

import io.paysentinel.platform.ApiException;
import io.paysentinel.platform.Audit;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SettlementSchedules {
    private final JdbcTemplate jdbc;
    private final FinancialSql financial;
    private final RefundStore refunds;
    private final SettlementFlow settlements;
    private final TransactionTemplate transactions;
    private final Audit audit;
    private final boolean enabled;

    public SettlementSchedules(JdbcTemplate jdbc, FinancialSql financial, RefundStore refunds,
            SettlementFlow settlements, TransactionTemplate transactions, Audit audit,
            @Value("${app.settlement.schedules-enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.financial = financial;
        this.refunds = refunds;
        this.settlements = settlements;
        this.transactions = transactions;
        this.audit = audit;
        this.enabled = enabled;
    }

    public record Schedule(String cadence, OffsetDateTime nextRunAt, long minimumPaise) {}
    record Due(UUID merchant, OffsetDateTime dueAt, long amountPaise) {}

    public Schedule get(UUID merchant) {
        var rows = jdbc.query("SELECT cadence,next_run_at,minimum_paise FROM settlement_schedules WHERE merchant_id=?",
                (rs, row) -> new Schedule(rs.getString(1), rs.getObject(2, OffsetDateTime.class), rs.getLong(3)),
                merchant);
        return rows.isEmpty() ? new Schedule("MANUAL", null, 1) : rows.getFirst();
    }

    @Transactional
    public Schedule configure(UUID merchant, UUID actor, Schedule request) {
        if (request == null || !Set.of("MANUAL", "DAILY", "WEEKLY").contains(request.cadence()))
            throw new IllegalArgumentException("Invalid settlement cadence");
        if (request.minimumPaise() < 1 || request.minimumPaise() > 100000000000L)
            throw new IllegalArgumentException("Invalid settlement minimum");
        if (request.cadence().equals("MANUAL") != (request.nextRunAt() == null))
            throw new IllegalArgumentException("Scheduled cadence requires a next run time");
        if (request.nextRunAt() != null && !request.nextRunAt().isAfter(OffsetDateTime.now()))
            throw new IllegalArgumentException("Next settlement run must be in the future");
        financial.lockMerchant(merchant);
        jdbc.update("""
                INSERT INTO settlement_schedules(merchant_id,cadence,next_run_at,minimum_paise)
                VALUES (?,?,?,?) ON CONFLICT(merchant_id) DO UPDATE SET
                cadence=excluded.cadence,next_run_at=excluded.next_run_at,
                minimum_paise=excluded.minimum_paise,updated_at=now()
                """, merchant, request.cadence(), request.nextRunAt(), request.minimumPaise());
        audit.record(merchant, actor, "settlement.schedule.configured", merchant);
        return get(merchant);
    }

    @Scheduled(initialDelayString="${app.settlement.schedule-poll-ms:60000}",
            fixedDelayString="${app.settlement.schedule-poll-ms:60000}")
    public void poll() {
        if (enabled) runDue();
    }

    public void runDue() {
        for (int i = 0; i < 10; i++) {
            Due due = transactions.execute(status -> claimOne());
            if (due == null) break;
        }
        List<Due> pending = jdbc.query("""
                SELECT merchant_id,due_at,amount_paise FROM settlement_schedule_runs
                WHERE status='PENDING' ORDER BY created_at,merchant_id LIMIT 10
                """, (rs, row) -> new Due(rs.getObject(1, UUID.class),
                        rs.getObject(2, OffsetDateTime.class), rs.getLong(3)));
        for (Due due : pending) {
            String identity = UUID.nameUUIDFromBytes(
                    (due.merchant() + ":" + due.dueAt().toInstant()).getBytes(StandardCharsets.UTF_8)).toString();
            try {
                var result = settlements.run(due.merchant(), "AUTO-" + identity,
                        due.amountPaise(), "success", identity);
                if (Set.of("COMPLETED", "FAILED").contains(result.status()))
                    jdbc.update("""
                            UPDATE settlement_schedule_runs SET status='COMPLETED',settlement_id=?,
                            updated_at=now() WHERE merchant_id=? AND due_at=? AND status='PENDING'
                            """, result.id(), due.merchant(), due.dueAt());
            } catch (ApiException conflict) {
                jdbc.update("""
                        UPDATE settlement_schedule_runs SET status='SKIPPED',
                        last_error='Insufficient eligible funding at dispatch',updated_at=now()
                        WHERE merchant_id=? AND due_at=? AND status='PENDING'
                        """, due.merchant(), due.dueAt());
            } catch (Exception transientFailure) {
                jdbc.update("""
                        UPDATE settlement_schedule_runs SET last_error=?,updated_at=now()
                        WHERE merchant_id=? AND due_at=? AND status='PENDING'
                        """, transientFailure.getClass().getSimpleName(), due.merchant(), due.dueAt());
            }
        }
    }

    private Due claimOne() {
        var rows = jdbc.query("""
                SELECT merchant_id,next_run_at,minimum_paise,cadence FROM settlement_schedules
                WHERE cadence<>'MANUAL' AND next_run_at<=now()
                ORDER BY next_run_at,merchant_id FOR UPDATE SKIP LOCKED LIMIT 1
                """, (rs, row) -> new Object[] {rs.getObject(1, UUID.class),
                        rs.getObject(2, OffsetDateTime.class), rs.getLong(3), rs.getString(4)});
        if (rows.isEmpty()) return null;
        var row = rows.getFirst();
        UUID merchant = (UUID) row[0];
        OffsetDateTime dueAt = (OffsetDateTime) row[1];
        // Reservation rechecks these balances under the merchant lock after this claim commits.
        long payable = nonnegative(financial.balance(merchant, "MERCHANT_PAYABLE"));
        long cash = nonnegative(financial.balance(merchant, "PLATFORM_SETTLEMENT_CASH"));
        long funding = 0;
        for (var item : refunds.fundingRows(merchant))
            funding += Math.min(100000000000L - funding, Math.max(0,
                    ((Number) item.get("available_paise")).longValue()));
        long amount = Math.min(100000000000L, Math.min(Math.min(payable, cash), funding));
        String interval = row[3].equals("DAILY") ? "1 day" : "7 days";
        jdbc.update("UPDATE settlement_schedules SET next_run_at=greatest(next_run_at,now()) + (?::interval),updated_at=now() WHERE merchant_id=?",
                interval, merchant);
        if (amount < (long) row[2]) return new Due(merchant, dueAt, 0);
        jdbc.update("""
                INSERT INTO settlement_schedule_runs(merchant_id,due_at,amount_paise,status)
                VALUES (?,?,?,'PENDING') ON CONFLICT DO NOTHING
                """, merchant, dueAt, amount);
        return new Due(merchant, dueAt, amount);
    }

    private long nonnegative(BigDecimal value) {
        return Math.max(0, value.longValueExact());
    }
}
