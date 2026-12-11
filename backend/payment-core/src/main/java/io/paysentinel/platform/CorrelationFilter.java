package io.paysentinel.platform;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(-200)
class CorrelationFilter extends OncePerRequestFilter {
    static UUID current() {
        String id = MDC.get("correlationId");
        return id == null ? UUID.randomUUID() : UUID.fromString(id);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        UUID id;
        try {
            id = UUID.fromString(request.getHeader("X-Correlation-ID"));
        } catch (Exception ignored) {
            id = UUID.randomUUID();
        }
        response.setHeader("X-Correlation-ID", id.toString());
        response.setHeader("Cache-Control", "no-store");
        try (var ignored = MDC.putCloseable("correlationId", id.toString())) {
            chain.doFilter(request, response);
        }
    }
}
