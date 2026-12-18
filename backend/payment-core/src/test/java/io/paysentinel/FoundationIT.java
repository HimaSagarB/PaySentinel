package io.paysentinel;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.OffsetDateTime;
import java.util.UUID;

@Testcontainers
@org.springframework.test.annotation.DirtiesContext
@SpringBootTest
@AutoConfigureMockMvc
class FoundationIT {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17.7-alpine");

    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @Test
    void migratesRealPostgresAndExposesDatabaseReadiness() throws Exception {
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE success",
                                Integer.class))
                .isEqualTo(12);
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/api/v1/payments")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsCrossMerchantOrderReferenceAndNonpositiveMoney() {
        var merchant = merchant();
        var other = merchant();
        var order = order(merchant);
        assertThatThrownBy(() -> payment(other, order, "CREATED", 100))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> payment(merchant, order, "CREATED", 0))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void unknownAttemptBlocksAnotherChargeablePayment() {
        var merchant = merchant();
        var order = order(merchant);
        payment(merchant, order, "UNKNOWN", 100);
        assertThatThrownBy(() -> payment(merchant, order, "CREATED", 100))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void definitiveFailureAllowsAnotherAttemptButCaptureBlocksFurtherAttempts() {
        var merchant = merchant();
        var order = order(merchant);
        payment(merchant, order, "FAILED", 100);
        payment(merchant, order, "CAPTURED", 100);
        assertThatThrownBy(() -> payment(merchant, order, "CREATED", 100))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void idempotencyReservationIsUniquePerMerchantAndScope() {
        var merchant = merchant();
        var sql =
                "INSERT INTO"
                    + " idempotency_records(id,merchant_id,operation_scope,idempotency_key,request_hash,status,retain_until)"
                    + " VALUES (?,?, 'payment','same-key',?,'PROCESSING',?)";
        jdbc.update(
                sql,
                UUID.randomUUID(),
                merchant,
                "a".repeat(64),
                OffsetDateTime.now().plusDays(30));
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        sql,
                                        UUID.randomUUID(),
                                        merchant,
                                        "a".repeat(64),
                                        OffsetDateTime.now().plusDays(30)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID merchant() {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO merchants(id,business_name) VALUES (?, 'Synthetic merchant')", id);
        return id;
    }

    private UUID order(UUID merchant) {
        var id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO orders(id,merchant_id,merchant_reference,amount_paise,expires_at)"
                        + " VALUES (?,?,?,100,?)",
                id,
                merchant,
                id.toString(),
                OffsetDateTime.now().plusHours(1));
        return id;
    }

    private void payment(UUID merchant, UUID order, String state, long amount) {
        new org.springframework.transaction.support.TransactionTemplate(transactions)
                .executeWithoutResult(
                        ignored -> {
                            UUID id = UUID.randomUUID();
                            jdbc.update(
                                    "INSERT INTO"
                                        + " payments(id,merchant_id,order_id,amount_paise,method,state,fee_basis_points,fee_paise)"
                                        + " VALUES (?,?,?,?,'UPI','CREATED',200,?)",
                                    id,
                                    merchant,
                                    order,
                                    amount,
                                    amount * 200 / 10000);
                            history(id, null, "CREATED", 0);
                            String[] states =
                                    switch (state) {
                                        case "UNKNOWN" -> new String[] {"PROCESSING", "UNKNOWN"};
                                        case "FAILED" -> new String[] {"PROCESSING", "FAILED"};
                                        case "CAPTURED" ->
                                                new String[] {
                                                    "PROCESSING",
                                                    "AUTHORIZED",
                                                    "CAPTURE_PENDING",
                                                    "CAPTURED"
                                                };
                                        default -> new String[] {};
                                    };
                            String previous = "CREATED";
                            int version = 0;
                            for (String next : states) {
                                version++;
                                jdbc.update(
                                        "UPDATE payments SET state=?,version=? WHERE id=?",
                                        next,
                                        version,
                                        id);
                                history(id, previous, next, version);
                                previous = next;
                            }
                            if (state.equals("CAPTURED")) {
                                // Explicit synthetic DB fixture; provider consistency is tested in
                                // the HTTP suites.
                                jdbc.update(
                                        "UPDATE payments SET provider_reference=? WHERE id=?",
                                        UUID.randomUUID(),
                                        id);
                                jdbc.update("UPDATE orders SET status='PAID' WHERE id=?", order);
                                jdbc.queryForObject(
                                        "SELECT post_payment_capture(?,?)",
                                        UUID.class,
                                        id,
                                        UUID.randomUUID());
                            }
                        });
    }

    private void history(UUID id, String from, String to, int version) {
        jdbc.update(
                "INSERT INTO"
                    + " payment_state_history(id,payment_id,from_state,to_state,aggregate_version,reason,correlation_id)"
                    + " VALUES (?,?,?,?,?,'Database constraint fixture',?)",
                UUID.randomUUID(),
                id,
                from,
                to,
                version,
                UUID.randomUUID());
    }
}
