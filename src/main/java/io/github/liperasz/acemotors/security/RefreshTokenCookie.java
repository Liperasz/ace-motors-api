package io.github.liperasz.acemotors.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

// Cookie do refresh token (aula 08):
// - HttpOnly: o JavaScript da página não consegue ler (um script malicioso não rouba o token);
// - Path=/oauth: o navegador só manda o cookie para a renovação e o logout, não para o resto da API;
// - SameSite: não é enviado por páginas de outros sites; Secure: só por HTTPS (ligar em produção)
@Profile("oauth-security")
@Component
public class RefreshTokenCookie {

    public static final String NAME = "refreshToken";

    private final boolean secure;

    private final String sameSite;

    public RefreshTokenCookie (@Value("${app.security.cookie.secure}") boolean secure,
                               @Value("${app.security.cookie.same-site}") String sameSite) {
        this.secure = secure;
        this.sameSite = sameSite;
    }

    public String create(String refreshToken, long maxAgeSeconds, HttpServletRequest request) {
        return build(refreshToken, Duration.ofSeconds(maxAgeSeconds), request);
    }

    // Mesmo nome e caminho, sem valor e com validade zero: o navegador apaga o cookie
    public String clear(HttpServletRequest request) {
        return build("", Duration.ZERO, request);
    }

    private String build(String value, Duration maxAge, HttpServletRequest request) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .path(request.getContextPath() + "/oauth")
                .maxAge(maxAge)
                .build()
                .toString();
    }
}
