package io.paysentinel.platform;

import io.paysentinel.identity.MerchantPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** Optional synthesis of explicitly shared, synthetic dashboard aggregates only. */
@RestController
@RequestMapping("/api/v1/money/demo")
public class MoneyDemoController {
    private final LlmAssistant llm;

    public MoneyDemoController(LlmAssistant llm) { this.llm = llm; }

    public record CategoryTotal(
            @NotNull @Pattern(regexp = "Food|Shopping|Travel|Bills|Groceries") String category,
            @Min(0) @Max(10000000) long current,
            @Min(0) @Max(10000000) long previous) {}
    public record ExplainRequest(
            boolean consent,
            @Min(1) @Max(10000000) long budget,
            @NotNull @Size(min = 1, max = 5) List<@Valid CategoryTotal> categories,
            @NotNull @Pattern(regexp = "en|hi|kn") String language) {}

    @PostMapping("/explain")
    public LlmAssistant.Answer explain(@AuthenticationPrincipal MerchantPrincipal principal,
                                       @Valid @RequestBody ExplainRequest request) {
        if (principal == null || principal.apiKey() || !request.consent()) throw ApiException.missing();
        var seen = new HashSet<String>();
        for (var c : request.categories()) {
            if (c == null || !seen.add(c.category())) throw ApiException.conflict("Duplicate or missing category");
        }
        var evidence = List.of(
                new LlmAssistant.Evidence("budget", "SYNTHETIC_MONTHLY_BUDGET", request.budget()),
                new LlmAssistant.Evidence("categories", "SYNTHETIC_CATEGORY_TOTALS_IN_RUPEES", request.categories()));
        return llm.ask("Explain the synthetic spending comparison and budget using only the provided totals. "
                + "Amounts are in rupees. State that these are demo figures. Do not recommend financial products "
                + "or moving money. Use EXPLAIN as recommendation.", "", evidence, request.language());
    }
}
