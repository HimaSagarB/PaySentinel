package io.paysentinel.platform;

import io.paysentinel.identity.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.*;
import org.springframework.security.web.csrf.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Configuration
class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthService service,
            @Value("${app.cookies.secure:false}") boolean secure,
            @Value("${app.metrics.scrape-token:}") String scrapeToken)
            throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName("PS_CSRF");
        csrf.setHeaderName("X-CSRF-TOKEN");
        csrf.setCookieCustomizer(
                cookie -> cookie.path("/").sameSite("Strict").secure(secure).httpOnly(true));
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new IdentityFilter(service), CsrfFilter.class)
                .csrf(
                        c ->
                                c.csrfTokenRepository(csrf)
                                        .ignoringRequestMatchers(
                                                req ->
                                                        Boolean.TRUE.equals(
                                                                        req.getAttribute(
                                                                                "apiKeyAuthenticated"))
                                                                || (req.getRequestURI()
                                                                                .equals(
                                                                                        "/api/v1/checkout")
                                                                        || req.getRequestURI()
                                                                                .startsWith(
                                                                                        "/api/v1/checkout/"))
                                                                || req.getRequestURI()
                                                                        .startsWith(
                                                                                "/api/v1/internal/provider-callbacks/")))
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(
                                                "/actuator/health",
                                                "/actuator/health/**",
                                                "/api/v1/auth/csrf",
                                                "/api/v1/auth/register",
                                                "/api/v1/auth/login",
                                                "/api/v1/auth/refresh",
                                                "/api/v1/auth/logout")
                                        .permitAll()
                                        .requestMatchers("/actuator/prometheus")
                                        .access((a, c) -> {
                                            String supplied = c.getRequest().getHeader("X-Metrics-Token");
                                            return new org.springframework.security.authorization.AuthorizationDecision(
                                                    !scrapeToken.isBlank() && supplied != null
                                                            && MessageDigest.isEqual(
                                                                    scrapeToken.getBytes(StandardCharsets.UTF_8),
                                                                    supplied.getBytes(StandardCharsets.UTF_8)));
                                        })
                                        .requestMatchers("/api/v1/internal/provider-callbacks/**")
                                        .permitAll()
                                        .requestMatchers("/api/v1/checkout", "/api/v1/checkout/**")
                                        .permitAll()
                                        .requestMatchers("/api/v1/auth/me")
                                        .access(
                                                (a, c) ->
                                                        new org.springframework.security
                                                                .authorization
                                                                .AuthorizationDecision(
                                                                a.get().getPrincipal()
                                                                                instanceof
                                                                                MerchantPrincipal p
                                                                        && !p.apiKey()))
                                        .requestMatchers("/api/v1/merchants/**")
                                        .access(
                                                (a, c) ->
                                                        new org.springframework.security
                                                                .authorization
                                                                .AuthorizationDecision(
                                                                a.get().getPrincipal()
                                                                                instanceof
                                                                                MerchantPrincipal p
                                                                        && !p.apiKey()
                                                                        && p.roles()
                                                                                .contains(
                                                                                        "MERCHANT")))
                                        .requestMatchers(
                                                org.springframework.http.HttpMethod.GET,
                                                "/api/v1/payments",
                                                "/api/v1/payments/**",
                                                "/api/v1/refunds",
                                                "/api/v1/refunds/**",
                                                "/api/v1/remittances",
                                                "/api/v1/remittances/**",
                                                "/api/v1/settlements",
                                                "/api/v1/settlements/**",
                                                "/api/v1/ledger",
                                                "/api/v1/ledger/**")
                                        .hasAnyRole("MERCHANT", "FINANCE", "ENGINEER", "AUDITOR")
                                        .requestMatchers("/api/v1/operations/**")
                                        .hasAnyRole("FINANCE", "ENGINEER")
                                        .requestMatchers("/api/v1/shield", "/api/v1/shield/**")
                                        .access(
                                                (a, c) ->
                                                        new org.springframework.security
                                                                .authorization
                                                                .AuthorizationDecision(
                                                                a.get().getPrincipal()
                                                                                instanceof
                                                                                MerchantPrincipal p
                                                                        && !p.apiKey()))
                                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/overview", "/api/v1/overview/**")
                                        .hasAnyRole("MERCHANT", "FINANCE", "ENGINEER", "AUDITOR")
                                        .requestMatchers("/api/v1/engineering/**")
                                        .hasRole("ENGINEER")
                                        .requestMatchers("/api/v1/webhooks/**")
                                        .hasRole("MERCHANT")
                                        .requestMatchers(
                                                "/api/v1/orders",
                                                "/api/v1/orders/**",
                                                "/api/v1/payments",
                                                "/api/v1/payments/**",
                                                "/api/v1/refunds",
                                                "/api/v1/refunds/**",
                                                "/api/v1/remittances",
                                                "/api/v1/remittances/**",
                                                "/api/v1/settlements",
                                                "/api/v1/settlements/**",
                                                "/api/v1/ledger",
                                                "/api/v1/ledger/**")
                                        .hasRole("MERCHANT")
                                        .requestMatchers("/api/v1/money/demo/**").hasRole("MERCHANT")
                                        .anyRequest()
                                        .denyAll())
                .exceptionHandling(
                        e ->
                                e.authenticationEntryPoint(
                                                (req, res, ex) -> {
                                                    res.setStatus(401);
                                                    res.setContentType("application/problem+json");
                                                    res.getWriter()
                                                            .write(
                                                                    "{\"status\":401,\"detail\":\"Authentication"
                                                                        + " required or"
                                                                        + " expired\"}");
                                                })
                                        .accessDeniedHandler(
                                                (req, res, ex) -> {
                                                    res.setStatus(403);
                                                    res.setContentType("application/problem+json");
                                                    res.getWriter()
                                                            .write(
                                                                    "{\"status\":403,\"detail\":\"Access"
                                                                        + " denied or CSRF token"
                                                                        + " invalid\"}");
                                                }))
                .build();
    }
}
