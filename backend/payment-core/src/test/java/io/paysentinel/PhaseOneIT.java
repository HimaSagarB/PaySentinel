package io.paysentinel;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;

import io.paysentinelprovider.ProviderApplication;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.*;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;

import java.util.*;
import java.util.concurrent.*;

@Testcontainers
@org.springframework.test.annotation.DirtiesContext
@SpringBootTest
@AutoConfigureMockMvc
class PhaseOneIT {
    static final String PROVIDER_TOKEN = "isolated-provider-test-token-at-least-32-characters";

    @Container
    static PostgreSQLContainer<?> gateway =
            new PostgreSQLContainer<>("postgres:17.7-alpine")
                    .withDatabaseName("gateway_test")
                    .withUsername("gateway_owner")
                    .withPassword("gateway-test-owner")
                    .withInitScript("test-runtime.sql");

    @Container
    static PostgreSQLContainer<?> providerDb =
            new PostgreSQLContainer<>("postgres:17.7-alpine")
                    .withDatabaseName("provider_test")
                    .withUsername("provider_owner")
                    .withPassword("provider-test-owner");

    @Container
    static PostgreSQLContainer<?> betaDb =
            new PostgreSQLContainer<>("postgres:17.7-alpine")
                    .withDatabaseName("beta_test")
                    .withUsername("beta_owner")
                    .withPassword("beta-test-owner");

    @Container
    static PostgreSQLContainer<?> gammaDb =
            new PostgreSQLContainer<>("postgres:17.7-alpine")
                    .withDatabaseName("gamma_test")
                    .withUsername("gamma_owner")
                    .withPassword("gamma-test-owner");

    @Container
    static GenericContainer<?> redis =
            new GenericContainer<>(DockerImageName.parse("redis:7.4.12-alpine"))
                    .withExposedPorts(6379);

