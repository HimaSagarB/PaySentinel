package io.paysentinel.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.paysentinel.identity.MerchantPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EcosystemTest {
    final ObjectMapper mapper = new ObjectMapper();

    @Test
    void normalizeLanguageSupportsEnglishHindiKannadaOnly() {
        assertThat(LlmAssistant.normalizeLanguage(null)).isEqualTo("en");
        assertThat(LlmAssistant.normalizeLanguage("hi")).isEqualTo("hi");
        assertThat(LlmAssistant.normalizeLanguage("Kannada")).isEqualTo("kn");
        assertThat(LlmAssistant.normalizeLanguage("fr")).isEqualTo("en");
    }

    @Test
    void llmPassesKannadaAndHindiInstructionsAndPreservesAsciiValidation() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new ArrayList<String>();
        String knJson = "{\"summary\":\"ಇದು ಪರೀಕ್ಷಾ ಪಾವತಿಯಾಗಿದೆ.\",\"findings\":[{\"text\":\"ಪಾವತಿ ವಿಫಲವಾಗಿದೆ.\",\"evidenceIds\":[\"payment\"]}],\"questions\":[\"ಬ್ಯಾಂಕ್ ಸಂದೇಶ ಬಂದಿದೆಯೇ?\"],\"recommendation\":\"EXPLAIN\"}";
        server.createContext("/v1/chat/completions", ex -> {
            requests.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            var bytes = mapper.writeValueAsBytes(Map.of("choices", List.of(Map.of("message", Map.of("content", knJson)))));
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        try {
            var ai = new LlmAssistant(mapper, "test-key", "test-model", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            var res = ai.ask("Explain", "Status?", List.of(new LlmAssistant.Evidence("payment", "PAYMENT", Map.of("state", "FAILED"))), "kn");
            assertThat(res.summary()).contains("ಪರೀಕ್ಷಾ");
            assertThat(res.recommendation()).isEqualTo("EXPLAIN");
            assertThat(res.findings().getFirst().evidenceIds()).containsExactly("payment");
            assertThat(requests.getFirst()).contains("Kannada script");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void netYieldReportRanksFallbackSegmentsWithoutCrashing() {
        var intel = new Intelligence(mapper);
        assertThat(intel.ready()).isTrue();
        for (var seg : Intelligence.SEGMENTS) {
            var report = intel.mixYieldReport(seg, 0.50);
            assertThat(report.get("simulated")).isEqualTo(true);
            assertThat(report.get("calibrated")).isEqualTo(false);
            @SuppressWarnings("unchecked")
            var estimates = (List<Intelligence.YieldEstimate>) report.get("estimates");
            assertThat(estimates).hasSize(3);
        }
        assertThat(Intelligence.segment("EDTECH").id()).isEqualTo("EDTECH");
        assertThat(Intelligence.segment("UNKNOWN").id()).isEqualTo("D2C_HIGH_AOV");
    }

    @Test
    void shieldRejectsApiKeysBeforeQueryingDatabase() {
        var db = mock(JdbcTemplate.class);
        var llm = mock(LlmAssistant.class);
        var audit = mock(Audit.class);
        var controller = new WeeklyShieldController(db, new Intelligence(mapper), llm, mapper, audit);
        var apiKeyUser = new MerchantPrincipal(UUID.randomUUID(), UUID.randomUUID(), Set.of("MERCHANT"), true);
        assertThatThrownBy(() -> controller.weekly(apiKeyUser)).isInstanceOf(ApiException.class);
        verifyNoInteractions(db, llm, audit);
    }

    @Test
    void packetEndpointRejectsMerchantRoleBeforeReadingCase() {
        var db = mock(JdbcTemplate.class);
        var llm = mock(LlmAssistant.class);
        var audit = mock(Audit.class);
        var controller = new InvestigationController(db, llm, mapper, audit);
        var merchant = new MerchantPrincipal(UUID.randomUUID(), UUID.randomUUID(), Set.of("MERCHANT"), false);
        assertThatThrownBy(() -> controller.packet(merchant, UUID.randomUUID())).isInstanceOf(ApiException.class);
        verifyNoInteractions(db, llm, audit);
    }
}
