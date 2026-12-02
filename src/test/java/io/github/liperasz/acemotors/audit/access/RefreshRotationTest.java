package io.github.liperasz.acemotors.audit.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.EntityExchangeResult;

import static org.assertj.core.api.Assertions.assertThat;

// R-19: o mesmo refresh token pode ser reapresentado por até ~10 s depois de trocado (abas renovando juntas).
// Fora dessa janela, ou depois de um logout, reapresentar o token é sinal de cookie copiado: todas as sessões caem
class RefreshRotationTest extends AccessTestSupport {

    private long liveSessions(String email) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM refresh_token t JOIN person p ON p.id = t.person_id
                WHERE p.email = ? AND t.revoked_at IS NULL""", Long.class, email);
    }

    private int logout(String refreshToken, boolean withApplication) {
        EntityExchangeResult<String> result = client.post().uri("/oauth/revoke")
                .headers(headers -> {
                    if (withApplication) {
                        headers.setBasicAuth("angular", angularSecret());
                    }
                    headers.add(HttpHeaders.COOKIE, "refreshToken=" + refreshToken);
                })
                .exchange().returnResult(String.class);
        return result.getStatus().value();
    }

    @Test
    @DisplayName("R-19: token trocado há menos de 10 s é aceito de novo sem derrubar as sessões")
    void shouldTolerateReuse_withinRotationWindow() {
        String email = registerClient("r19.window");
        Session first = session(email);
        Session otherDevice = session(email);
        assertThat(refresh(first.refreshToken()).status()).isEqualTo(200);

        Response again = refresh(first.refreshToken());

        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(refresh(otherDevice.refreshToken()).status()).as("o outro aparelho continua").isEqualTo(200);
    }

    @Test
    @DisplayName("R-19: token trocado há mais de 10 s reapresentado → recusado e todas as sessões encerradas")
    void shouldRevokeAllSessions_whenReusedAfterWindow() {
        String email = registerClient("r19.late");
        Session first = session(email);
        session(email);
        assertThat(refresh(first.refreshToken()).status()).isEqualTo(200);
        jdbc.update("""
                UPDATE refresh_token SET rotated_at = DATE_SUB(rotated_at, INTERVAL 20 SECOND),
                    revoked_at = DATE_SUB(revoked_at, INTERVAL 20 SECOND)
                WHERE rotated_at IS NOT NULL AND person_id = (SELECT id FROM person WHERE email = ?)""", email);

        Response again = refresh(first.refreshToken());

        assertThat(again.status()).isNotEqualTo(200);
        assertThat(liveSessions(email)).as("sessões vivas").isZero();
    }

    @Test
    @DisplayName("R-19: token do logout não tem tolerância (reapresentar logo depois é recusado)")
    void shouldRefuseToken_rightAfterLogout() {
        String email = registerClient("r19.logout");
        Session session = session(email);
        assertThat(logout(session.refreshToken(), true)).isEqualTo(204);

        assertThat(refresh(session.refreshToken()).status()).isNotEqualTo(200);
    }

    @Test
    @DisplayName("Logout sem o Basic da aplicação → 401 e a sessão continua")
    void shouldRequireApplication_onLogout() {
        String email = registerClient("revoke.noapp");
        Session session = session(email);

        assertThat(logout(session.refreshToken(), false)).isEqualTo(401);
        assertThat(refresh(session.refreshToken()).status()).as("sessão continua").isEqualTo(200);
    }
}
