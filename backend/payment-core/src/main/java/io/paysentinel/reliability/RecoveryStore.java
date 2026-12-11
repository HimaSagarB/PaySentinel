package io.paysentinel.reliability;

import io.paysentinel.platform.ApiException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class RecoveryStore {
    private final JdbcTemplate jdbc;

    RecoveryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Job(
            UUID id, UUID merchantId, String kind, UUID operationId, String status, int attempts) {}

    @Transactional
    public void discover() {
        jdbc.update(
                """
                INSERT INTO recovery_jobs(id,merchant_id,operation_kind,operation_id)
                SELECT gen_random_uuid(),merchant_id,'PAYMENT',id FROM payments
                WHERE state='UNKNOWN' OR state IN ('PROCESSING','AUTHORIZED','CAPTURE_PENDING') AND updated_at<now()-interval '15 seconds'
                ON CONFLICT(operation_kind,operation_id) DO NOTHING
                """);
        jdbc.update(
                """
                INSERT INTO recovery_jobs(id,merchant_id,operation_kind,operation_id)
                SELECT gen_random_uuid(),merchant_id,'REFUND',id FROM refunds
                WHERE status='UNKNOWN' OR status='PROCESSING' AND updated_at<now()-interval '15 seconds'
                ON CONFLICT(operation_kind,operation_id) DO NOTHING
                """);
        jdbc.update(
                """
                INSERT INTO recovery_jobs(id,merchant_id,operation_kind,operation_id)
                SELECT gen_random_uuid(),merchant_id,'REMITTANCE',id FROM remittances
                WHERE status='UNKNOWN' OR status='PENDING' AND updated_at<now()-interval '15 seconds'
                ON CONFLICT(operation_kind,operation_id) DO NOTHING
                """);
        jdbc.update(
                """
                INSERT INTO recovery_jobs(id,merchant_id,operation_kind,operation_id)
                SELECT gen_random_uuid(),merchant_id,'SETTLEMENT',id FROM settlements
                WHERE status='UNKNOWN' OR status='PROCESSING' AND updated_at<now()-interval '15 seconds'
                ON CONFLICT(operation_kind,operation_id) DO NOTHING
                """);
    }

    @Transactional
    public List<Job> claim(UUID worker, int limit) {
        return jdbc.query(
                """
                UPDATE recovery_jobs j SET status='CLAIMED',claimed_by=?,lease_until=now()+interval '45 seconds',attempts=attempts+1
                WHERE j.id IN (SELECT id FROM recovery_jobs
                  WHERE (status='PENDING' AND next_attempt_at<=now()) OR (status='CLAIMED' AND lease_until<now())
                  ORDER BY created_at,id FOR UPDATE SKIP LOCKED LIMIT ?)
                RETURNING id,merchant_id,operation_kind,operation_id,status,attempts
                """,
                (rs, n) ->
                        new Job(
                                rs.getObject(1, UUID.class),
                                rs.getObject(2, UUID.class),
                                rs.getString(3),
                                rs.getObject(4, UUID.class),
                                rs.getString(5),
                                rs.getInt(6)),
                worker,
                limit);
    }

    @Transactional
    public Job manualClaim(UUID merchant, UUID id, UUID worker) {
        int count =
                jdbc.update(
                        """
                        UPDATE recovery_jobs SET status='CLAIMED',claimed_by=?,lease_until=now()+interval '45 seconds',attempts=attempts+1
                        WHERE id=? AND merchant_id=? AND status IN ('PENDING','ESCALATED')
                        """,
                        worker,
                        id,
                        merchant);
        if (count != 1)
            throw ApiException.conflict("Recovery job is unavailable or already claimed");
        return find(merchant, id);
    }

    @Transactional
    public void finish(Job job, UUID worker, boolean resolved, String detail) {
        String state = resolved ? "RESOLVED" : job.attempts() >= 8 ? "ESCALATED" : "PENDING";
        long seconds =
                Math.min(300, 1L << Math.min(8, job.attempts()))
                        + ThreadLocalRandom.current().nextLong(1, 8);
        int count =
                jdbc.update(
                        """
                        UPDATE recovery_jobs SET status=?,next_attempt_at=now()+(? * interval '1 second'),lease_until=NULL,
                         claimed_by=NULL,last_error=?,resolved_at=CASE WHEN ?='RESOLVED' THEN now() ELSE resolved_at END
                        WHERE id=? AND claimed_by=? AND status='CLAIMED'
                        """,
                        state,
                        seconds,
                        trim(detail),
                        state,
                        job.id(),
                        worker);
        if (count == 1)
            jdbc.update(
                    "INSERT INTO recovery_attempts(id,job_id,attempt_number,outcome,detail) VALUES"
                            + " (?,?,?,?,?)",
                    UUID.randomUUID(),
                    job.id(),
                    job.attempts(),
                    state,
                    trim(detail));
    }

    public Job find(UUID merchant, UUID id) {
        var rows =
                jdbc.query(
                        "SELECT id,merchant_id,operation_kind,operation_id,status,attempts FROM"
                                + " recovery_jobs WHERE id=? AND merchant_id=?",
                        (rs, n) ->
                                new Job(
                                        rs.getObject(1, UUID.class),
                                        rs.getObject(2, UUID.class),
                                        rs.getString(3),
                                        rs.getObject(4, UUID.class),
                                        rs.getString(5),
                                        rs.getInt(6)),
                        id,
                        merchant);
        if (rows.isEmpty()) throw ApiException.missing();
        return rows.getFirst();
    }

    public List<Map<String, Object>> recent(UUID merchant, int limit) {
        return jdbc.queryForList(
                "SELECT"
                    + " id,merchant_id,operation_kind,operation_id,status,attempts,next_attempt_at,lease_until,last_error,created_at,resolved_at"
                    + " FROM recovery_jobs WHERE merchant_id=? ORDER BY created_at DESC,id LIMIT ?",
                merchant,
                Math.min(Math.max(limit, 1), 100));
    }

    public List<Map<String, Object>> attempts(UUID merchant, UUID id) {
        find(merchant, id);
        return jdbc.queryForList(
                "SELECT attempt_number,outcome,detail,attempted_at FROM recovery_attempts WHERE"
                        + " job_id=? ORDER BY attempt_number",
                id);
    }

    private String trim(String detail) {
        return detail == null ? null : detail.substring(0, Math.min(500, detail.length()));
    }
}
