package io.github.liperasz.acemotors.audit.concurrency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// O mesmo e-mail cadastrado ao mesmo tempo, cada requisição com uma combinação de maiúsculas
class RegistrationRaceTest extends ConcurrencyTestSupport {

    @RepeatedTest(ROUNDS)
    @DisplayName("E-mail único: 10 cadastros simultâneos do mesmo e-mail em caixas diferentes → uma conta, os outros 409")
    void sameEmailInDifferentCasesCreatesOneAccount() {
        String email = "race." + UUID.randomUUID() + "@test.com";

        List<Response> responses = race(THREADS, i -> register("Cliente " + i, mixedCase(email, i)));

        // No banco: uma pessoa, um cliente, salva em minúsculas, com as 6 permissões de cliente uma vez só
        assertThat(count("SELECT COUNT(*) FROM person WHERE LOWER(email) = ?", email))
                .as("pessoas com o e-mail; respostas: %s", statusCount(responses)).isEqualTo(1);
        long id = personId(email);
        assertThat(count("SELECT COUNT(*) FROM client WHERE id = ?", id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM person_permission WHERE person_id = ?", id))
                .as("permissões da conta criada").isEqualTo(6);
        assertThat(successes(responses)).as("cadastros aceitos: %s", statusCount(responses)).isEqualTo(1);
        for (Response response : responses) {
            if (!response.success()) {
                assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(409);
                assertThat(response.userMessage()).isEqualTo(message("email.already-in-use"));
            }
        }
    }

    // Variação i: cada letra fica maiúscula conforme o bit correspondente de i (i = 0 → tudo minúsculo)
    private static String mixedCase(String email, int variant) {
        StringBuilder builder = new StringBuilder();
        int bit = 0;
        for (char c : email.toCharArray()) {
            if (Character.isLetter(c)) {
                builder.append(((variant >> (bit++ % 4)) & 1) == 1 ? Character.toUpperCase(c) : c);
            } else {
                builder.append(c);
            }
        }
        return builder.toString();
    }
}
