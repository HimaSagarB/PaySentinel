package io.paysentinel.platform;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class LabControllerTest {
    @TempDir Path root;

    @Test
    void servesOnlyNamedReportsAndDoesNotLaunchWhenExecutionIsDisabled() throws Exception {
        Path reports = root.resolve("experiments/reports");
        Files.createDirectories(reports);
        Files.writeString(reports.resolve("run-123.json"),
                "{\"scenario\":\"duplicate_payment_storm\",\"status\":\"PASS\",\"startedAt\":\"2026-12-09T00:00:00Z\"}");
        Files.writeString(reports.resolve("run-123.md"), "# Passed\n");
        var controller = new LabController(root.toString(), "experiments/reports", false,
                new ObjectMapper());

        assertThat(controller.reports()).hasSize(1);
        assertThat(controller.report("run-123").get("status")).isEqualTo("PASS");
        assertThat(controller.markdown("run-123").getBody()).contains("Passed");
        assertThatThrownBy(() -> controller.report(".."))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> controller.run(new LabController.RunRequest(
                "duplicate_payment_storm", 7, 1, 120, 100000, "ALPHA", 64, 400, "STATIC")))
                .isInstanceOf(ApiException.class).hasMessageContaining("disabled");
        assertThat(controller.configuration().get("executionEnabled")).isEqualTo(false);
    }
}
