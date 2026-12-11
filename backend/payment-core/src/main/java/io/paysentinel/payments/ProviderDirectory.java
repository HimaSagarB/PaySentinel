package io.paysentinel.payments;

import io.github.resilience4j.bulkhead.*;
import io.github.resilience4j.circuitbreaker.*;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

@Component
public class ProviderDirectory {
    private final Map<String, RestClient> clients = new HashMap<>();
    private final Map<String, CircuitBreaker> circuits = new HashMap<>();
    private final Map<String, Bulkhead> bulkheads = new HashMap<>();
    private final JdbcTemplate jdbc;
    private final MeterRegistry meters;
    private final ObservationRegistry observations;

    public ProviderDirectory(
            JdbcTemplate jdbc,
            MeterRegistry meters,
            ObservationRegistry observations,
            @Value("${app.provider.url:http://127.0.0.1:8081}") String alpha,
            @Value("${app.provider.beta-url:http://127.0.0.1:8082}") String beta,
            @Value("${app.provider.gamma-url:http://127.0.0.1:8083}") String gamma,
            @Value("${app.provider.token:local-provider-service-token-change-before-deploy}")
                    String token) {
        this.jdbc = jdbc;
        this.meters = meters;
        this.observations = observations;
        Map<String, String> urls = Map.of("ALPHA", alpha, "BETA", beta, "GAMMA", gamma);
        for (var entry : urls.entrySet()) {
            var factory =
                    new JdkClientHttpRequestFactory(
                            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
            factory.setReadTimeout(Duration.ofSeconds(5));
            clients.put(
                    entry.getKey(),
                    RestClient.builder()
                            .baseUrl(entry.getValue())
                            .requestFactory(factory)
                            .observationRegistry(observations)
                            .defaultHeader("X-Provider-Token", token)
                            .build());
            var config =
                    CircuitBreakerConfig.custom()
                            .slidingWindowSize(20)
                            .minimumNumberOfCalls(5)
                            .failureRateThreshold(50)
                            .slowCallRateThreshold(50)
                            .slowCallDurationThreshold(Duration.ofSeconds(2))
                            .waitDurationInOpenState(Duration.ofSeconds(10))
                            .automaticTransitionFromOpenToHalfOpenEnabled(true)
                            .permittedNumberOfCallsInHalfOpenState(2)
                            .recordException(e -> !(e instanceof HttpClientErrorException))
                            .build();
            var circuit = CircuitBreaker.of(entry.getKey(), config);
            circuit.getEventPublisher()
                    .onStateTransition(
                            event ->
                                    jdbc.update(
                                            "INSERT INTO"
                                                + " provider_circuit_events(id,provider_code,from_state,to_state,reason)"
                                                + " VALUES (?,?,?,?,?)",
                                            UUID.randomUUID(),
                                            entry.getKey(),
                                            event.getStateTransition().getFromState().name(),
                                            event.getStateTransition().getToState().name(),
                                            event.toString()));
            circuits.put(entry.getKey(), circuit);
            bulkheads.put(
                    entry.getKey(),
                    Bulkhead.of(
                            entry.getKey(),
                            BulkheadConfig.custom()
                                    .maxConcurrentCalls(16)
                                    .maxWaitDuration(Duration.ZERO)
                                    .build()));
        }
    }

    public RestClient client(String code) {
        RestClient client = clients.get(code);
        if (client == null) throw new IllegalArgumentException("Unknown provider " + code);
        return client;
    }

    public boolean available(String code) {
        return circuits.get(code).getState() != CircuitBreaker.State.OPEN;
    }

    public String circuitState(String code) {
        return circuits.get(code).getState().name();
    }

    public <T> T call(String code, String operation, Supplier<T> action) {
        long start = System.nanoTime();
        String outcome = "SUCCESS";
        try {
            T result = Observation.createNotStarted("paysentinel.provider.operation", observations)
                    .lowCardinalityKeyValue("provider", code)
                    .lowCardinalityKeyValue("operation", operation)
                    .observe(() -> Bulkhead.decorateSupplier(
                            bulkheads.get(code),
                            CircuitBreaker.decorateSupplier(circuits.get(code), action)).get());
            return result;
        } catch (HttpClientErrorException ex) {
            outcome = "CUSTOMER_DECLINE";
            throw ex;
        } catch (RuntimeException ex) {
            outcome = "INFRA_FAILURE";
            throw ex;
        } finally {
            long millis = Math.max(0, (System.nanoTime() - start) / 1_000_000);
            Timer.builder("paysentinel.provider.duration")
                    .tag("provider", code).tag("operation", operation).tag("outcome", outcome)
                    .publishPercentileHistogram().register(meters).record(Duration.ofNanos(System.nanoTime() - start));
            jdbc.update(
                    "INSERT INTO"
                        + " provider_health_samples(id,provider_code,operation,outcome,latency_ms)"
                        + " VALUES (?,?,?,?,?)",
                    UUID.randomUUID(),
                    code,
                    operation,
                    outcome,
                    (int) Math.min(Integer.MAX_VALUE, millis));
        }
    }

    public boolean healthy(String code) {
        try {
            var response = client(code).get().uri("/provider/v1/health").retrieve().body(Map.class);
            return response != null && Boolean.TRUE.equals(response.get("available"));
        } catch (Exception ignored) {
            return false;
        }
    }

    public Set<String> codes() {
        return Set.copyOf(clients.keySet());
    }
}
