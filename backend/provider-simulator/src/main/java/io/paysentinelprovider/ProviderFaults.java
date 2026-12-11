package io.paysentinelprovider;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
class ProviderFaults {
    private final JdbcTemplate jdbc;
    private final String name;

    ProviderFaults(JdbcTemplate jdbc, @Value("${provider.name:ALPHA}") String name) {
        this.jdbc = jdbc;
        this.name = name;
    }

    record Behavior(
            boolean unavailable,
            int latencyMs,
            int declinePercent,
            int lostResponsePercent,
            long reportAmountOffsetPaise,
            long seed) {}

    Behavior current() {
        return jdbc.queryForObject(
                "SELECT"
                    + " unavailable,latency_ms,decline_percent,lost_response_percent,report_amount_offset_paise,seed"
                    + " FROM provider_behavior",
                (rs, n) ->
                        new Behavior(
                                rs.getBoolean(1),
                                rs.getInt(2),
                                rs.getInt(3),
                                rs.getInt(4),
                                rs.getLong(5),
                                rs.getLong(6)));
    }

    Behavior configure(Behavior value) {
        if (value.latencyMs() < 0
                || value.latencyMs() > 10000
                || value.declinePercent() < 0
                || value.declinePercent() > 100
                || value.lostResponsePercent() < 0
                || value.lostResponsePercent() > 100
                || Math.abs(value.reportAmountOffsetPaise()) > 1000000)
            throw new IllegalArgumentException("Invalid provider behavior bounds");
        jdbc.update(
                "UPDATE provider_behavior SET"
                    + " unavailable=?,latency_ms=?,decline_percent=?,lost_response_percent=?,report_amount_offset_paise=?,seed=?,updated_at=now()",
                value.unavailable(),
                value.latencyMs(),
                value.declinePercent(),
                value.lostResponsePercent(),
                value.reportAmountOffsetPaise(),
                value.seed());
        return current();
    }

    Map<String, Object> health() {
        return Map.of(
                "provider", name, "available", !current().unavailable(), "behavior", current());
    }

    void before() {
        var behavior = current();
        if (behavior.unavailable())
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Synthetic provider outage");
        if (behavior.latencyMs() > 0) {
            try {
                Thread.sleep(behavior.latencyMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            }
        }
    }

    boolean decline(UUID operation) {
        return chosen(operation, "decline", current().declinePercent());
    }

    boolean lose(UUID operation) {
        return chosen(operation, "lost", current().lostResponsePercent());
    }

    private boolean chosen(UUID id, String kind, int percent) {
        if (percent == 0) return false;
        long value = Objects.hash(id, kind, current().seed());
        return Math.floorMod(value, 100) < percent;
    }

    List<Map<String, Object>> report(List<Map<String, Object>> rows) {
        long offset = current().reportAmountOffsetPaise();
        if (offset != 0 && !rows.isEmpty()) {
            var first = rows.getFirst();
            long amount = ((Number) first.get("amount_paise")).longValue() + offset;
            if (amount >= 0) first.put("amount_paise", amount);
        }
        return rows;
    }
}
