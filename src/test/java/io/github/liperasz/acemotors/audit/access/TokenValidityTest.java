package io.github.liperasz.acemotors.audit.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

// Controles dos tokens usados na matriz: provam que o token reassinado só é recusado pela validade
// e que o refresh token usado como access token é um refresh token de verdade
class TokenValidityTest extends AccessTestSupport {

    @Test
    @DisplayName("Controle: o token reassinado com a mesma validade é aceito (a assinatura do teste é a da API)")
    void shouldAcceptResignedTokenWithinValidity() {
        String token = session(registerClient("token.control")).accessToken();
        Instant now = Instant.now();

        String resigned = resign(token, now.minusSeconds(60), now.plusSeconds(10 * 60));

        assertThat(call(HttpMethod.GET, "/me", resigned, null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("Access token vencido → 401 no formato de erro da API")
    void shouldRejectExpiredAccessToken() {
        String token = session(registerClient("token.expired")).accessToken();

        Response response = call(HttpMethod.GET, "/me", expired(token), null);

        assertThat(response.status()).isEqualTo(401);
        assertApiError(response);
    }

    @Test
    @DisplayName("Controle: o refresh token do cookie renova a sessão (é um refresh token válido)")
    void shouldRenewWithRefreshCookie() {
        Session session = session(registerClient("token.refresh.control"));

        assertThat(session.refreshToken()).isNotBlank();
        assertThat(refresh(session.refreshToken()).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("Refresh token válido no cabeçalho Authorization → 401, mesmo antes de ser usado")
    void shouldRejectRefreshTokenAsAccessToken() {
        Session session = session(registerClient("token.refresh.bearer"));

        Response response = call(HttpMethod.GET, "/me", session.refreshToken(), null);

        assertThat(response.status()).isEqualTo(401);
        assertApiError(response);
        // O refresh token continua servindo para o que é: a recusa não foi por ele ser inválido
        assertThat(refresh(session.refreshToken()).status()).isEqualTo(200);
    }
}
