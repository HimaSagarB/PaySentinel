package io.paysentinel.reliability;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.TimeUnit;

@Configuration
class EventTopic {
    @Bean
    @ConditionalOnProperty(name = "app.reliability.enabled", havingValue = "true")
    NewTopic financialEvents(@Value("${app.reliability.topic}") String topic) {
        return new NewTopic(topic, 3, (short) 1);
    }
}

@Service
@ConditionalOnProperty(name = "app.reliability.enabled", havingValue = "true")
class EventPipeline {
    private final OutboxStore outbox;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;
    private final Tracer tracer;
    private final Propagator propagator;
    private final String topic;
    private final UUID worker = UUID.randomUUID();

    EventPipeline(
            OutboxStore outbox,
            KafkaTemplate<String, String> kafka,
            ObjectMapper mapper,
            JdbcTemplate jdbc,
            Tracer tracer,
            Propagator propagator,
            @Value("${app.reliability.topic}") String topic) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.tracer = tracer;
        this.propagator = propagator;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${app.reliability.outbox-poll-ms:500}")
    void publish() {
        for (var e : outbox.claim(worker, 20)) {
            var parent = e.traceparent() == null
                    ? tracer.spanBuilder()
                    : propagator.extract(Map.of("traceparent", e.traceparent()), Map::get);
            var span = parent.name("paysentinel.outbox.publish")
                    .tag("correlation.id", e.correlationId().toString())
                    .tag("event.type", e.eventType()).start();
            try (var scope = tracer.withSpan(span)) {
                var envelope = new LinkedHashMap<String, Object>();
                envelope.put("id", e.id());
                envelope.put("merchantId", e.merchantId());
                envelope.put("aggregateType", e.aggregateType());
                envelope.put("aggregateId", e.aggregateId());
                envelope.put("aggregateVersion", e.aggregateVersion());
                envelope.put("eventType", e.eventType());
                envelope.put("schemaVersion", e.schemaVersion());
                envelope.put("payload", mapper.readTree(e.payload()));
                envelope.put("correlationId", e.correlationId());
                envelope.put("createdAt", e.createdAt());
                String raw = mapper.writeValueAsString(envelope);
                kafka.send(
                                topic,
                                e.merchantId() + ":" + e.aggregateType() + ":" + e.aggregateId(),
                                raw)
                        .get(5, TimeUnit.SECONDS);
                outbox.published(e.id(), worker);
            } catch (Exception failure) {
                span.error(failure);
                outbox.failed(e.id(), worker, e.attempts(), failure.toString());
                outbox.releaseUnsent(worker);
                break;
            } finally {
                span.end();
            }
        }
    }

    @KafkaListener(topics = "${app.reliability.topic}", groupId = "paysentinel-webhook-dispatch")
    @Transactional
    public void consume(String raw) throws Exception {
        var event = mapper.readTree(raw);
        UUID id = UUID.fromString(event.path("id").asText());
        UUID merchant = UUID.fromString(event.path("merchantId").asText());
        String type = event.path("eventType").asText();
        int inserted =
                jdbc.update(
                        """
                        INSERT INTO processed_events(event_id,event_type) SELECT id,? FROM outbox_events
                        WHERE id=? AND merchant_id=? AND event_type=? ON CONFLICT DO NOTHING
                        """,
                        type,
                        id,
                        merchant,
                        type);
        if (inserted == 0) return;
        jdbc.update(
                """
                INSERT INTO webhook_deliveries(id,merchant_id,endpoint_id,event_id)
                SELECT gen_random_uuid(),merchant_id,id,? FROM webhook_endpoints
                WHERE merchant_id=? AND status='ACTIVE' AND ?=ANY(subscribed_events)
                ON CONFLICT(endpoint_id,event_id) DO NOTHING
                """,
                id,
                merchant,
                type);
    }
}
