package io.paysentinel.identity;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    private final AuthService service;
    private final AuthRateLimit limits;
    private final boolean secure;

    AuthController(
            AuthService service,
            AuthRateLimit limits,
            @Value("${app.cookies.secure:false}") boolean secure) {
        this.service = service;
        this.limits = limits;
        this.secure = secure;
    }

    record Register(
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull @Size(min = 12, max = 64) String password,
            @NotBlank @Size(max = 200) String businessName) {}

    record Login(
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull @Size(min = 1, max = 64) String password) {}

    record Csrf(String token, String headerName) {}

    @GetMapping("/csrf")
    Csrf csrf(CsrfToken token) {
        return new Csrf(token.getToken(), token.getHeaderName());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    AuthService.Profile register(@Valid @RequestBody Register body, HttpServletRequest request) {
        limits.check(request.getRemoteAddr(), body.email());
        return service.register(body.email(), body.password(), body.businessName());
    }

    @PostMapping("/login")
    AuthService.Profile login(
            @Valid @RequestBody Login body,
            HttpServletRequest request,
            HttpServletResponse response) {
        limits.check(request.getRemoteAddr(), body.email());
        var tokens = service.login(body.email(), body.password());
        setCookies(response, tokens);
        return service.profile(service.authenticateSession(tokens.access()).userId());
    }

    @PostMapping("/refresh")
    ResponseEntity<Void> refresh(HttpServletRequest request, HttpServletResponse response) {
        setCookies(response, service.refresh(cookie(request, "PS_REFRESH")));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        service.logout(cookie(request, "PS_ACCESS"), cookie(request, "PS_REFRESH"));
        cookie(response, "PS_ACCESS", "", 0);
        cookie(response, "PS_REFRESH", "", 0);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    AuthService.Profile me(@AuthenticationPrincipal MerchantPrincipal p) {
        return service.profile(p.userId());
    }

    private void setCookies(HttpServletResponse r, AuthService.Tokens t) {
        cookie(r, "PS_ACCESS", t.access(), 1800);
        cookie(r, "PS_REFRESH", t.refresh(), 604800);
    }

    private void cookie(HttpServletResponse response, String name, String value, long seconds) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(name, value)
                        .httpOnly(true)
                        .secure(secure)
                        .sameSite("Strict")
                        .path("/")
                        .maxAge(Duration.ofSeconds(seconds))
                        .build()
                        .toString());
    }

    public static String cookie(HttpServletRequest r, String name) {
        if (r.getCookies() != null)
            for (var c : r.getCookies()) if (c.getName().equals(name)) return c.getValue();
        return null;
    }
}
