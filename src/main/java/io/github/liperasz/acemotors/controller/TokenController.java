package io.github.liperasz.acemotors.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.liperasz.acemotors.config.security.OAuthClientProperties;
import io.github.liperasz.acemotors.security.AppUser;
import io.github.liperasz.acemotors.security.EmailNotConfirmedException;
import io.github.liperasz.acemotors.security.LoginAttemptService;
import io.github.liperasz.acemotors.security.RefreshTokenCookie;
import io.github.liperasz.acemotors.security.TokenService;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

// Login no formato OAuth 2. A aplicação sempre se identifica no cabeçalho
// "Authorization: Basic base64(id:segredo)". Formulário (application/x-www-form-urlencoded):
// - login:      grant_type=password&username=<e-mail>&password=<senha>
// - renovação:  grant_type=refresh_token (o refresh token vai sozinho, no cookie HttpOnly)
// As duas respostas trazem o access token no corpo e um refresh token novo no cookie
@Tag(name = "Autenticação", description = "Login, renovação e logout (OAuth 2 + JWT), cadastro e recuperação de senha")
@Profile("oauth-security")
@RestController
@RequestMapping("/oauth")
public class TokenController {

    private final AuthenticationManager authenticationManager;

    private final TokenService tokenService;

    private final RefreshTokenCookie refreshTokenCookie;

    private final OAuthClientProperties clientProperties;

    private final LoginAttemptService loginAttemptService;

    public TokenController (AuthenticationManager authenticationManager, TokenService tokenService,
                            RefreshTokenCookie refreshTokenCookie, OAuthClientProperties clientProperties,
                            LoginAttemptService loginAttemptService) {
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;
        this.refreshTokenCookie = refreshTokenCookie;
        this.clientProperties = clientProperties;
        this.loginAttemptService = loginAttemptService;
    }

    // Nomes dos campos no padrão OAuth 2 (snake_case), que bibliotecas de frontend já esperam.
    // O refresh token nunca vem no corpo: só no cookie, fora do alcance do JavaScript
    public record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("expires_in") long expiresIn,
            String scope) {
    }

    @Operation(summary = "Login (grant_type=password) ou renovação (grant_type=refresh_token)")
    @PostMapping(path = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<TokenResponse> token(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam("grant_type") String grantType,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String password,
            @CookieValue(name = RefreshTokenCookie.NAME, required = false) String refreshToken,
            HttpServletRequest request, HttpServletResponse response) {
        OAuthClientProperties.Client client = authenticateClient(authorization);

        TokenService.IssuedTokens tokens = switch (grantType) {
            case "password" -> {
                if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
                    throw new BusinessException("auth.credentials-required",
                            "Os parâmetros username e password são obrigatórios");
                }
                yield tokenService.issue(client, authenticateUser(username, password, request.getRemoteAddr()));
            }
            case "refresh_token" -> {
                if (!StringUtils.hasText(refreshToken)) {
                    throw new BusinessException("auth.refresh-token-required", "O cookie refreshToken não foi enviado");
                }
                try {
                    yield tokenService.refresh(client, refreshToken);
                } catch (BusinessException ex) {
                    // Cookie que não vale mais é apagado, para o frontend parar de tentar e pedir login
                    response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookie.clear(request));
                    throw ex;
                }
            }
            default -> throw new BusinessException("auth.unsupported-grant-type",
                    "grant_type " + grantType + " não é suportado (use password ou refresh_token)");
        };

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE,
                        refreshTokenCookie.create(tokens.refreshToken(), tokens.refreshExpiresInSeconds(), request))
                .body(new TokenResponse(tokens.accessToken(), "bearer", tokens.accessExpiresInSeconds(),
                        tokens.scope()));
    }

    // Logout: revoga o refresh token no banco e apaga o cookie. Sempre 204, mesmo sem cookie.
    // O access token que o frontend tem em memória vale no máximo mais 15 minutos e deve ser descartado.
    // Exige o Basic da aplicação, como o /oauth/token: o cabeçalho obriga o navegador a fazer o preflight do CORS,
    // então um site de terceiros não consegue deslogar o usuário (mesmo com o cookie SameSite=None)
    @Operation(summary = "Logout: revoga o refresh token e apaga o cookie")
    @PostMapping("/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                       @CookieValue(name = RefreshTokenCookie.NAME, required = false) String refreshToken,
                       HttpServletRequest request, HttpServletResponse response) {
        authenticateClient(authorization);

        if (StringUtils.hasText(refreshToken)) {
            tokenService.revoke(refreshToken);
        }
        response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookie.clear(request));
    }

    // E-mail e senha conferidos pelo Spring Security (AppUserDetailsService + BCrypt).
    // Senhas erradas seguidas do mesmo IP para o mesmo e-mail travam o login por um tempo (429)
    private AppUser authenticateUser(String username, String password, String ip) {
        loginAttemptService.checkAllowed(ip, username);

        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(username, password));
            loginAttemptService.recordSuccess(ip, username);
            return (AppUser) authentication.getPrincipal();
        } catch (BadCredentialsException ex) {
            loginAttemptService.recordFailure(ip, username);
            throw new BusinessException("auth.invalid-grant", ex.getMessage());
        } catch (LockedException ex) {
            throw new BusinessException("auth.account-blocked", ex.getMessage());
        } catch (DisabledException ex) {
            throw new BusinessException("auth.account-closed", ex.getMessage());
        } catch (EmailNotConfirmedException ex) {
            throw new BusinessException("auth.email-not-confirmed", ex.getMessage(), HttpStatus.FORBIDDEN);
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
