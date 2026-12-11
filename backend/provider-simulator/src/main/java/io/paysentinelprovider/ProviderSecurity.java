package io.paysentinelprovider;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Configuration
class ProviderSecurity {
    @Bean
    SecurityFilterChain providerFilterChain(
            HttpSecurity http, @Value("${provider.token}") String token) throws Exception {
        if (token.length() < 32)
            throw new IllegalArgumentException(
                    "Provider service token must have at least 32 characters");
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(c -> c.disable()) // Service-to-service token header only; no
                // cookie authentication.
                .authorizeHttpRequests(
                        a ->
                                a.requestMatchers("/actuator/health")
                                        .permitAll()
                                        .anyRequest()
                                        .access(
                                                (auth, ctx) -> {
                                                    String actual =
                                                            ctx.getRequest()
                                                                    .getHeader("X-Provider-Token");
                                                    return new AuthorizationDecision(
                                                            actual != null
                                                                    && MessageDigest.isEqual(
                                                                            token.getBytes(
                                                                                    StandardCharsets
                                                                                            .UTF_8),
                                                                            actual.getBytes(
                                                                                    StandardCharsets
                                                                                            .UTF_8)));
                                                }))
                .build();
    }
}
