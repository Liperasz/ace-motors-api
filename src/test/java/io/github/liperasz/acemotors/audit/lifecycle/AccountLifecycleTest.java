package io.github.liperasz.acemotors.audit.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

// Ciclo de vida da conta do cliente: sessões encerradas a cada perda de acesso, desbloqueio, o prazo de
// 30 dias da desativação (fronteira de um minuto para cada lado) e a reativação dentro do prazo
class AccountLifecycleTest extends LifecycleTestSupport {

    private static final int GRACE_DAYS = 30;

    // Duas sessões abertas (dois refresh tokens): a revogação precisa pegar todas, não só a última
    private String secondSession(Buyer buyer) {
        String cookie = refreshCookie(expectStatus(passwordLogin(buyer.email(), PASSWORD), 200, "segundo login"));
        assertThat(liveSessions(buyer.id())).as("montagem: duas sessões vivas").isEqualTo(2);
        return cookie;
    }

    @Test
    @DisplayName("Conta: o bloqueio encerra todas as sessões no banco e nenhum refresh token renova")
    void blockRevokesEverySession() {
        Buyer buyer = newBuyer("acc-block");
        String second = secondSession(buyer);

        expectStatus(changeClientStatus(buyer.id(), "BLOCKED"), 200, "bloqueio");

        assertThat(liveSessions(buyer.id())).as("sessões vivas").isZero();
        assertThat(refresh(buyer.refreshToken()).status()).isNotEqualTo(200);
        assertThat(refresh(second).status()).isNotEqualTo(200);
    }

    @Test
    @DisplayName("Conta: o desbloqueio devolve o login, mas não ressuscita as sessões de antes do bloqueio")
    void unblockRestoresLoginButNotOldSessions() {
        Buyer buyer = newBuyer("acc-unblock");
        expectStatus(changeClientStatus(buyer.id(), "BLOCKED"), 200, "bloqueio");

        expectStatus(changeClientStatus(buyer.id(), "ACTIVE"), 200, "desbloqueio");

        assertThat(refresh(buyer.refreshToken()).status()).as("sessão antiga").isNotEqualTo(200);
        Response login = expectStatus(passwordLogin(buyer.email(), PASSWORD), 200, "login depois do desbloqueio");
        String token = login.json().get("access_token").asString();
        expectStatus(call(HttpMethod.POST, "/me/cart/items", token,
                "{\"productId\":" + SEED_PRODUCT + ",\"quantity\":1}"), 201, "compra liberada");
        assertThat(count("SELECT COUNT(*) FROM address WHERE person_id = ? AND active", buyer.id()))
                .as("dados da conta preservados").isEqualTo(1);
    }

    @Test
    @DisplayName("Conta: a desativação pelo cliente encerra todas as sessões no banco")
    void deactivationRevokesEverySession() {
        Buyer buyer = newBuyer("acc-deactivate");
        String second = secondSession(buyer);

        expectStatus(deactivate(buyer), 204, "desativação");

        assertThat(liveSessions(buyer.id())).as("sessões vivas").isZero();
        assertThat(refresh(second).status()).isNotEqualTo(200);
    }

    @Test
    @DisplayName("Conta: a troca de senha encerra todas as sessões no banco")
    void passwordChangeRevokesEverySession() {
        Buyer buyer = newBuyer("acc-password");
        String second = secondSession(buyer);

        expectStatus(call(HttpMethod.PUT, "/me/password", buyer.token(),
                "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"outra-senha-456\"}"), 204, "troca de senha");

        assertThat(liveSessions(buyer.id())).as("sessões vivas").isZero();
        assertThat(refresh(second).status()).isNotEqualTo(200);
    }

