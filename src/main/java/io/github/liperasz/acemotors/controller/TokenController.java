package io.github.liperasz.acemotors.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.liperasz.acemotors.config.security.OAuthClientProperties;
import io.github.liperasz.acemotors.security.AppUser;
import io.github.liperasz.acemotors.security.TokenService;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

// Login (RF02) no formato OAuth 2 "password flow" (aulas 03 a 06):
// POST /oauth/token, com a aplicação no cabeçalho "Authorization: Basic base64(id:segredo)" e o formulário
// grant_type=password&username=<e-mail>&password=<senha>
@Profile("oauth-security")
@RestController
@RequestMapping("/oauth")
public class TokenController {

    private final AuthenticationManager authenticationManager;

    private final TokenService tokenService;

    private final OAuthClientProperties clientProperties;

    public TokenController (AuthenticationManager authenticationManager, TokenService tokenService,
                            OAuthClientProperties clientProperties) {
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;
        this.clientProperties = clientProperties;
    }

    // Nomes dos campos no padrão OAuth 2 (snake_case), que bibliotecas de frontend já esperam
    public record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("expires_in") long expiresIn,
            String scope) {
    }

    @PostMapping(path = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public TokenResponse token(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                               @RequestParam("grant_type") String grantType,
                               @RequestParam(required = false) String username,
                               @RequestParam(required = false) String password) {
        OAuthClientProperties.Client client = authenticateClient(authorization);

        if (!"password".equals(grantType)) {
            throw new BusinessException("auth.unsupported-grant-type", "grant_type " + grantType + " não é suportado");
        }

        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            throw new BusinessException("auth.credentials-required", "Os parâmetros username e password são obrigatórios");
        }

        AppUser user = authenticateUser(username, password);
        TokenService.IssuedToken token = tokenService.issueAccessToken(client, user);
        return new TokenResponse(token.value(), "bearer", token.expiresInSeconds(), token.scope());
    }

    // E-mail e senha conferidos pelo Spring Security (AppUserDetailsService + BCrypt)
    private AppUser authenticateUser(String username, String password) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(username, password));
            return (AppUser) authentication.getPrincipal();
        } catch (AuthenticationException ex) {
            throw new BusinessException("auth.invalid-grant", ex.getMessage());
        }
    }

    // Só aplicações cadastradas pedem token. A comparação do segredo leva sempre o mesmo tempo
    // (MessageDigest.isEqual), para não dar pistas de quantos caracteres estão certos
    private OAuthClientProperties.Client authenticateClient(String authorization) {
        if (authorization == null || !authorization.startsWith("Basic ")) {
            throw invalidClient("Cabeçalho Authorization: Basic da aplicação ausente");
        }

        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(authorization.substring(6).trim()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw invalidClient("Cabeçalho Authorization: Basic mal formado");
        }

        int separator = decoded.indexOf(':');
        if (separator < 0) {
            throw invalidClient("Cabeçalho Authorization: Basic mal formado");
        }

        String id = decoded.substring(0, separator);
        byte[] secret = decoded.substring(separator + 1).getBytes(StandardCharsets.UTF_8);

        return clientProperties.clients().stream()
                .filter(client -> client.id().equals(id))
                .filter(client -> MessageDigest.isEqual(secret, client.secret().getBytes(StandardCharsets.UTF_8)))
                .findFirst()
                .orElseThrow(() -> invalidClient("Aplicação " + id + " desconhecida ou segredo incorreto"));
    }

    private BusinessException invalidClient(String developerMessage) {
        return new BusinessException("auth.invalid-client", developerMessage, HttpStatus.UNAUTHORIZED);
    }
}
