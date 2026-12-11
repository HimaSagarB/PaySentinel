package io.paysentinel.lifecycle;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import io.paysentinel.identity.Secrets;
import io.paysentinel.platform.ApiException;
import io.paysentinel.platform.Audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;

@Component
public class FinancialSql {
    final JdbcTemplate jdbc;
    final ObjectMapper mapper;
    final Audit audit;
    final ObservationRegistry observations;

    public FinancialSql(JdbcTemplate jdbc, ObjectMapper mapper, Audit audit,
                        ObservationRegistry observations) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.audit = audit;
        this.observations = observations;
    }

    public void lockMerchant(UUID merchant) {
        var ids =
                jdbc.query(
                        "SELECT id FROM merchants WHERE id=? FOR UPDATE",
                        (rs, n) -> rs.getObject(1, UUID.class),
                        merchant);
        if (ids.isEmpty()) throw ApiException.missing();
    }

    public BigDecimal balance(UUID merchant, String code) {
        return jdbc.queryForObject(
                """
                SELECT coalesce(sum(CASE WHEN a.normal_direction='DEBIT' THEN coalesce(b.debit_paise,0)-coalesce(b.credit_paise,0)
                 ELSE coalesce(b.credit_paise,0)-coalesce(b.debit_paise,0) END),0)
                FROM ledger_accounts a LEFT JOIN balance_projections b ON b.account_id=a.id
                WHERE a.merchant_id=? AND a.code=?
                """,
                BigDecimal.class,
                merchant,
                code);
    }

    public UUID post(String function, UUID id) {
        if (!Set.of(
                        "post_refund_reserve",
                        "post_refund_succeed",
                        "post_refund_release",
                        "post_provider_remittance",
                        "post_settlement_reserve",
                        "post_settlement_complete",
                        "post_settlement_release")
                .contains(function))
            throw new IllegalArgumentException("Unknown journal operation");
        return Observation.createNotStarted("paysentinel.ledger.post", observations)
                .lowCardinalityKeyValue("operation", function)
                .observe(() -> jdbc.queryForObject(
                        "SELECT " + function + "(?,?)", UUID.class, id, audit.correlationId()));
    }

    public void history(
            UUID merchant,
            String kind,
            UUID id,
            String previous,
            String next,
            long version,
            String reason) {
        jdbc.update(
                "INSERT INTO"
                    + " financial_state_history(id,merchant_id,operation_kind,operation_id,from_state,to_state,aggregate_version,correlation_id,reason)"
                    + " VALUES (?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(),
                merchant,
                kind,
                id,
                previous,
                next,
                version,
                audit.correlationId(),
                reason);
        audit.record(
                merchant,
                null,
                kind.toLowerCase(Locale.ROOT) + "." + next.toLowerCase(Locale.ROOT),
                id);
    }

    public void event(
            UUID merchant, String kind, UUID id, long version, String type, Object payload) {
        jdbc.update(
                "INSERT INTO"
                    + " outbox_events(id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,payload,correlation_id,traceparent)"
                    + " VALUES (?,?,?,?,?,?,1,?::jsonb,?,?)",
                UUID.randomUUID(),
                merchant,
                kind,
                id,
                version,
                type,
                json(payload),
                audit.correlationId(),
                audit.traceparent());
    }

    public Map<String, Object> key(
            UUID merchant, String scope, String idempotencyKey, Object canonical) {
        if (idempotencyKey == null || !idempotencyKey.matches("[!-~]{8,200}"))
            throw new IllegalArgumentException(
                    "Idempotency-Key must contain 8-200 visible ASCII characters");
        String hash = Secrets.hash(json(canonical));
        jdbc.update(
                """
                INSERT INTO idempotency_records(id,merchant_id,operation_scope,idempotency_key,request_hash,status,retain_until)
                VALUES (?,?,?,?,?,'PROCESSING',now()+interval '30 days')
                ON CONFLICT(merchant_id,operation_scope,idempotency_key) DO NOTHING
                """,
                UUID.randomUUID(),
                merchant,
                scope,
                idempotencyKey,
                hash);
        var row =
                jdbc.queryForMap(
                        "SELECT * FROM idempotency_records WHERE merchant_id=? AND"
                                + " operation_scope=? AND idempotency_key=? FOR UPDATE",
                        merchant,
                        scope,
                        idempotencyKey);
        if (!hash.equals(row.get("request_hash")))
            throw ApiException.conflict("Idempotency key was used with different content");
        return row;
    }

    public void associateKey(UUID record, UUID resource) {
        jdbc.update("UPDATE idempotency_records SET resource_id=? WHERE id=?", resource, record);
    }

    public void completeKeys(UUID merchant, String scope, UUID resource, Object response) {
        jdbc.update(
                """
                UPDATE idempotency_records SET status='COMPLETED',response_status=200,safe_response=?::jsonb,completed_at=now()
                WHERE merchant_id=? AND operation_scope=? AND resource_id=? AND status='PROCESSING'
                """,
                json(response),
                merchant,
                scope,
                resource);
    }

    public <T> T replay(Map<String, Object> record, Class<T> type) {
        try {
            return mapper.readValue(record.get("safe_response").toString(), type);
        } catch (Exception ex) {
            throw new IllegalStateException("Stored financial response invalid", ex);
        }
    }

    public String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Financial JSON invalid", ex);
        }
    }
}
