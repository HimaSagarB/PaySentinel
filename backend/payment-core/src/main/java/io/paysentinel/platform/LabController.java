package io.paysentinel.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/v1/engineering/lab")
public class LabController {
    private static final Set<String> SCENARIOS = Set.of(
            "duplicate_payment_storm", "lost_provider_response", "provider_outage",
            "crash_after_financial_commit", "duplicate_event_delivery", "concurrent_refunds",
            "redis_outage", "kafka_outage", "settlement_discrepancy", "concurrent_settlements",
            "multiple_recovery_workers", "mixed_workload", "differential_reference",
            "merchant_endpoint_outage", "webhook_signature_modification", "out_of_order_callbacks",
            "network_latency_and_interruption");

    private final Path root;
    private final Path reports;
    private final boolean executionEnabled;
    private final ObjectMapper mapper;
    private volatile Process active;
    private volatile String activeId;
    private volatile Instant activeStarted;

    public LabController(
            @Value("${app.lab.repo-root:.}") String root,
            @Value("${app.lab.report-directory:experiments/reports}") String reportDirectory,
            @Value("${app.lab.execution-enabled:false}") boolean executionEnabled,
            ObjectMapper mapper) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.reports = Path.of(reportDirectory).isAbsolute()
                ? Path.of(reportDirectory).normalize()
                : this.root.resolve(reportDirectory).normalize();
        this.executionEnabled = executionEnabled;
        this.mapper = mapper;
    }

    public record RunRequest(@NotBlank String scenario, @Min(0) @Max(Integer.MAX_VALUE) int seed,
                             @Min(1) @Max(1000) int count, @Min(60) @Max(900) int timeoutSeconds,
                             @Min(20000) @Max(100000000) long amountPaise,
                             @NotBlank @Pattern(regexp = "ALPHA|BETA|GAMMA") String provider,
                             @Min(1) @Max(64) int concurrency,
                             @Min(200) @Max(2000) int faultDurationMs,
                             @NotBlank @Pattern(regexp = "STATIC|ROUND_ROBIN|HEALTH_AWARE") String routingStrategy) {}

    @GetMapping("/configuration")
    public Map<String, Object> configuration() {
        return Map.of("scenarios", SCENARIOS.stream().sorted().toList(),
                "executionEnabled", executionEnabled);
    }

    @GetMapping("/runs/active")
    public Map<String, Object> active() {
        Process process = active;
        if (process == null) return Map.of("running", false);
        return Map.of("running", process.isAlive(), "id", activeId,
                "startedAt", activeStarted.toString(),
                "exitCode", process.isAlive() ? -1 : process.exitValue());
    }

    @PostMapping("/runs")
    public synchronized Map<String, Object> run(@Valid @RequestBody RunRequest request) throws IOException {
        if (!executionEnabled) throw ApiException.conflict("Lab execution is disabled on this server");
        if (!SCENARIOS.contains(request.scenario()))
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "SCENARIO", "Unknown laboratory scenario");
        if ((request.scenario().equals("duplicate_payment_storm")
                && !request.routingStrategy().equals("STATIC"))
                || (request.scenario().equals("network_latency_and_interruption")
                    && (!request.provider().equals("ALPHA") || !request.routingStrategy().equals("STATIC"))))
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "CONFIGURATION", "Scenario and routing configuration conflict");
        if (!Set.of("duplicate_payment_storm", "mixed_workload", "network_latency_and_interruption")
                .contains(request.scenario())
                && (request.amountPaise() != 100000 || !request.provider().equals("ALPHA")
                    || request.concurrency() != 64 || request.faultDurationMs() != 400
                    || !request.routingStrategy().equals("STATIC")))
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "CONFIGURATION", "Scenario uses its fixed fault configuration");
        if (active != null && active.isAlive()) throw ApiException.conflict("A laboratory experiment is already running");
        if (!Files.isRegularFile(root.resolve("experiments/lab.py")))
            throw ApiException.conflict("Local laboratory runner is unavailable");
        Files.createDirectories(reports);
        String id = UUID.randomUUID().toString();
        Path log = reports.resolve("launch-" + id + ".log");
        Process process = new ProcessBuilder("python3", "experiments/lab.py", "--scenario",
                request.scenario(), "--seed", Integer.toString(request.seed()), "--count",
                Integer.toString(request.count()), "--amount-paise", Long.toString(request.amountPaise()),
                "--provider", request.provider(), "--concurrency", Integer.toString(request.concurrency()),
                "--fault-duration-ms", Integer.toString(request.faultDurationMs()),
                "--routing-strategy", request.routingStrategy(), "--output", reports.toString())
                .directory(root.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        active = process;
        activeId = id;
        activeStarted = Instant.now();
        Thread.startVirtualThread(() -> {
            try {
                if (!process.waitFor(request.timeoutSeconds(), TimeUnit.SECONDS)) {
                    new ProcessBuilder("kill", "-INT", Long.toString(process.pid())).start().waitFor();
                    if (!process.waitFor(180, TimeUnit.SECONDS)) process.destroyForcibly();
                }
            } catch (InterruptedException | IOException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        return Map.of("id", id, "running", true, "startedAt", activeStarted.toString());
    }

    @GetMapping("/reports")
    public List<Map<String, Object>> reports() throws IOException {
        if (!Files.isDirectory(reports)) return List.of();
        try (var files = Files.list(reports)) {
            return files.filter(path -> path.getFileName().toString().matches("[A-Za-z0-9_-]+\\.json"))
                    .sorted(Comparator.comparing(Path::getFileName).reversed()).limit(100)
                    .map(this::summary).toList();
        }
    }

    @GetMapping("/reports/{id}")
    public Map<?, ?> report(@PathVariable String id) throws IOException {
        return mapper.readValue(reportPath(id, ".json").toFile(), Map.class);
    }

    @GetMapping(value = "/reports/{id}.md", produces = "text/markdown")
    public ResponseEntity<String> markdown(@PathVariable String id) throws IOException {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/markdown"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=lab-report.md")
                .body(Files.readString(reportPath(id, ".md")));
    }

    private Path reportPath(String id, String extension) throws IOException {
        if (!id.matches("[A-Za-z0-9_-]{1,120}")) throw ApiException.missing();
        Path path = reports.resolve(id + extension).normalize();
        if (!Files.isRegularFile(path) || !path.toRealPath().startsWith(reports.toRealPath()))
            throw ApiException.missing();
        return path;
    }

    private Map<String, Object> summary(Path path) {
        try {
            Map<?, ?> item = mapper.readValue(path.toFile(), Map.class);
            return Map.of("id", path.getFileName().toString().replaceFirst("\\.json$", ""),
                    "scenario", Objects.toString(item.get("scenario"), "suite"),
                    "status", Objects.toString(item.get("status"), "INDEX"),
                    "startedAt", Objects.toString(item.get("startedAt"), ""));
        } catch (IOException ignored) {
            return Map.of("id", path.getFileName().toString(), "scenario", "unreadable",
                    "status", "ERROR", "startedAt", "");
        }
    }
}
