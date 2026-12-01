package io.github.liperasz.acemotors.audit.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

// Conta bloqueada pelo administrador e conta desativada pelo próprio cliente: o que ainda pode e o que não
class AccountStatusAccessTest extends AccessTestSupport {

    @Test
    @DisplayName("Conta bloqueada: login recusado com 400 e a mensagem de conta bloqueada")
    void shouldRejectLogin_whenAccountIsBlocked() {
        String email = registerClient("status.blocked.login");
        block(email);

        Response response = passwordLogin(email, PASSWORD, false);

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertApiError(response);
        assertThat(response.json().get(0).get("userMessage").asString()).containsIgnoringCase("bloqueada");
        assertThat(refreshCookie(response)).as("nenhum refresh token emitido").isNull();
    }

    @Test
    @DisplayName("Conta bloqueada: o refresh token emitido antes do bloqueio não renova a sessão (400)")
    void shouldRejectRefresh_whenAccountIsBlocked() {
        String email = registerClient("status.blocked.refresh");
        Session session = session(email);
        block(email);

        Response response = refresh(session.refreshToken());

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertThat(refreshCookie(response)).as("nenhum refresh token novo").isNull();
    }

    @Test
    @DisplayName("Conta bloqueada: o access token ainda válido não mexe no carrinho (400) e nada é gravado")
    void shouldRejectCartChange_whenAccountIsBlockedWithLiveToken() {
        String email = registerClient("status.blocked.cart");
        Session session = session(email);
        block(email);

        Response response = call(HttpMethod.POST, "/me/cart/items", session.accessToken(),
                "{\"productId\":1,\"quantity\":1}");

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertApiError(response);
        assertThat(cartItems(email)).isZero();
    }

    @Test
    @DisplayName("Conta desativada no prazo: login aceito, mas o carrinho é recusado (400) e nada é gravado")
    void shouldRejectCartChange_whenAccountIsDeactivated() {
        String email = registerClient("status.inactive.cart");
        deactivate(session(email).accessToken());

        Session again = session(email);
        Response response = call(HttpMethod.POST, "/me/cart/items", again.accessToken(),
                "{\"productId\":1,\"quantity\":1}");

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertApiError(response);
        assertThat(cartItems(email)).isZero();
    }

    @Test
    @DisplayName("Conta desativada: o refresh token de antes da desativação não renova a sessão (400)")
    void shouldRejectRefresh_whenAccountIsDeactivated() {
        String email = registerClient("status.inactive.refresh");
        Session session = session(email);
        deactivate(session.accessToken());

        assertThat(refresh(session.refreshToken()).status()).isEqualTo(400);
    }

    @Test
    @DisplayName("Conta desativada há mais de 30 dias: login recusado (400)")
    void shouldRejectLogin_whenDeactivationGracePeriodIsOver() {
        String email = registerClient("status.inactive.expired");
        deactivate(session(email).accessToken());
        jdbc.update("UPDATE client SET deactivated_at = NOW(6) - INTERVAL 31 DAY WHERE id = ?", personId(email));

        Response response = passwordLogin(email, PASSWORD, false);

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertApiError(response);
        assertThat(refreshCookie(response)).isNull();
    }

    private void block(String email) {
        String admin = login(ADMIN_EMAIL, SEED_PASSWORD);
        Response response = call(HttpMethod.PUT, "/clients/" + personId(email) + "/status", admin,
                "{\"status\":\"BLOCKED\",\"notes\":\"auditoria\"}");
        assertThat(response.status()).as("bloqueio: %s", response.body()).isEqualTo(200);
    }

    private void deactivate(String token) {
        Response response = call(HttpMethod.DELETE, "/me", token, null);
        assertThat(response.status()).as("desativação: %s", response.body()).isEqualTo(204);
    }

    private long cartItems(String email) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM cart_item ci JOIN cart c ON c.id = ci.cart_id WHERE c.client_id = ?""",
                Long.class, personId(email));
    }
}
