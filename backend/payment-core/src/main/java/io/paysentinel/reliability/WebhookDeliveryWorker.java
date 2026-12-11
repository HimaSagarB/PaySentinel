package io.paysentinel.reliability;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;

import io.paysentinel.orders.OrderService;
import io.paysentinel.platform.ApiException;
import io.paysentinel.platform.Audit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class WebhookDeliveryWorker {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final WebhookService service;
    private final Audit audit;
    private final Tracer tracer;
    private final Propagator propagator;
    private final TransactionTemplate transactions;
    private final boolean enabled;
    private final UUID worker = UUID.randomUUID();

    WebhookDeliveryWorker(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            WebhookService service,
            Audit audit,
            Tracer tracer,
            Propagator propagator,
            TransactionTemplate transactions,
            @Value("${app.reliability.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.service = service;
        this.audit = audit;
        this.tracer = tracer;
        this.propagator = propagator;
        this.transactions = transactions;
        this.enabled = enabled;
    }

    record Delivery(
            UUID id,
            UUID merchantId,
            UUID endpointId,
            UUID eventId,
            String url,
            String traceparent,
            int attempts,
            String status) {}

    @Scheduled(fixedDelayString = "${app.reliability.webhook-poll-ms:1000}")
    void poll() {
        if (!enabled) return;
        for (var delivery : claim(10)) send(delivery);
    }

    @Transactional
    public List<Delivery> claim(int limit) {
        return jdbc.query(
                """
                UPDATE webhook_deliveries d SET status='DELIVERING',claimed_by=?,lease_until=now()+interval '30 seconds',attempts=attempts+1
                WHERE d.id IN (SELECT id FROM webhook_deliveries
                 WHERE (status IN ('PENDING','RETRY_SCHEDULED') AND next_attempt_at<=now())
                    OR (status='DELIVERING' AND lease_until<now())
                 ORDER BY created_at,id FOR UPDATE SKIP LOCKED LIMIT ?)
                RETURNING id,merchant_id,endpoint_id,event_id,attempts,status
                """,
                (rs, n) -> {
                    UUID endpoint = rs.getObject(3, UUID.class);
                    String url =
                            jdbc.queryForObject(
                                    "SELECT url FROM webhook_endpoints WHERE id=?",
                                    String.class,
                                    endpoint);
                    String traceparent = jdbc.queryForObject(
                            "SELECT traceparent FROM outbox_events WHERE id=?", String.class,
                            rs.getObject(4, UUID.class));
                    return new Delivery(
                            rs.getObject(1, UUID.class),
                            rs.getObject(2, UUID.class),
                            endpoint,
                            rs.getObject(4, UUID.class),
                            url,
                            traceparent,
                            rs.getInt(5),
                            rs.getString(6));
                },
                worker,
                limit);
    }

    void send(Delivery d) {
        var parent = d.traceparent() == null
                ? tracer.spanBuilder()
                : propagator.extract(Map.of("traceparent", d.traceparent()), Map::get);
        var span = parent.name("paysentinel.webhook.delivery")
                .tag("event.id", d.eventId().toString()).start();
        long start = System.nanoTime();
        Integer status = null;
        String error = null;
        Long retryAfter = null;
        try (var scope = tracer.withSpan(span)) {
            var endpoint = service.find(d.merchantId(), d.endpointId());
            if (!endpoint.status().equals("ACTIVE"))
                throw new IllegalArgumentException("Endpoint disabled");
            var destination = service.resolveDestination(d.url());
            String body = body(d.eventId());
            String timestamp = Long.toString(Instant.now().getEpochSecond());
            var request = new HttpPost(destination.uri());
            request.setConfig(RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.ofSeconds(3))
                    .setResponseTimeout(Timeout.ofSeconds(5)).build());
            request.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
            request.setHeader("X-PaySentinel-Event-Id", d.eventId().toString());
            request.setHeader("X-PaySentinel-Timestamp", timestamp);
            request.setHeader("X-PaySentinel-Signature",
                    WebhookService.signature(service.secret(d.endpointId()), timestamp, body));
            var traceHeaders = new HashMap<String, String>();
            propagator.inject(span.context(), traceHeaders, Map::put);
            if (traceHeaders.containsKey("traceparent"))
                request.setHeader("traceparent", traceHeaders.get("traceparent"));
            // A fresh client per attempt prevents a pooled connection from bypassing this
            // attempt's DNS validation. The resolver returns only the addresses just checked.
            DnsResolver pinned = pinnedResolver(destination);
            var manager = PoolingHttpClientConnectionManagerBuilder.create()
                    .setDnsResolver(pinned)
                    .setDefaultConnectionConfig(ConnectionConfig.custom()
                            .setConnectTimeout(Timeout.ofSeconds(3)).build())
                    .build();
            try (var http = HttpClients.custom().setConnectionManager(manager)
                    .disableRedirectHandling().disableAutomaticRetries().disableCookieManagement().build()) {
                var result = http.execute(request, response -> {
                    if (response.getEntity() != null)
                        try (var input = response.getEntity().getContent()) {
                            input.readNBytes(4097);
                        }
                    var retry = response.getFirstHeader("Retry-After");
                    return new String[] {Integer.toString(response.getCode()),
                            retry == null ? "" : retry.getValue()};
                });
                status = Integer.parseInt(result[0]);
                if (status == 429 && result[1].matches("[0-9]{1,5}"))
                    retryAfter = Math.min(300, Long.parseLong(result[1]));
            }
            if (status < 200 || status >= 300) error = "HTTP " + status;
        } catch (Exception e) {
            span.error(e);
            error = e.getClass().getSimpleName() + ": " + Objects.toString(e.getMessage(), "");
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
        }
        long elapsed = Math.max(0, (System.nanoTime() - start) / 1_000_000);
        span.tag("delivery.outcome", error == null ? "success" : "retry");
        try {
            finish(d, status, error, retryAfter, elapsed);
        } finally {
            span.end();
        }
    }

    static DnsResolver pinnedResolver(WebhookService.ResolvedDestination destination) {
        return new DnsResolver() {
            @Override public InetAddress[] resolve(String host) throws UnknownHostException {
                if (!host.equalsIgnoreCase(destination.uri().getHost()))
                    throw new UnknownHostException("Unexpected webhook host");
                return destination.addresses().clone();
            }

            @Override public String resolveCanonicalHostname(String host) throws UnknownHostException {
                if (!host.equalsIgnoreCase(destination.uri().getHost()))
                    throw new UnknownHostException("Unexpected webhook host");
                return host;
            }
        };
    }

    private String body(UUID eventId) throws Exception {
        var e =
                jdbc.queryForMap(
                        """
                        SELECT id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,
                         payload::text payload,correlation_id,created_at FROM outbox_events WHERE id=?
                        """,
                        eventId);
        var envelope = new LinkedHashMap<String, Object>();
        envelope.put("id", e.get("id"));
        envelope.put("merchantId", e.get("merchant_id"));
        envelope.put("aggregateType", e.get("aggregate_type"));
        envelope.put("aggregateId", e.get("aggregate_id"));
        envelope.put("aggregateVersion", e.get("aggregate_version"));
        envelope.put("eventType", e.get("event_type"));
        envelope.put("schemaVersion", e.get("schema_version"));
        envelope.put("payload", mapper.readTree((String) e.get("payload")));
        envelope.put("correlationId", e.get("correlation_id"));
        envelope.put("createdAt", e.get("created_at"));
        return mapper.writeValueAsString(envelope);
    }

    public void finish(Delivery d, Integer status, String error, Long retryAfter, long elapsedMs) {
        String state;
        if (status != null && status >= 200 && status < 300) state = "DELIVERED";
        else if (d.attempts() >= 8
                || status != null && status >= 400 && status < 500 && status != 429
                || error != null && error.contains("Endpoint disabled")) state = "DEAD_LETTERED";
        else state = "RETRY_SCHEDULED";
        long seconds =
                retryAfter == null
                        ? Math.min(300, 1L << Math.min(8, d.attempts()))
                                + ThreadLocalRandom.current().nextLong(1, 8)
                        : retryAfter;
        transactions.executeWithoutResult(
                tx -> {
                    int updated =
                            jdbc.update(
                                    """
                                    UPDATE webhook_deliveries SET status=?,next_attempt_at=now()+(? * interval '1 second'),
                                     lease_until=NULL,claimed_by=NULL,last_status=?,last_error=?,
                                     delivered_at=CASE WHEN ?='DELIVERED' THEN now() ELSE delivered_at END
                                    WHERE id=? AND claimed_by=? AND status='DELIVERING'
                                    """,
                                    state,
                                    seconds,
                                    status,
                                    trim(error),
                                    state,
                                    d.id(),
                                    worker);
                    if (updated == 1)
                        jdbc.update(
                                "INSERT INTO"
                                    + " webhook_delivery_attempts(id,delivery_id,attempt_number,http_status,error,duration_ms)"
                                    + " VALUES (?,?,?,?,?,?)",
                                UUID.randomUUID(),
                                d.id(),
                                d.attempts(),
                                status,
                                trim(error),
                                elapsedMs);
                });
    }

    @Transactional
    public Map<String, Object> replay(UUID merchant, UUID actor, UUID id) {
        int updated =
                jdbc.update(
                        """
                        UPDATE webhook_deliveries SET status='PENDING',attempts=0,next_attempt_at=now(),
                         lease_until=NULL,claimed_by=NULL,last_error=NULL
                        WHERE id=? AND merchant_id=? AND status='DEAD_LETTERED'
                        """,
                        id,
                        merchant);
        if (updated != 1)
            throw ApiException.conflict("Only dead-lettered tenant deliveries can be replayed");
        audit.record(merchant, actor, "webhook.delivery.replayed", id);
        return jdbc.queryForMap(
                "SELECT id,event_id,endpoint_id,status,attempts,next_attempt_at FROM"
                        + " webhook_deliveries WHERE id=?",
                id);
    }

    public OrderService.Page<Map<String, Object>> list(UUID merchant, int limit, int offset) {
        OrderService.validatePage(limit, offset);
        var rows =
                jdbc.queryForList(
                        "SELECT"
                            + " id,event_id,endpoint_id,status,attempts,next_attempt_at,last_status,last_error,created_at,delivered_at"
                            + " FROM webhook_deliveries WHERE merchant_id=? ORDER BY created_at"
                            + " DESC,id LIMIT ? OFFSET ?",
                        merchant,
                        limit,
                        offset);
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM webhook_deliveries WHERE merchant_id=?",
                        Long.class,
                        merchant);
        return new OrderService.Page<>(rows, total, limit, offset);
    }

    public List<Map<String, Object>> attempts(UUID merchant, UUID id) {
        if (jdbc.queryForObject(
                        "SELECT count(*) FROM webhook_deliveries WHERE id=? AND merchant_id=?",
                        Integer.class,
                        id,
                        merchant)
                == 0) throw ApiException.missing();
        return jdbc.queryForList(
                "SELECT attempt_number,http_status,error,attempted_at,duration_ms FROM"
                        + " webhook_delivery_attempts WHERE delivery_id=? ORDER BY attempt_number",
                id);
    }

    private String trim(String value) {
        return value == null ? null : value.substring(0, Math.min(500, value.length()));
    }
}