    static ConfigurableApplicationContext provider;
    static ConfigurableApplicationContext beta;
    static ConfigurableApplicationContext gamma;
    static int providerPort;
    static int betaPort;
    static int gammaPort;
    static com.sun.net.httpserver.HttpServer llmStub;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        try {
            llmStub=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
            llmStub.createContext("/chat/completions",exchange -> {
                var m=new ObjectMapper();
                var body=m.readTree(exchange.getRequestBody());
                var user=m.readTree(body.path("messages").path(1).path("content").asText());
                String id=user.path("evidence").path(0).path("id").asText();
                String content=m.writeValueAsString(Map.of("summary","Synthetic test review.","findings",List.of(Map.of("text","Review the supplied snapshot.","evidenceIds",List.of(id))),"questions",List.of("Is a receipt available?"),"recommendation","REQUEST_INFORMATION"));
                byte[] response=m.writeValueAsBytes(Map.of("choices",List.of(Map.of("message",Map.of("content",content)))));
                exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();
            });
            llmStub.start();
        } catch(java.io.IOException e) { throw new IllegalStateException(e); }
        r.add("app.llm.api-key",()->"synthetic-test-key");
        r.add("app.llm.model",()->"stub-model");
        r.add("app.llm.base-url",()->"http://127.0.0.1:"+llmStub.getAddress().getPort());
        provider = startProvider(0);
        providerPort = ((ServletWebServerApplicationContext) provider).getWebServer().getPort();
        beta = startProvider(0, betaDb, "BETA");
        gamma = startProvider(0, gammaDb, "GAMMA");
        betaPort = ((ServletWebServerApplicationContext) beta).getWebServer().getPort();
        gammaPort = ((ServletWebServerApplicationContext) gamma).getWebServer().getPort();
        r.add("spring.datasource.url", gateway::getJdbcUrl);
        r.add("spring.datasource.username", () -> "paysentinel_app");
        r.add("spring.datasource.password", () -> "isolated-test-app");
        r.add("spring.flyway.url", gateway::getJdbcUrl);
        r.add("spring.flyway.user", gateway::getUsername);
        r.add("spring.flyway.password", gateway::getPassword);
        r.add("app.provider.url", () -> "http://127.0.0.1:" + providerPort);
        r.add("app.provider.beta-url", () -> "http://127.0.0.1:" + betaPort);
        r.add("app.provider.gamma-url", () -> "http://127.0.0.1:" + gammaPort);
        r.add("app.provider.token", () -> PROVIDER_TOKEN);
        r.add("spring.data.redis.host", redis::getHost);
        r.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        r.add("app.risk.enabled", () -> "true");
        r.add("app.metrics.scrape-token", () -> "isolated-metrics-test-token");
    }

    static ConfigurableApplicationContext startProvider(int port) {
        return startProvider(port, providerDb, "ALPHA");
    }

    static ConfigurableApplicationContext startProvider(
            int port, PostgreSQLContainer<?> database, String name) {
        return new SpringApplicationBuilder(ProviderApplication.class)
                .run(
                        "--spring.config.name=provider",
                        "--server.port=" + port,
                        "--spring.datasource.url=" + database.getJdbcUrl(),
                        "--spring.datasource.username=" + database.getUsername(),
                        "--spring.datasource.password=" + database.getPassword(),
                        "--spring.flyway.locations=classpath:provider-migrations",
                        "--provider.name=" + name,
                        "--provider.token=" + PROVIDER_TOKEN);
    }

    @AfterAll
    static void shutdown() {
        if (llmStub != null) llmStub.stop(0);
        if (provider != null) provider.close();
        if (beta != null) beta.close();
        if (gamma != null) gamma.close();
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired io.paysentinel.platform.IntelligenceController intelligence;

    @Test
    void assistantScopesCheckoutAndPersistsFinanceDraftWithoutChangingPayment() throws Exception {
        var browser=merchant();
        var merchant=merchantId(browser);
        String token=checkout(browser,createOrder(browser));
        var payment=json(pay(token,"upi_success")).get("id").asText();
        String path="/api/v1/checkout/payments/"+payment+"/assistant";
        mvc.perform(post(path).header("X-Checkout-Token",token).contentType("application/json")
                .content("{\"question\":\"What happened?\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.model").value("stub-model"));
        String foreignToken=checkout(browser,createOrder(browser));
        mvc.perform(post(path).header("X-Checkout-Token",foreignToken).contentType("application/json")
                .content("{\"question\":\"What happened?\"}")).andExpect(status().isNotFound());
        refundFlow.create(merchant,UUID.fromString(payment),50_000,"success",UUID.randomUUID().toString());
        intelligence.project();
        var caseId=jdbc.queryForObject("SELECT id FROM intelligence_cases WHERE merchant_id=?",UUID.class,merchant);
        String reviewPath="/api/v1/operations/intelligence/"+caseId+"/investigation";
        assertThat(browser.call("POST",reviewPath,"{}",Map.of()).getResponse().getStatus()).isEqualTo(403);
        UUID user=UUID.fromString(json(browser.call("GET","/api/v1/auth/me",null,Map.of())).get("userId").asText());
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES (?,'FINANCE')",user);
        var result=browser.call("POST",reviewPath,"{\"explanation\":\"Customer returned an accessory.\"}",Map.of());
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(result).get("model").asText()).isEqualTo("stub-model");
        assertThat(json(browser.call("GET",reviewPath,null,Map.of())).path("result").path("summary").asText()).isEqualTo("Synthetic test review.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intelligence_investigations WHERE case_id=?",Integer.class,caseId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT state FROM intelligence_cases WHERE id=?",String.class,caseId)).isEqualTo("OPEN");
        assertThat(paymentStore.find(UUID.fromString(payment),merchant).state()).isEqualTo("CAPTURED");
    }

    @Test
    void committedCaptureAndRefundProduceOneCaseAcrossRepeatedProjection() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        UUID payment = UUID.fromString(
                json(pay(checkout(browser, createOrder(browser)), "upi_success")).get("id").asText());
        assertThat(refundFlow.create(merchant, payment, 50_000, "success",
                UUID.randomUUID().toString()).status()).isEqualTo("SUCCEEDED");
        intelligence.project();
        intelligence.project();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM intelligence_events WHERE merchant_id=?",
                Integer.class, merchant)).isEqualTo(2);
        assertThat(jdbc.queryForList(
                "SELECT refunds FROM intelligence_cases WHERE merchant_id=? AND state='OPEN' AND model='PS-1'",
                Double.class, merchant)).containsExactly(0.5);
    }
    @Autowired io.paysentinel.identity.AuthRetention authRetention;

    @Autowired io.paysentinel.payments.PaymentStore paymentStore;
    @Autowired io.paysentinel.lifecycle.RefundFlow refundFlow;
    @Autowired io.paysentinel.lifecycle.RemittanceFlow remittanceFlow;
    @Autowired io.paysentinel.lifecycle.SettlementFlow settlementFlow;
    @Autowired io.paysentinel.lifecycle.SettlementSchedules settlementSchedules;
    @Autowired io.paysentinel.lifecycle.FinancialSql financialSql;
    @Autowired io.paysentinel.lifecycle.ReconciliationFlow reconciliationFlow;
    @Autowired io.paysentinel.lifecycle.ReconciliationStore reconciliationStore;
    @Autowired io.paysentinel.reliability.RecoveryStore recoveryStore;
    @Autowired io.paysentinel.reliability.RecoveryWorker recoveryWorker;
    @Autowired io.paysentinel.payments.ProviderRouter router;
    @Autowired io.paysentinel.payments.RiskService risk;
    @Autowired io.micrometer.tracing.Tracer tracer;
    @Autowired io.paysentinel.platform.Audit audit;

    UUID merchantId(Browser browser) throws Exception {
        return UUID.fromString(
                json(browser.call("GET", "/api/v1/auth/me", null, Map.of()))
                        .get("merchantId")
                        .asText());
    }

    JdbcTemplate providerJdbc() {
        return new JdbcTemplate(
                new DriverManagerDataSource(
                        providerDb.getJdbcUrl(),
                        providerDb.getUsername(),
                        providerDb.getPassword()));
    }

    JsonNode json(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    String orderBody(String reference) {
        return "{\"merchantReference\":\""
                + reference
                + "\",\"amountPaise\":100000,\"currency\":\"INR\",\"description\":\"Synthetic"
                + " purchase\",\"metadata\":{},\"expiresInSeconds\":3600}";
    }

    String createOrder(Browser b) throws Exception {
        return json(b.call(
                        "POST",
                        "/api/v1/orders",
                        orderBody(UUID.randomUUID().toString()),
                        Map.of("Idempotency-Key", UUID.randomUUID().toString())))
                .get("id")
                .asText();
    }

    String checkout(Browser b, String order) throws Exception {
        String url =
                json(b.call(
                                "POST",
                                "/api/v1/orders/" + order + "/checkout-sessions",
                                "{}",
                                Map.of()))
                        .get("checkoutUrl")
                        .asText();
        return url.substring(url.indexOf("#token=") + 7);
    }

    MvcResult pay(String token, String instrument) throws Exception {
        return mvc.perform(
                        post("/api/v1/checkout/payments")
                                .header("X-Checkout-Token", token)
                                .header(
                                        "Idempotency-Key",
                                        UUID.nameUUIDFromBytes(
                                                        (token + ":" + instrument)
                                                                .getBytes(
                                                                        java.nio.charset
                                                                                .StandardCharsets
                                                                                .UTF_8))
                                                .toString())
                                .contentType("application/json")
                                .content(
                                        "{\"method\":\""
                                                + (instrument.startsWith("upi") ? "UPI" : "CARD")
                                                + "\",\"instrument\":\""
                                                + instrument
                                                + "\"}"))
                .andReturn();
    }

    Browser merchant() throws Exception {
        var b = new Browser();
        String email = UUID.randomUUID() + "@synthetic.test";
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/auth/register",
                                        "{\"email\":\""
                                                + email
                                                + "\",\"password\":\"SyntheticPass!123\",\"businessName\":\"Synthetic"
                                                + " Store\"}",
                                        Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(201);
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/auth/login",
                                        "{\"email\":\""
                                                + email
                                                + "\",\"password\":\"SyntheticPass!123\"}",
                                        Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(200);
        return b;
    }

    class Browser {
        final Map<String, MockCookie> cookies = new HashMap<>();

        void accept(MvcResult r) {
            for (String header : r.getResponse().getHeaders("Set-Cookie")) {
                var cookie = MockCookie.parse(header);
                if (cookie.getMaxAge() == 0) cookies.remove(cookie.getName());
                else cookies.put(cookie.getName(), cookie);
            }
        }

        MvcResult call(String method, String path, String body, Map<String, String> headers)
                throws Exception {
            var csrfRequest = get("/api/v1/auth/csrf");
            if (!cookies.isEmpty()) csrfRequest.cookie(cookies.values().toArray(MockCookie[]::new));
            var csrf = mvc.perform(csrfRequest).andReturn();
            accept(csrf);
            var request =
                    request(org.springframework.http.HttpMethod.valueOf(method), path)
                            .cookie(cookies.values().toArray(MockCookie[]::new));
            if (!method.equals("GET"))
                request.header(
                        json(csrf).get("headerName").asText(), json(csrf).get("token").asText());
            headers.forEach(request::header);
            if (body != null) request.contentType("application/json").content(body);
            var result = mvc.perform(request).andReturn();
            accept(result);
            return result;
        }
    }

    @Test
    void csrfAndAuthenticationAreEnforced() throws Exception {
        mvc.perform(
                        post("/api/v1/auth/login")
                                .contentType("application/json")
                                .content("{\"email\":\"a@b.test\",\"password\":\"incorrect\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
        var b = new Browser();
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/auth/login",
                                        "{\"email\":\"missing@synthetic.test\",\"password\":\"incorrect\"}",
                                        Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(401);
    }

    @Test
    void sessionsAreHashedExpireRotateAndRevoke() throws Exception {
        var b = merchant();
        String access = b.cookies.get("PS_ACCESS").getValue();
        var oldRefresh = b.cookies.get("PS_REFRESH");
        assertThat(b.cookies.get("PS_ACCESS").isHttpOnly()).isTrue();
        assertThat(b.cookies.get("PS_ACCESS").getSameSite()).isEqualTo("Strict");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM auth_sessions WHERE access_hash=? OR"
                                        + " refresh_hash=?",
                                Integer.class,
                                access,
                                oldRefresh.getValue()))
                .isZero();
        jdbc.update(
                "UPDATE auth_sessions SET access_expires_at=now()-interval '1 second' WHERE"
                        + " access_hash=?",
                io.paysentinel.identity.Secrets.hash(access));
        assertThat(b.call("GET", "/api/v1/auth/me", null, Map.of()).getResponse().getStatus())
                .isEqualTo(401);
        assertThat(b.call("POST", "/api/v1/auth/refresh", "{}", Map.of()).getResponse().getStatus())
                .isEqualTo(204);
        assertThat(b.cookies.get("PS_REFRESH").getValue()).isNotEqualTo(oldRefresh.getValue());
        assertThat(b.call("GET", "/api/v1/auth/me", null, Map.of()).getResponse().getStatus())
                .isEqualTo(200);
        var currentRefresh = b.cookies.put("PS_REFRESH", oldRefresh);
        assertThat(b.call("POST", "/api/v1/auth/refresh", "{}", Map.of()).getResponse().getStatus())
                .isEqualTo(401);
        b.cookies.put("PS_REFRESH", currentRefresh);
        assertThat(b.call("POST", "/api/v1/auth/logout", "{}", Map.of()).getResponse().getStatus())
                .isEqualTo(204);
        assertThat(b.call("GET", "/api/v1/auth/me", null, Map.of()).getResponse().getStatus())
                .isEqualTo(401);
    }

    @Test
    void keysAreShownOnceRotateRevokeAndCannotManageCredentials() throws Exception {
        var b = merchant();
        var issued =
                json(
                        b.call(
                                "POST",
                                "/api/v1/merchants/api-keys",
                                "{\"name\":\"Integration test\"}",
                                Map.of()));
        String secret = issued.get("secret").asText(), id = issued.get("id").asText();
        mvc.perform(get("/api/v1/orders").header("Authorization", "Bearer " + secret))
                .andExpect(status().isOk());
        mvc.perform(
                        post("/api/v1/merchants/api-keys")
                                .header("Authorization", "Bearer " + secret)
                                .contentType("application/json")
                                .content("{\"name\":\"Forbidden\"}"))
                .andExpect(status().isForbidden());
        assertThat(
                        b.call("GET", "/api/v1/merchants/api-keys", null, Map.of())
                                .getResponse()
                                .getContentAsString())
                .doesNotContain(secret)
                .doesNotContain("key_hash");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT key_hash FROM merchant_api_keys WHERE id=?",
                                String.class,
                                UUID.fromString(id)))
                .isNotEqualTo(secret)
                .hasSize(64);
        var rotated =
                json(
                        b.call(
                                "POST",
                                "/api/v1/merchants/api-keys/" + id + "/rotate",
                                "{}",
                                Map.of()));
        mvc.perform(get("/api/v1/orders").header("Authorization", "Bearer " + secret))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        post("/api/v1/orders")
                                .header("Authorization", "Bearer " + rotated.get("secret").asText())
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType("application/json")
                                .content(orderBody("api-key-order")))
                .andExpect(status().isCreated());
        b.call(
                "DELETE",
                "/api/v1/merchants/api-keys/" + rotated.get("id").asText(),
                null,
                Map.of());
        mvc.perform(
                        get("/api/v1/orders")
                                .header(
                                        "Authorization",
                                        "Bearer " + rotated.get("secret").asText()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tenantsCannotReadPayOrRevokeEachOthersResources() throws Exception {
        var a = merchant();
        var b = merchant();
        String order = createOrder(a);
        String token = checkout(a, order);
        var payment = json(pay(token, "upi_success"));
        assertThat(
                        b.call("GET", "/api/v1/orders/" + order, null, Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);
        assertThat(
                        b.call(
                                        "GET",
                                        "/api/v1/payments/" + payment.get("id").asText(),
                                        null,
                                        Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/orders/" + order + "/checkout-sessions",
                                        "{}",
                                        Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);
        var key =
                json(
                        a.call(
                                "POST",
                                "/api/v1/merchants/api-keys",
                                "{\"name\":\"Tenant A\"}",
                                Map.of()));
        assertThat(
                        b.call(
                                        "DELETE",
                                        "/api/v1/merchants/api-keys/" + key.get("id").asText(),
                                        null,
                                        Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);
        String bToken = checkout(b, createOrder(b));
        mvc.perform(
                        post("/api/v1/checkout/payments/" + payment.get("id").asText() + "/recheck")
                                .header("X-Checkout-Token", bToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void orderIdempotencyDetectsContentConflictAndValidatesAmounts() throws Exception {
        var b = merchant();
        String key = UUID.randomUUID().toString(), body = orderBody("order-" + key);
        var first = b.call("POST", "/api/v1/orders", body, Map.of("Idempotency-Key", key));
        var repeated = b.call("POST", "/api/v1/orders", body, Map.of("Idempotency-Key", key));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(json(repeated)).isEqualTo(json(first));
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/orders",
                                        body.replace("100000", "100001"),
                                        Map.of("Idempotency-Key", key))
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/orders",
                                        body.replace("100000", "0"),
                                        Map.of("Idempotency-Key", UUID.randomUUID().toString()))
                                .getResponse()
                                .getStatus())
                .isEqualTo(400);
    }

    @Test
    void upiCapturePersistsIndependentDebitAndOrderedHistory() throws Exception {
        var b = merchant();
        String order = createOrder(b), token = checkout(b, order);
        var result = pay(token, "upi_success");
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        var payment = json(result);
        assertThat(payment.get("state").asText()).isEqualTo("CAPTURED");
        var id = UUID.fromString(payment.get("id").asText());
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM customer_debits WHERE"
                                                + " payment_reference=?",
                                        Integer.class,
                                        id))
                .isEqualTo(1);
        assertThat(
                        json(b.call("GET", "/api/v1/orders/" + order, null, Map.of()))
                                .get("status")
                                .asText())
                .isEqualTo("PAID");
        assertThat(
                        jdbc.queryForList(
                                "SELECT to_state FROM payment_state_history WHERE payment_id=?"
                                        + " ORDER BY aggregate_version",
                                String.class,
                                id))
                .containsExactly(
                        "CREATED", "PROCESSING", "AUTHORIZED", "CAPTURE_PENDING", "CAPTURED");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "DELETE FROM payment_state_history WHERE payment_id=?", id))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void cardDeclineDoesNotDebitAndAllowsASeparateSuccessfulAttempt() throws Exception {
        var b = merchant();
        String token = checkout(b, createOrder(b));
        var declined = json(pay(token, "card_decline"));
        assertThat(declined.get("state").asText()).isEqualTo("FAILED");
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM customer_debits WHERE"
                                                + " payment_reference=?",
                                        Integer.class,
                                        UUID.fromString(declined.get("id").asText())))
                .isZero();
        assertThat(json(pay(token, "card_success")).get("state").asText()).isEqualTo("CAPTURED");
    }

    @Test
    void lostResponsePreservesUnknownAndRecheckResolvesOriginalDebit() throws Exception {
        var b = merchant();
        String token = checkout(b, createOrder(b));
        var first = pay(token, "upi_lost_response");
        assertThat(first.getResponse().getStatus()).isEqualTo(202);
        var payment = json(first);
        String id = payment.get("id").asText();
        assertThat(payment.get("state").asText()).isEqualTo("UNKNOWN");
        assertThat(json(pay(token, "upi_lost_response")).get("id").asText()).isEqualTo(id);
        assertThat(pay(token, "card_success").getResponse().getStatus()).isEqualTo(409);
        var resolved =
                mvc.perform(
                                post("/api/v1/checkout/payments/" + id + "/recheck")
                                        .header("X-Checkout-Token", token))
                        .andExpect(status().isOk())
                        .andReturn();
        assertThat(json(resolved).get("state").asText()).isEqualTo("CAPTURED");
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM customer_debits WHERE"
                                                + " payment_reference=?",
                                        Integer.class,
                                        UUID.fromString(id)))
                .isEqualTo(1);
    }

    @Test
    void concurrentCheckoutRequestsUseOneProviderDebit() throws Exception {
        var b = merchant();
        String token = checkout(b, createOrder(b));
        try (var pool = Executors.newFixedThreadPool(8)) {
            var calls = new ArrayList<Callable<MvcResult>>();
            for (int i = 0; i < 8; i++) calls.add(() -> pay(token, "upi_success"));
            var futures = pool.invokeAll(calls);
            Set<String> ids = new HashSet<>();
            for (var f : futures) {
                var r = f.get();
                assertThat(r.getResponse().getStatus()).isIn(200, 202);
                ids.add(json(r).get("id").asText());
            }
            assertThat(ids).hasSize(1);
            UUID id = UUID.fromString(ids.iterator().next());
            assertThat(
                            providerJdbc()
                                    .queryForObject(
                                            "SELECT count(*) FROM customer_debits WHERE"
                                                    + " payment_reference=?",
                                            Integer.class,
                                            id))
                    .isEqualTo(1);
        }
    }

    @Test
    void providerRecordsSurviveRestartAndCannotBeQueriedWithoutServiceToken() throws Exception {
        var b = merchant();
        String token = checkout(b, createOrder(b));
        String id = json(pay(token, "card_success")).get("id").asText();
        provider.close();
        provider = startProvider(providerPort);
        var http =
                org.springframework.web.client.RestClient.create(
                        "http://127.0.0.1:" + providerPort);
        assertThatThrownBy(
                        () ->
                                http.get()
                                        .uri("/provider/v1/transactions/" + id)
                                        .retrieve()
                                        .toBodilessEntity())
                .isInstanceOf(org.springframework.web.client.HttpClientErrorException.class);
        var record =
                http.get()
                        .uri("/provider/v1/transactions/" + id)
                        .header("X-Provider-Token", PROVIDER_TOKEN)
                        .retrieve()
                        .body(String.class);
        assertThat(mapper.readTree(record).get("state").asText()).isEqualTo("CAPTURED");
    }

    @Test
    void expiredCheckoutAndCancelledOrderCannotStartPayments() throws Exception {
        var b = merchant();
        String order = createOrder(b), token = checkout(b, order);
        jdbc.update(
                "UPDATE checkout_sessions SET created_at=now()-interval '2"
                        + " hours',expires_at=now()-interval '1 hour' WHERE token_hash=?",
                io.paysentinel.identity.Secrets.hash(token));
        assertThat(pay(token, "upi_success").getResponse().getStatus()).isEqualTo(404);
        String cancelled = createOrder(b);
        assertThat(
                        b.call("POST", "/api/v1/orders/" + cancelled + "/cancel", "{}", Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(200);
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/orders/" + cancelled + "/checkout-sessions",
                                        "{}",
                                        Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
    }

    @Test
    void runtimeCannotAlterSchemaAndAuditorCannotCreateOrders() throws Exception {
        assertThatThrownBy(() -> jdbc.execute("CREATE TABLE forbidden_runtime_ddl(id int)"))
                .isInstanceOf(DataAccessException.class);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT"
                                    + " has_table_privilege(current_user,'flyway_schema_history','SELECT')",
                                Boolean.class))
                .isFalse();
        var b = merchant();
        var profile = json(b.call("GET", "/api/v1/auth/me", null, Map.of()));
        UUID user = UUID.fromString(profile.get("userId").asText());
        jdbc.update("DELETE FROM user_roles WHERE user_id=?", user);
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES (?,'AUDITOR')", user);
        assertThat(
                        b.call(
                                        "POST",
                                        "/api/v1/orders",
                                        orderBody("forbidden"),
                                        Map.of("Idempotency-Key", UUID.randomUUID().toString()))
                                .getResponse()
                                .getStatus())
                .isEqualTo(403);
    }

    @Test
    void authenticationLimitCountsFailures() throws Exception {
        var b = new Browser();
        String email = UUID.randomUUID() + "@synthetic.test";
        String body = "{\"email\":\"" + email + "\",\"password\":\"IncorrectPass!123\"}";
        for (int i = 0; i < 10; i++)
            assertThat(
                            b.call("POST", "/api/v1/auth/login", body, Map.of())
                                    .getResponse()
                                    .getStatus())
                    .isEqualTo(401);
        assertThat(b.call("POST", "/api/v1/auth/login", body, Map.of()).getResponse().getStatus())
                .isEqualTo(429);
    }

    @Test
    void currentBookCapturePostsExactBalancedJournalAndOutbox() throws Exception {
        var browser = merchant();
        String token = checkout(browser, createOrder(browser));
        var payment = json(pay(token, "upi_success"));
        UUID id = UUID.fromString(payment.get("id").asText());
        UUID journal = UUID.fromString(payment.get("journalId").asText());
        assertThat(payment.get("accountingVersion").asInt()).isEqualTo(1);
        assertThat(payment.get("feeBasisPoints").asInt()).isEqualTo(200);
        assertThat(payment.get("feePaise").asLong()).isEqualTo(2000);
        assertThat(
                        jdbc.queryForList(
                                """
                                SELECT a.code||':'||e.direction||':'||e.amount_paise FROM ledger_entries e
                                JOIN ledger_accounts a ON a.id=e.account_id WHERE e.journal_id=? ORDER BY a.code
                                """,
                                String.class,
                                journal))
                .containsExactly(
                        "MERCHANT_PAYABLE:CREDIT:98000",
                        "PLATFORM_FEE_REVENUE:CREDIT:2000",
                        "PROVIDER_RECEIVABLE:DEBIT:100000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM outbox_events WHERE"
                                        + " event_type='payment.captured' AND aggregate_id=? AND"
                                        + " payload->>'journalId'=?",
                                Integer.class,
                                id,
                                journal.toString()))
                .isEqualTo(1);
        assertThat(
                        json(browser.call("GET", "/api/v1/ledger/invariants", null, Map.of()))
                                .get("checks")
                                .get("journalBalance")
                                .get("status")
                                .asText())
                .isEqualTo("PASS");
        assertThat(
                        json(browser.call(
                                        "GET",
                                        "/api/v1/ledger/journals/" + journal,
                                        null,
                                        Map.of()))
                                .get("entries")
                                .size())
                .isEqualTo(3);
        var other = merchant();
        assertThat(
                        other.call("GET", "/api/v1/ledger/journals/" + journal, null, Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);
    }

    @Test
    void feeRoundingAndMerchantProjectionMatchIndependentCaptureSum() throws Exception {
        var browser = merchant();
        long[] amounts = {1, 99, 101, 100_000_000_000L};
        long gross = 0, fees = 0;
        for (long amount : amounts) {
            var created =
                    json(
                            browser.call(
                                    "POST",
                                    "/api/v1/orders",
                                    orderBody(UUID.randomUUID().toString())
                                            .replace("100000", Long.toString(amount)),
                                    Map.of("Idempotency-Key", UUID.randomUUID().toString())));
            var payment = json(pay(checkout(browser, created.get("id").asText()), "upi_success"));
            assertThat(payment.get("state").asText()).isEqualTo("CAPTURED");
            long fee = amount * 200 / 10000;
            assertThat(payment.get("feePaise").asLong()).isEqualTo(fee);
            int expectedLines = fee == 0 ? 2 : 3;
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM ledger_entries WHERE journal_id=?",
                                    Integer.class,
                                    UUID.fromString(payment.get("journalId").asText())))
                    .isEqualTo(expectedLines);
            gross += amount;
            fees += fee;
        }
        var profile = json(browser.call("GET", "/api/v1/auth/me", null, Map.of()));
        UUID merchant = UUID.fromString(profile.get("merchantId").asText());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT debit_paise FROM balance_projections b JOIN ledger_accounts"
                                        + " a ON a.id=b.account_id WHERE a.merchant_id=? AND"
                                        + " a.code='PROVIDER_RECEIVABLE'",
                                java.math.BigDecimal.class,
                                merchant))
                .isEqualByComparingTo(java.math.BigDecimal.valueOf(gross));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT credit_paise FROM balance_projections b JOIN"
                                        + " ledger_accounts a ON a.id=b.account_id WHERE"
                                        + " a.merchant_id=? AND a.code='MERCHANT_PAYABLE'",
                                java.math.BigDecimal.class,
                                merchant))
                .isEqualByComparingTo(java.math.BigDecimal.valueOf(gross - fees));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT credit_paise FROM balance_projections b JOIN"
                                        + " ledger_accounts a ON a.id=b.account_id WHERE"
                                        + " a.merchant_id=? AND a.code='PLATFORM_FEE_REVENUE'",
                                java.math.BigDecimal.class,
                                merchant))
                .isEqualByComparingTo(java.math.BigDecimal.valueOf(fees));
    }

    @Test
    void paymentKeysReplayTerminalResultAndRejectChangedContent() throws Exception {
        var browser = merchant();
        String token = checkout(browser, createOrder(browser));
        String key = UUID.randomUUID().toString();
        String body = "{\"method\":\"CARD\",\"instrument\":\"card_decline\"}";
        var first =
                mvc.perform(
                                post("/api/v1/checkout/payments")
                                        .header("X-Checkout-Token", token)
                                        .header("Idempotency-Key", key)
                                        .contentType("application/json")
                                        .content(body))
                        .andReturn();
        var second =
                mvc.perform(
                                post("/api/v1/checkout/payments")
                                        .header("X-Checkout-Token", token)
                                        .header("Idempotency-Key", key)
                                        .contentType("application/json")
                                        .content(body))
                        .andReturn();
        assertThat(json(second)).isEqualTo(json(first));
        UUID id = UUID.fromString(json(first).get("id").asText());
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(first).get("state").asText()).isEqualTo("FAILED");
        assertThat(
                        mvc.perform(
                                        post("/api/v1/checkout/payments")
                                                .header("X-Checkout-Token", token)
                                                .header("Idempotency-Key", key)
                                                .contentType("application/json")
                                                .content(
                                                        "{\"method\":\"UPI\",\"instrument\":\"upi_success\"}"))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM payments WHERE id=?", Integer.class, id))
                .isEqualTo(1);
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM customer_debits WHERE"
                                                + " payment_reference=?",
                                        Integer.class,
                                        id))
                .isZero();
    }

    @Test
    void expiredReservationAndAliasResumeOriginalProviderOperation() throws Exception {
        var browser = merchant();
        String order = createOrder(browser), token = checkout(browser, order);
        UUID merchant =
                UUID.fromString(
                        json(browser.call("GET", "/api/v1/auth/me", null, Map.of()))
                                .get("merchantId")
                                .asText());
        String original = UUID.randomUUID().toString(), alias = UUID.randomUUID().toString();
        var reserved =
                paymentStore.reserve(
                        UUID.fromString(order), merchant, "UPI", "upi_success", original);
        assertThat(reserved.payment().state()).isEqualTo("PROCESSING");
        var associated =
                paymentStore.reserve(UUID.fromString(order), merchant, "UPI", "upi_success", alias);
        assertThat(associated.payment().id()).isEqualTo(reserved.payment().id());
        assertThat(associated.dispatch()).isFalse();
        jdbc.update(
                "UPDATE payments SET dispatch_lease_until=now()-interval '1 second' WHERE id=?",
                reserved.payment().id());
        var completed =
                mvc.perform(
                                post("/api/v1/checkout/payments")
                                        .header("X-Checkout-Token", token)
                                        .header("Idempotency-Key", alias)
                                        .contentType("application/json")
                                        .content(
                                                "{\"method\":\"UPI\",\"instrument\":\"upi_success\"}"))
                        .andReturn();
        assertThat(json(completed).get("state").asText()).isEqualTo("CAPTURED");
        assertThat(json(completed).get("id").asText())
                .isEqualTo(reserved.payment().id().toString());
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM customer_debits WHERE"
                                                + " payment_reference=?",
                                        Integer.class,
                                        reserved.payment().id()))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM idempotency_records WHERE resource_id=? AND"
                                    + " operation_scope='payment.create' AND status='COMPLETED'",
                                Integer.class,
                                reserved.payment().id()))
                .isEqualTo(2);
        var replay =
                mvc.perform(
                                post("/api/v1/checkout/payments")
                                        .header("X-Checkout-Token", token)
                                        .header("Idempotency-Key", original)
                                        .contentType("application/json")
                                        .content(
                                                "{\"method\":\"UPI\",\"instrument\":\"upi_success\"}"))
                        .andReturn();
        assertThat(json(replay)).isEqualTo(json(completed));
    }

    @Test
    void ledgerRuntimeDmlAndPostedMutationAreDenied() throws Exception {
        var browser = merchant();
        UUID journal =
                UUID.fromString(
                        json(pay(checkout(browser, createOrder(browser)), "upi_success"))
                                .get("journalId")
                                .asText());
        assertThatThrownBy(
                        () -> jdbc.update("DELETE FROM ledger_entries WHERE journal_id=?", journal))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE ledger_journals SET posted_at=now() WHERE id=?",
                                        journal))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE balance_projections SET debit_paise=0 WHERE"
                                            + " account_id=(SELECT account_id FROM ledger_entries"
                                            + " WHERE journal_id=? LIMIT 1)",
                                        journal))
                .isInstanceOf(DataAccessException.class);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT"
                                    + " has_table_privilege(current_user,'ledger_entries','INSERT')",
                                Boolean.class))
                .isFalse();
        var owner =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                gateway.getJdbcUrl(),
                                gateway.getUsername(),
                                gateway.getPassword()));
        assertThatThrownBy(
                        () ->
                                owner.update(
                                        "UPDATE ledger_journals SET correlation_id=? WHERE id=?",
                                        UUID.randomUUID(),
                                        journal))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(
                        () ->
                                owner.update(
                                        "DELETE FROM ledger_entries WHERE journal_id=?", journal))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(
                        () ->
                                owner.update(
                                        "UPDATE payments SET state='CREATED',version=version+1"
                                                + " WHERE id=(SELECT source_id FROM ledger_journals"
                                                + " WHERE id=?)",
                                        journal))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void independentProjectionCheckDetectsOwnerCorruption() throws Exception {
        var browser = merchant();
        UUID journal =
                UUID.fromString(
                        json(pay(checkout(browser, createOrder(browser)), "upi_success"))
                                .get("journalId")
                                .asText());
        UUID account =
                jdbc.queryForObject(
                        "SELECT account_id FROM ledger_entries WHERE journal_id=? AND"
                                + " direction='DEBIT'",
                        UUID.class,
                        journal);
        var owner =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                gateway.getJdbcUrl(),
                                gateway.getUsername(),
                                gateway.getPassword()));
        owner.update(
                "UPDATE balance_projections SET debit_paise=debit_paise+1 WHERE account_id=?",
                account);
        try {
            var report = json(browser.call("GET", "/api/v1/ledger/invariants", null, Map.of()));
            assertThat(report.get("checks").get("projections").get("status").asText())
                    .isEqualTo("FAIL");
        } finally {
            owner.update(
                    "UPDATE balance_projections SET debit_paise=debit_paise-1 WHERE account_id=?",
                    account);
        }
        assertThat(
                        json(browser.call("GET", "/api/v1/ledger/invariants", null, Map.of()))
                                .get("checks")
                                .get("projections")
                                .get("status")
                                .asText())
                .isEqualTo("PASS");
    }

    @Test
    void failedAtomicPostingLeavesProviderDebitRecoverable() throws Exception {
        var owner =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                gateway.getJdbcUrl(),
                                gateway.getUsername(),
                                gateway.getPassword()));
        owner.execute(
                "CREATE FUNCTION synthetic_fail_capture() RETURNS trigger LANGUAGE plpgsql AS $$"
                    + " BEGIN IF NEW.event_type='payment.captured' THEN RAISE EXCEPTION 'synthetic"
                    + " outbox failure'; END IF; RETURN NEW; END $$");
        owner.execute(
                "CREATE TRIGGER synthetic_fail_capture_before_insert BEFORE INSERT ON outbox_events"
                        + " FOR EACH ROW EXECUTE FUNCTION synthetic_fail_capture()");
        String token;
        String id;
        try {
            var browser = merchant();
            token = checkout(browser, createOrder(browser));
            assertThatThrownBy(() -> pay(token, "upi_success"))
                    .hasMessageContaining("synthetic outbox failure");
            id =
                    jdbc.queryForObject(
                            "SELECT p.id::text FROM payments p JOIN checkout_sessions s ON"
                                    + " s.order_id=p.order_id WHERE s.token_hash=?",
                            String.class,
                            io.paysentinel.identity.Secrets.hash(token));
            UUID payment = UUID.fromString(id);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT state FROM payments WHERE id=?", String.class, payment))
                    .isEqualTo("CAPTURE_PENDING");
            assertThat(
                            providerJdbc()
                                    .queryForObject(
                                            "SELECT count(*) FROM customer_debits WHERE"
                                                    + " payment_reference=?",
                                            Integer.class,
                                            payment))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM ledger_journals WHERE source_id=?",
                                    Integer.class,
                                    payment))
                    .isZero();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM outbox_events WHERE aggregate_id=? AND"
                                            + " event_type='payment.captured'",
                                    Integer.class,
                                    payment))
                    .isZero();
        } finally {
            owner.execute("DROP TRIGGER synthetic_fail_capture_before_insert ON outbox_events");
            owner.execute("DROP FUNCTION synthetic_fail_capture()");
        }
        var resolved =
                mvc.perform(
                                post("/api/v1/checkout/payments/" + id + "/recheck")
                                        .header("X-Checkout-Token", token))
                        .andReturn();
        assertThat(json(resolved).get("state").asText()).isEqualTo("CAPTURED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM ledger_journals WHERE source_id=?",
                                Integer.class,
                                UUID.fromString(id)))
                .isEqualTo(1);
    }

    @Test
    void thousandSimultaneousDuplicateRequestsHaveOneLogicalCapture() throws Exception {
        var browser = merchant();
        String token = checkout(browser, createOrder(browser));
        int requestCount = 1000;
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = new ArrayList<Future<MvcResult>>();
            for (int i = 0; i < requestCount; i++)
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return pay(token, "upi_success");
                                }));
            start.countDown();
            Set<String> ids = new HashSet<>();
            for (var future : futures) {
                var response = future.get(120, TimeUnit.SECONDS);
                assertThat(response.getResponse().getStatus()).isIn(200, 202);
                ids.add(json(response).get("id").asText());
            }
            assertThat(ids).hasSize(1);
            UUID payment = UUID.fromString(ids.iterator().next());
            assertThat(
                            providerJdbc()
                                    .queryForObject(
                                            "SELECT count(*) FROM customer_debits WHERE"
                                                    + " payment_reference=?",
                                            Integer.class,
                                            payment))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM ledger_journals WHERE source_id=?",
                                    Integer.class,
                                    payment))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM outbox_events WHERE aggregate_id=? AND"
                                            + " event_type='payment.captured'",
                                    Integer.class,
                                    payment))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM idempotency_records WHERE resource_id=?"
                                            + " AND operation_scope='payment.create'",
                                    Integer.class,
                                    payment))
                    .isEqualTo(1);
        }
    }

    @Test
    void concurrentRefundsNeverExceedCapturedGross() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        UUID payment =
                UUID.fromString(
                        json(pay(checkout(browser, createOrder(browser)), "upi_success"))
                                .get("id")
                                .asText());
        var first =
                refundFlow.create(
                        merchant, payment, 20_000, "success", UUID.randomUUID().toString());
        assertThat(first.status()).isEqualTo("SUCCEEDED");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++)
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    try {
                                        return refundFlow.create(
                                                merchant,
                                                payment,
                                                70_000,
                                                "success",
                                                UUID.randomUUID().toString());
                                    } catch (io.paysentinel.platform.ApiException conflict) {
                                        return conflict;
                                    }
                                }));
            start.countDown();
            int succeeded = 0, conflicted = 0;
            for (var future : futures) {
                var value = future.get(30, TimeUnit.SECONDS);
                if (value instanceof io.paysentinel.lifecycle.RefundStore.Refund r
                        && r.status().equals("SUCCEEDED")) succeeded++;
                if (value instanceof io.paysentinel.platform.ApiException e
                        && e.status.value() == 409) conflicted++;
            }
            assertThat(succeeded).isEqualTo(1);
            assertThat(conflicted).isEqualTo(1);
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount_paise) FROM refunds WHERE payment_id=? AND"
                                        + " status='SUCCEEDED'",
                                Long.class,
                                payment))
                .isEqualTo(90_000);
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM customer_credits WHERE"
                                                + " payment_reference=?",
                                        Integer.class,
                                        payment))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM ledger_journals WHERE"
                                    + " source_type='REFUND_SUCCEED' AND source_id IN (SELECT id"
                                    + " FROM refunds WHERE payment_id=?)",
                                Integer.class,
                                payment))
                .isEqualTo(2);
    }

    @Test
    void failedAndLostRefundResponsesPreserveAndReleaseReservationsCorrectly() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        UUID payment =
                UUID.fromString(
                        json(pay(checkout(browser, createOrder(browser)), "upi_success"))
                                .get("id")
                                .asText());
        var declined =
                refundFlow.create(
                        merchant, payment, 10_000, "decline", UUID.randomUUID().toString());
        assertThat(declined.status()).isEqualTo("FAILED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM refund_reservations WHERE refund_id=?",
                                String.class,
                                declined.id()))
                .isEqualTo("RELEASED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM ledger_journals WHERE source_id=?",
                                Integer.class,
                                declined.id()))
                .isEqualTo(2);
        var unknown =
                refundFlow.create(
                        merchant, payment, 20_000, "lost_response", UUID.randomUUID().toString());
        assertThat(unknown.status()).isEqualTo("UNKNOWN");
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM customer_credits WHERE"
                                                + " refund_reference=?",
                                        Integer.class,
                                        unknown.id()))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM refund_reservations WHERE refund_id=?",
                                String.class,
                                unknown.id()))
                .isEqualTo("ACTIVE");
        var resolved = refundFlow.recheck(merchant, unknown.id());
        assertThat(resolved.status()).isEqualTo("SUCCEEDED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM ledger_journals WHERE source_id=?",
                                Integer.class,
                                unknown.id()))
                .isEqualTo(2);
    }

    @Test
    void refundRemittanceAndPayoutClosePayableAndReceivableWithoutDoubleSpending()
            throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        UUID payment =
                UUID.fromString(
                        json(pay(checkout(browser, createOrder(browser)), "upi_success"))
                                .get("id")
                                .asText());
        var refund =
                refundFlow.create(
                        merchant, payment, 20_000, "success", UUID.randomUUID().toString());
        assertThat(refund.status()).isEqualTo("SUCCEEDED");
        var remittance = remittanceFlow.run(merchant, payment);
        assertThat(remittance.status()).isEqualTo("COMPLETED");
        assertThat(remittance.amountPaise()).isEqualTo(80_000);
        assertThat(remittance.fundedPaise()).isEqualTo(78_000);
        var settlement =
                settlementFlow.run(
                        merchant,
                        "SET-" + UUID.randomUUID(),
                        78_000,
                        "success",
                        UUID.randomUUID().toString());
        assertThat(settlement.status()).isEqualTo("COMPLETED");
        assertThat(financialSql.balance(merchant, "MERCHANT_PAYABLE")).isEqualByComparingTo("0");
        assertThat(financialSql.balance(merchant, "PROVIDER_RECEIVABLE")).isEqualByComparingTo("0");
        assertThat(financialSql.balance(merchant, "PLATFORM_SETTLEMENT_CASH"))
                .isEqualByComparingTo("2000");
        assertThat(financialSql.balance(merchant, "PLATFORM_FEE_REVENUE"))
                .isEqualByComparingTo("2000");
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM merchant_credits WHERE"
                                                + " settlement_reference=?",
                                        Integer.class,
                                        settlement.id()))
                .isEqualTo(1);
        assertThatThrownBy(
                        () ->
                                settlementFlow.run(
                                        merchant,
                                        "SET-" + UUID.randomUUID(),
                                        1,
                                        "success",
                                        UUID.randomUUID().toString()))
                .isInstanceOf(io.paysentinel.platform.ApiException.class);
        assertThatThrownBy(
                        () ->
                                refundFlow.create(
                                        merchant,
                                        payment,
                                        1_000,
                                        "success",
                                        UUID.randomUUID().toString()))
                .isInstanceOf(io.paysentinel.platform.ApiException.class);
        assertThat(
                        json(browser.call("GET", "/api/v1/ledger/invariants", null, Map.of()))
                                .get("checks")
                                .get("journalBalance")
                                .get("status")
                                .asText())
                .isEqualTo("PASS");
    }

    @Test
    void authRetentionRemovesOnlyStaleRows() throws Exception {
        var browser = merchant();
        UUID user = UUID.fromString(json(browser.call("GET", "/api/v1/auth/me", null, Map.of()))
                .get("userId").asText());
        jdbc.update("UPDATE auth_sessions SET refresh_expires_at=now()-interval '8 days' WHERE user_id=?", user);
        String oldBucket = "a".repeat(64);
        String recentBucket = "b".repeat(64);
        jdbc.update("INSERT INTO auth_rate_buckets(bucket_key,window_start,attempts) VALUES (?,now()-interval '2 days',1)", oldBucket);
        jdbc.update("INSERT INTO auth_rate_buckets(bucket_key,window_start,attempts) VALUES (?,now(),1)", recentBucket);
        authRetention.cleanup();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_sessions WHERE user_id=?", Integer.class, user)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_rate_buckets WHERE bucket_key=?", Integer.class, oldBucket)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_rate_buckets WHERE bucket_key=?", Integer.class, recentBucket)).isEqualTo(1);
    }

    @Test
    void scheduledSettlementUsesOnlyFundedBalanceAndRunsOnce() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        UUID payment = UUID.fromString(
                json(pay(checkout(browser, createOrder(browser)), "upi_success"))
                        .get("id").asText());
        var remittance = remittanceFlow.run(merchant, payment);
        assertThat(remittance.status()).isEqualTo("COMPLETED");
        assertThat(browser.call("GET", "/api/v1/operations/settlement-schedule", null, Map.of())
                .getResponse().getStatus()).isEqualTo(403);
        UUID user = UUID.fromString(json(browser.call("GET", "/api/v1/auth/me", null, Map.of()))
                .get("userId").asText());
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES (?,'FINANCE')", user);
        String config = "{\"cadence\":\"DAILY\",\"minimumPaise\":1,\"nextRunAt\":\""
                + java.time.OffsetDateTime.now().plusHours(1) + "\"}";
        assertThat(browser.call("PUT", "/api/v1/operations/settlement-schedule", config, Map.of())
                .getResponse().getStatus()).isEqualTo(200);
        jdbc.update("UPDATE settlement_schedules SET next_run_at=now()-interval '1 minute' WHERE merchant_id=?",
                merchant);
        settlementSchedules.runDue();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM settlements WHERE merchant_id=? AND status='COMPLETED'",
                Integer.class, merchant)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM settlement_schedule_runs WHERE merchant_id=? AND status='COMPLETED'",
                Integer.class, merchant)).isEqualTo(1);
        assertThat(financialSql.balance(merchant, "MERCHANT_PAYABLE")).isEqualByComparingTo("0");
        settlementSchedules.runDue();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM settlements WHERE merchant_id=?", Integer.class, merchant))
                .isEqualTo(1);
    }

    @Test
    void reconciliationPreservesEvidenceAndDetectsAmountAndDuplicateRows() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        UUID actor =
                UUID.fromString(
                        json(browser.call("GET", "/api/v1/auth/me", null, Map.of()))
                                .get("userId")
                                .asText());
        UUID payment =
                UUID.fromString(
                        json(pay(checkout(browser, createOrder(browser)), "upi_success"))
                                .get("id")
                                .asText());
        String providerReference =
                jdbc.queryForObject(
                        "SELECT provider_reference::text FROM payments WHERE id=?",
                        String.class,
                        payment);
        String header =
                "provider_transaction_id,merchant_reference,payment_reference,transaction_type,amount_paise,currency,transaction_status,settlement_reference,occurred_at\n";
        String row =
                providerReference
                        + ",,"
                        + payment
                        + ",PAYMENT,99999,INR,CAPTURED,,2026-12-08T00:00:00Z\n";
        var report =
                reconciliationFlow.importCsv(
                        merchant, actor, "synthetic mismatch", header + row + row);
        assertThat(
                        reconciliationFlow
                                .importCsv(
                                        merchant, actor, "synthetic mismatch", header + row + row)
                                .id())
                .isEqualTo(report.id());
        var run = reconciliationStore.run(merchant, actor, report.id());
        assertThat(run.discrepancyCount()).isEqualTo(2);
        var kinds =
                reconciliationStore.discrepancies(merchant, 20, 0).items().stream()
                        .filter(d -> d.get("run_id").equals(run.id()))
                        .map(d -> d.get("classification"))
                        .toList();
        assertThat(kinds).containsExactlyInAnyOrder("AMOUNT_MISMATCH", "DUPLICATE_REPORT_ENTRY");
    }

    @Test
    void durableRecoveryJobResolvesUnknownPaymentByOriginalProviderReference() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        UUID payment =
                UUID.fromString(
                        json(pay(checkout(browser, createOrder(browser)), "upi_lost_response"))
                                .get("id")
                                .asText());
        assertThat(paymentStore.find(payment, merchant).state()).isEqualTo("UNKNOWN");
        recoveryStore.discover();
        UUID job =
                jdbc.queryForObject(
                        "SELECT id FROM recovery_jobs WHERE operation_kind='PAYMENT' AND"
                                + " operation_id=?",
                        UUID.class,
                        payment);
        assertThat(recoveryWorker.recheck(merchant, job).status()).isEqualTo("RESOLVED");
        assertThat(paymentStore.find(payment, merchant).state()).isEqualTo("CAPTURED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM ledger_journals WHERE"
                                        + " source_type='PAYMENT_CAPTURE' AND source_id=?",
                                Integer.class,
                                payment))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM recovery_attempts WHERE job_id=?",
                                Integer.class,
                                job))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM outbox_events WHERE aggregate_id=? AND"
                                        + " event_type='payment.recovered'",
                                Integer.class,
                                payment))
                .isEqualTo(1);
    }

    @Test
    void phaseFiveRoutesToIndependentProvidersAndKeepsUnknownOnOriginal() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        for (String code : List.of("ALPHA", "BETA", "GAMMA"))
            router.setConfig(
                    merchant,
                    null,
                    new io.paysentinel.payments.ProviderRouter.Config(
                            code, true, List.of("UPI", "CARD"), 100, 100, 100));
        router.setPolicy(
                merchant,
                null,
                new io.paysentinel.payments.ProviderRouter.Policy("ROUND_ROBIN", "ALPHA"));
        var seen = new HashSet<String>();
        for (int i = 0; i < 3; i++) {
            var payment = json(pay(checkout(browser, createOrder(browser)), "upi_success"));
            assertThat(payment.get("state").asText()).isEqualTo("CAPTURED");
            seen.add(payment.get("providerCode").asText());
        }
        assertThat(seen).containsExactlyInAnyOrder("ALPHA", "BETA", "GAMMA");
        assertThat(
                        providerJdbc()
                                .queryForObject(
                                        "SELECT count(*) FROM provider_transactions",
                                        Integer.class))
                .isGreaterThan(0);
        for (var db : List.of(betaDb, gammaDb)) {
            var p =
                    new JdbcTemplate(
                            new DriverManagerDataSource(
                                    db.getJdbcUrl(), db.getUsername(), db.getPassword()));
            assertThat(
                            p.queryForObject(
                                    "SELECT count(*) FROM provider_transactions", Integer.class))
                    .isEqualTo(1);
        }
        router.setPolicy(
                merchant,
                null,
                new io.paysentinel.payments.ProviderRouter.Policy("STATIC", "BETA"));
        var betaJdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                betaDb.getJdbcUrl(), betaDb.getUsername(), betaDb.getPassword()));
        betaJdbc.update("UPDATE provider_behavior SET lost_response_percent=100");
        var unknown = json(pay(checkout(browser, createOrder(browser)), "upi_success"));
        assertThat(unknown.get("providerCode").asText()).isEqualTo("BETA");
        assertThat(unknown.get("state").asText()).isEqualTo("UNKNOWN");
        UUID id = UUID.fromString(unknown.get("id").asText());
        betaJdbc.update("UPDATE provider_behavior SET unavailable=true,lost_response_percent=0");
        router.setPolicy(
                merchant,
                null,
                new io.paysentinel.payments.ProviderRouter.Policy("STATIC", "GAMMA"));
        assertThat(paymentStore.find(id, merchant).providerCode()).isEqualTo("BETA");
        betaJdbc.update("UPDATE provider_behavior SET unavailable=false");
        assertThat(
                        json(browser.call(
                                        "POST",
                                        "/api/v1/payments/" + id + "/recheck",
                                        "{}",
                                        Map.of()))
                                .get("state")
                                .asText())
                .isEqualTo("CAPTURED");
    }

    @Test
    void phaseFiveReviewRequiresAuthorizedDecisionBeforePayment() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        risk.setPolicy(
                merchant,
                null,
                new io.paysentinel.payments.RiskService.Policy(
                        true, 50000, 50, 100, 500, 300, 500, 300, 60));
        String order = createOrder(browser), token = checkout(browser, order);
        var blocked = pay(token, "upi_success");
        assertThat(blocked.getResponse().getStatus()).isEqualTo(409);
        var reviews = risk.reviews(merchant);
        assertThat(reviews).hasSize(1);
        UUID review = (UUID) reviews.getFirst().get("id");
        risk.resolve(merchant, null, review, true, "Verified synthetic purchase");
        assertThat(json(pay(token, "upi_success")).get("state").asText()).isEqualTo("CAPTURED");
        assertThat(risk.reviews(merchant).getFirst().get("status")).isEqualTo("APPROVED");
    }

    @Test
    void phaseFiveAtomicVelocityLimitBlocksSecondOrderButAllowsReplay() throws Exception {
        var browser = merchant();
        UUID merchant = merchantId(browser);
        risk.setPolicy(
                merchant,
                null,
                new io.paysentinel.payments.RiskService.Policy(
                        true, 1000000000, 50, 100, 1, 5, 5, 5, 60));
        String first = checkout(browser, createOrder(browser));
        var paid = pay(first, "upi_success");
        assertThat(json(paid).get("state").asText()).isEqualTo("CAPTURED");
        assertThat(json(pay(first, "upi_success")).get("id").asText())
                .isEqualTo(json(paid).get("id").asText());
        String second = checkout(browser, createOrder(browser));
        assertThat(pay(second, "upi_success").getResponse().getStatus()).isEqualTo(403);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM risk_decisions WHERE merchant_id=? AND"
                                        + " decision='BLOCK'",
                                Integer.class,
                                merchant))
                .isEqualTo(1);
    }
    @Test
    void phaseSevenOverviewSearchAndTraceRemainTenantScoped() throws Exception {
        Browser owner = merchant();
        Browser other = merchant();
        String reference = "OBS-" + UUID.randomUUID();
        String order = json(owner.call("POST", "/api/v1/orders", orderBody(reference),
                Map.of("Idempotency-Key", UUID.randomUUID().toString()))).get("id").asText();
        String payment;
        var parentSpan = tracer.nextSpan().name("phase-seven-test").start();
        try (var scope = tracer.withSpan(parentSpan)) {
            assertThat(audit.traceparent()).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
            payment = json(pay(checkout(owner, order), "upi_success")).get("id").asText();
        } finally {
            parentSpan.end();
        }
        assertThat(jdbc.queryForObject("""
                SELECT traceparent FROM outbox_events WHERE aggregate_id=? AND event_type='payment.captured'
                """, String.class, UUID.fromString(payment))).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");

        var summary = json(owner.call("GET", "/api/v1/overview", null, Map.of()));
        assertThat(summary.get("payments").get("successful").asLong()).isEqualTo(1);
        assertThat(summary.get("payments").get("gross_captured_paise").asLong())
                .isEqualTo(100000);
        var search = json(owner.call("GET", "/api/v1/overview/payments?reference=" + reference
                + "&state=CAPTURED&method=UPI", null, Map.of()));
        assertThat(search.get("total").asInt()).isEqualTo(1);
        assertThat(search.get("items").get(0).get("id").asText()).isEqualTo(payment);
        var trace = json(owner.call("GET", "/api/v1/overview/payments/" + payment + "/trace",
                null, Map.of()));
        assertThat(trace.get("states").size()).isGreaterThan(0);
        assertThat(trace.has("risk")).isTrue();
        assertThat(trace.has("routing")).isTrue();
        assertThat(trace.get("attempts").size()).isGreaterThan(0);
        assertThat(trace.get("journals").size()).isGreaterThan(0);
        assertThat(trace.has("refunds")).isTrue();
        assertThat(trace.has("webhooks")).isTrue();
        assertThat(owner.call("GET", "/api/v1/overview/payments/export.csv?reference=" + reference,
                null, Map.of()).getResponse().getContentAsString()).contains(reference, payment);

        assertThat(json(other.call("GET", "/api/v1/overview", null, Map.of()))
                .get("payments").get("successful").asLong()).isZero();
        assertThat(json(other.call("GET", "/api/v1/overview/payments?reference=" + reference,
                null, Map.of())).get("total").asInt()).isZero();
        assertThat(other.call("GET", "/api/v1/overview/payments/" + payment + "/trace",
                null, Map.of()).getResponse().getStatus()).isEqualTo(404);
        assertThat(owner.call("GET", "/api/v1/engineering/lab/configuration", null,
                Map.of()).getResponse().getStatus()).isEqualTo(403);
        assertThat(owner.call("GET", "/actuator/prometheus", null,
                Map.of()).getResponse().getStatus()).isEqualTo(403);
        UUID user = UUID.fromString(json(owner.call("GET", "/api/v1/auth/me", null,
                Map.of())).get("userId").asText());
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES (?,'ENGINEER')", user);
        assertThat(json(owner.call("GET", "/api/v1/engineering/lab/configuration", null,
                Map.of())).get("executionEnabled").asBoolean()).isFalse();
        assertThat(json(owner.call("GET", "/api/v1/operations/audit", null,
                Map.of())).get("total").asLong()).isGreaterThan(0);
    }
}