    // minutos além dos 30 dias: −1 ainda está no prazo, +1 já passou
    @ParameterizedTest(name = "desativada há 30 dias {0} min → login {1}")
    @CsvSource({"-1, 200", "1, 400"})
    @DisplayName("Conta: o login da conta desativada vale até o fim dos 30 dias (fronteira de 1 minuto)")
    void loginGracePeriodBoundary(int minutesBeyond, int expectedStatus) {
        Buyer buyer = newBuyer("acc-grace-login");
        expectStatus(deactivate(buyer), 204, "desativação");
        deactivatedDaysAgo(buyer.id(), GRACE_DAYS, minutesBeyond);

        Response response = passwordLogin(buyer.email(), PASSWORD);

        if (expectedStatus == 200) {
            expectStatus(response, 200, "login no prazo");
            return;
        }
        assertError(response, 400, "auth.account-closed");
        assertThat(refreshCookie(response)).as("nenhuma sessão nova").isNull();
        assertThat(liveSessions(buyer.id())).isZero();
    }

    @ParameterizedTest(name = "desativada há 30 dias {0} min → reativação {1}")
    @CsvSource({"-1, 200", "1, 400"})
    @DisplayName("Conta: a reativação vale até o fim dos 30 dias (fronteira de 1 minuto); depois nada muda")
    void reactivationGracePeriodBoundary(int minutesBeyond, int expectedStatus) {
        Buyer buyer = newBuyer("acc-grace-react");
        expectStatus(deactivate(buyer), 204, "desativação");
        deactivatedDaysAgo(buyer.id(), GRACE_DAYS, minutesBeyond);

        Response response = call(HttpMethod.POST, "/me/reactivate", buyer.token(), null);

        if (expectedStatus == 200) {
            assertThat(response.status()).as("reativação no prazo: %s", response.body()).isIn(200, 204);
            assertThat(clientStatus(buyer.id())).isEqualTo("ACTIVE");
            return;
        }
        assertError(response, 400, "account.reactivation-expired");
        assertThat(clientStatus(buyer.id())).isEqualTo("INACTIVE");
    }

    @Test
    @DisplayName("Conta: reativar no prazo limpa a desativação e libera compras; o pedido cancelado e o cupom não voltam")
    void reactivationRestoresAccountWithoutResurrectingOrders() {
        Buyer buyer = newBuyer("acc-reactivate");
        long couponId = newCoupon(10);
        long orderId = checkoutWithCoupon(buyer, couponId);
        expectStatus(deactivate(buyer), 204, "desativação");
        assertThat(orderStatus(orderId)).as("montagem: pedido cancelado pela desativação").isEqualTo("CANCELLED");
        String token = expectStatus(passwordLogin(buyer.email(), PASSWORD), 200, "login no prazo")
                .json().get("access_token").asString();

        Response response = call(HttpMethod.POST, "/me/reactivate", token, null);

        assertThat(response.status()).as("reativação: %s", response.body()).isIn(200, 204);
        assertThat(clientStatus(buyer.id())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT deactivated_at FROM client WHERE id = ?", Object.class, buyer.id()))
                .as("data de desativação limpa").isNull();
        assertThat(orderStatus(orderId)).as("pedido continua cancelado").isEqualTo("CANCELLED");
        assertThat(couponUsage(couponId)).as("uso do cupom não volta").isZero().isEqualTo(openOrdersWithCoupon(couponId));
        expectStatus(call(HttpMethod.POST, "/me/cart/items", token,
                "{\"productId\":" + SEED_PRODUCT + ",\"quantity\":1}"), 201, "compra liberada");
    }

    @Test
    @DisplayName("Conta: o e-mail de uma conta desativada ainda no prazo não pode ser cadastrado de novo (409)")
    void deactivatedEmailIsStillReserved() {
        Buyer buyer = newBuyer("acc-reserved");
        expectStatus(deactivate(buyer), 204, "desativação");

        Response response = register("Outra Pessoa", buyer.email().toUpperCase());

        assertError(response, 409, "email.already-in-use");
        assertThat(count("SELECT COUNT(*) FROM person WHERE LOWER(email) = LOWER(?)", buyer.email())).isEqualTo(1);
    }
}
