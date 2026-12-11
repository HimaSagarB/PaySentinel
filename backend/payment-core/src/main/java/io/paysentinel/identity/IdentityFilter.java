package io.paysentinel.identity;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class IdentityFilter extends OncePerRequestFilter {
    private final AuthService service;

    public IdentityFilter(AuthService service) {
        this.service = service;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        String authorization = req.getHeader("Authorization");
        MerchantPrincipal p =
                authorization == null
                        ? service.authenticateSession(AuthController.cookie(req, "PS_ACCESS"))
                        : authorization.startsWith("Bearer ")
                                ? service.authenticateKey(authorization.substring(7))
                                : null;
        if (p != null) {
            var auth =
                    new UsernamePasswordAuthenticationToken(
                            p,
                            null,
                            p.roles().stream()
                                    .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                                    .toList());
            SecurityContextHolder.getContext().setAuthentication(auth);
            req.setAttribute("apiKeyAuthenticated", p.apiKey());
        }
        chain.doFilter(req, res);
    }
}
