package io.github.liperasz.acemotors.audit.concurrency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Várias abas renovam a sessão com o mesmo refresh token ao mesmo tempo
class RefreshTokenRaceTest extends ConcurrencyTestSupport {

    @RepeatedTest(ROUNDS)
    @DisplayName("R-19: 10 renovações simultâneas com o mesmo refresh token → aceitas na tolerância, sem derrubar as outras sessões")
    void parallelRefreshWithSameTokenIsTolerated() {
        Buyer buyer = newBuyer("refresh-race");
        // Sessão de outro aparelho: não pode cair por causa das abas do primeiro
        String otherDevice = refreshCookie(expectStatus(passwordLogin(buyer.email(), PASSWORD), 200, "segundo login"));
        long otherDeviceRow = count("SELECT MAX(id) FROM refresh_token WHERE person_id = ?", buyer.id());

        List<Response> responses = race(THREADS, i -> refresh(buyer.refreshToken()));

        // Invariante no banco: a detecção de reuso não disparou
        assertThat(count("SELECT COUNT(*) FROM refresh_token WHERE id = ? AND revoked_at IS NULL", otherDeviceRow))
                .as("sessão do outro aparelho continua ativa; respostas: %s", statusCount(responses)).isEqualTo(1);
        assertThat(successes(responses)).as("renovações aceitas na tolerância: %s", statusCount(responses))
                .isEqualTo(THREADS);
        // Cada renovação aceita entrega um cookie novo que ainda funciona
        for (Response response : responses) {
            assertThat(refreshCookie(response)).as("cookie novo na renovação").isNotNull();
        }
        assertThat(refresh(otherDevice).status()).as("o outro aparelho ainda renova").isEqualTo(200);
    }
}
