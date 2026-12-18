package io.paysentinel;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import io.paysentinel.reliability.WebhookService;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;

@Testcontainers
@org.springframework.test.annotation.DirtiesContext
@SpringBootTest
class PhaseFourIT {
    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17.7-alpine")
                    .withDatabaseName("reliability_test")
                    .withUsername("reliability_owner")
                    .withPassword("reliability_test");

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:4.1.1"));

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", postgres::getJdbcUrl);
        r.add("spring.datasource.username", postgres::getUsername);
        r.add("spring.datasource.password", postgres::getPassword);
        r.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        r.add("app.reliability.enabled", () -> "true");
        r.add("app.webhooks.allow-loopback", () -> "true");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired WebhookService endpoints;
    @Autowired KafkaTemplate<String, String> kafkaTemplate;
    @Autowired ObjectMapper mapper;

    @Test
    void kafkaDuplicateIsIdempotentAndWebhookRetriesAfterEndpointOutage() throws Exception {
        UUID merchant = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO merchants(id,business_name) VALUES (?,?)",
                merchant,
                "Phase Four Synthetic");
        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean available = new AtomicBoolean(false);
        HttpServer receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiver.createContext(
                "/hook",
                exchange -> {
                    byte[] raw = exchange.getRequestBody().readAllBytes();
                    String stamp = exchange.getRequestHeaders().getFirst("X-PaySentinel-Timestamp");
                    String signature =
                            exchange.getRequestHeaders().getFirst("X-PaySentinel-Signature");
                    assertThat(signature)
                            .isEqualTo(
                                    WebhookService.signature(
                                            secret.get(),
                                            stamp,
                                            new String(raw, StandardCharsets.UTF_8)));
                    calls.incrementAndGet();
                    int status = available.get() ? 200 : 503;
                    byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                });
        receiver.start();
        try {
            var issued =
                    endpoints.create(
                            merchant,
                            null,
                            "http://127.0.0.1:" + receiver.getAddress().getPort() + "/hook",
                            List.of("order.created"));
            secret.set(issued.signingSecret());
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT secret_ciphertext FROM webhook_endpoints WHERE id=?",
                                    String.class,
                                    issued.endpoint().id()))
                    .doesNotContain(issued.signingSecret());
            assertThatThrownBy(
                            () ->
                                    endpoints.validateDestination(
                                            "http://169.254.169.254/latest/meta-data"))
                    .isInstanceOf(IllegalArgumentException.class);
            UUID event = UUID.randomUUID(), aggregate = UUID.randomUUID();
            jdbc.update(
                    """
                    INSERT INTO outbox_events(id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,payload,correlation_id)
                    VALUES (?,?,'order',?,0,'order.created','{}'::jsonb,?)
                    """,
                    event,
                    merchant,
                    aggregate,
                    UUID.randomUUID());
            await(
                    25000,
                    () ->
                            jdbc.queryForObject(
                                            "SELECT count(*) FROM processed_events WHERE"
                                                    + " event_id=?",
                                            Integer.class,
                                            event)
                                    == 1);
            await(
                    25000,
                    () ->
                            jdbc.queryForObject(
                                            "SELECT count(*) FROM webhook_deliveries WHERE"
                                                    + " event_id=? AND status='RETRY_SCHEDULED'",
                                            Integer.class,
                                            event)
                                    == 1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT status FROM outbox_events WHERE id=?",
                                    String.class,
                                    event))
                    .isEqualTo("PUBLISHED");
            available.set(true);
            await(
                    30000,
                    () ->
                            jdbc.queryForObject(
                                            "SELECT count(*) FROM webhook_deliveries WHERE"
                                                    + " event_id=? AND status='DELIVERED'",
                                            Integer.class,
                                            event)
                                    == 1);
            String duplicate =
                    mapper.writeValueAsString(
                            Map.of(
                                    "id",
                                    event.toString(),
                                    "merchantId",
                                    merchant.toString(),
                                    "eventType",
                                    "order.created"));
            kafkaTemplate
                    .send("paysentinel.events.v1", merchant + ":order:" + aggregate, duplicate)
                    .get();
            kafkaTemplate
                    .send("paysentinel.events.v1", merchant + ":order:" + aggregate, duplicate)
                    .get();
            Thread.sleep(800);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM processed_events WHERE event_id=?",
                                    Integer.class,
                                    event))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM webhook_deliveries WHERE event_id=?",
                                    Integer.class,
                                    event))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM webhook_delivery_attempts WHERE"
                                        + " delivery_id=(SELECT id FROM webhook_deliveries WHERE"
                                        + " event_id=?)",
                                    Integer.class,
                                    event))
                    .isGreaterThanOrEqualTo(2);
            assertThat(calls.get()).isGreaterThanOrEqualTo(2);
        } finally {
            receiver.stop(0);
            secret.set(null);
        }
    }

    @Test
    void abandonedOutboxClaimIsRepublishedAfterLeaseExpiry() throws Exception {
        UUID merchant = UUID.randomUUID(), event = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO merchants(id,business_name) VALUES (?,?)",
                merchant,
                "Abandoned Claim Synthetic");
        jdbc.update(
                """
                INSERT INTO outbox_events(id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,payload,correlation_id,status,claimed_by,lease_until)
                VALUES (?,?,'order',?,0,'order.created','{}'::jsonb,?,'CLAIMED',?,now()+interval '1 hour')
                """,
                event,
                merchant,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID());
        Thread.sleep(800);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM outbox_events WHERE id=?", String.class, event))
                .isEqualTo("CLAIMED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM processed_events WHERE event_id=?",
                                Integer.class,
                                event))
                .isZero();
        jdbc.update(
                "UPDATE outbox_events SET lease_until=now()-interval '1 second' WHERE id=?", event);
        await(
                20000,
                () ->
                        jdbc.queryForObject(
                                        "SELECT count(*) FROM processed_events WHERE event_id=?",
                                        Integer.class,
                                        event)
                                == 1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM outbox_events WHERE id=?", String.class, event))
                .isEqualTo("PUBLISHED");
    }

    private final AtomicReference<String> secret = new AtomicReference<>();

    private static void await(long deadlineMs, java.util.function.BooleanSupplier check)
            throws Exception {
        long until = System.currentTimeMillis() + deadlineMs;
        while (System.currentTimeMillis() < until) {
            if (check.getAsBoolean()) return;
            Thread.sleep(150);
        }
        fail("Timed out waiting for reliable delivery");
    }
}
