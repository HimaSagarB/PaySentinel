package io.paysentinel.reliability;

import io.paysentinel.platform.ApiException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class OutboxStore {
    private final JdbcTemplate jdbc;

    public OutboxStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Event(
            UUID id,
            UUID merchantId,
            String aggregateType,
            UUID aggregateId,
            long aggregateVersion,
            String eventType,
            int schemaVersion,
            String payload,
            UUID correlationId,
            String traceparent,
            OffsetDateTime createdAt,
            int attempts) {}

    @Transactional
    public List<Event> claim(UUID worker, int limit) {
        return jdbc.query(
                """
                UPDATE outbox_events o SET status='CLAIMED',claimed_by=?,lease_until=now()+interval '30 seconds',attempts=attempts+1
                WHERE o.id IN (SELECT id FROM outbox_events
                 WHERE (status='PENDING' AND next_attempt_at<=now()) OR (status='CLAIMED' AND lease_until<now())
                 ORDER BY created_at,id FOR UPDATE SKIP LOCKED LIMIT ?)
                RETURNING id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,
                 payload::text,correlation_id,traceparent,created_at,attempts
                """,
                (rs, n) ->
                        new Event(
                                rs.getObject(1, UUID.class),
                                rs.getObject(2, UUID.class),
                                rs.getString(3),
                                rs.getObject(4, UUID.class),
                                rs.getLong(5),
                                rs.getString(6),
                                rs.getInt(7),
                                rs.getString(8),
                                rs.getObject(9, UUID.class),
                                rs.getString(10),
                                rs.getObject(11, OffsetDateTime.class),
                                rs.getInt(12)),
                worker,
                limit);
    }

    @Transactional
    public void published(UUID id, UUID worker) {
        jdbc.update(
                "UPDATE outbox_events SET"
                    + " status='PUBLISHED',published_at=now(),lease_until=NULL,claimed_by=NULL,last_error=NULL"
                    + " WHERE id=? AND claimed_by=? AND status='CLAIMED'",
                id,
                worker);
    }

    @Transactional
    public void failed(UUID id, UUID worker, int attempts, String error) {
        long seconds = Math.min(300, 1L << Math.min(8, attempts));
        long jitter =
                java.util.concurrent.ThreadLocalRandom.current().nextLong(Math.max(1, seconds / 4));
        jdbc.update(
                """
                UPDATE outbox_events SET status=CASE WHEN attempts>=20 THEN 'DEAD_LETTERED' ELSE 'PENDING' END,
                 next_attempt_at=now()+(? * interval '1 second'),lease_until=NULL,claimed_by=NULL,last_error=?
                WHERE id=? AND claimed_by=? AND status='CLAIMED'
                """,
                seconds + jitter,
                trim(error),
                id,
                worker);
    }

    @Transactional
    public void releaseUnsent(UUID worker) {
        jdbc.update(
                "UPDATE outbox_events SET"
                    + " status='PENDING',claimed_by=NULL,lease_until=NULL,next_attempt_at=now()+interval"
                    + " '2 seconds' WHERE claimed_by=? AND status='CLAIMED'",
                worker);
    }

    public Map<String, Object> metrics(UUID merchant) {
        return jdbc.queryForMap(
                """
                SELECT count(*) FILTER(WHERE status='PENDING') pending,
                 count(*) FILTER(WHERE status='CLAIMED') claimed,
                 count(*) FILTER(WHERE status='DEAD_LETTERED') dead_lettered,
                 extract(epoch FROM now()-min(created_at) FILTER(WHERE status IN ('PENDING','CLAIMED')))::bigint oldest_pending_seconds
                FROM outbox_events WHERE merchant_id=?
                """,
                merchant);
    }

    public List<Map<String, Object>> recent(UUID merchant, int limit) {
        return jdbc.queryForList(
                "SELECT"
                    + " id,merchant_id,aggregate_type,aggregate_id,event_type,status,attempts,next_attempt_at,created_at,published_at,last_error"
                    + " FROM outbox_events WHERE merchant_id=? ORDER BY created_at DESC,id LIMIT ?",
                merchant,
                Math.min(Math.max(limit, 1), 100));
    }

    @Transactional
    public Map<String, Object> replay(UUID merchant, UUID id) {
        int updated =
                jdbc.update(
                        "UPDATE outbox_events SET"
                            + " status='PENDING',attempts=0,next_attempt_at=now(),lease_until=NULL,claimed_by=NULL,last_error=NULL"
                            + " WHERE id=? AND merchant_id=? AND status='DEAD_LETTERED'",
                        id,
                        merchant);
        if (updated != 1)
            throw ApiException.conflict("Only dead-lettered tenant events can be replayed");
        return jdbc.queryForMap(
                "SELECT id,event_type,status,attempts,next_attempt_at FROM outbox_events WHERE"
                        + " id=?",
                id);
    }

    private String trim(String error) {
        return error == null
                ? "Unknown publication error"
                : error.substring(0, Math.min(500, error.length()));
    }
}
