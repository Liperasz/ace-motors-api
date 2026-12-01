package io.github.liperasz.acemotors.audit.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// R-11: trocar o e-mail (o identificador do login) exige a senha atual, avisa o e-mail antigo e encerra as
// sessões; trocar só o nome não exige nada disso
@ExtendWith(OutputCaptureExtension.class)
class EmailChangeTest extends LifecycleTestSupport {

    private Response updateProfile(Buyer buyer, String name, String email, String currentPassword) {
        String password = currentPassword == null ? "" : ",\"currentPassword\":\"" + currentPassword + "\"";
        return call(HttpMethod.PUT, "/me", buyer.token(),
                "{\"name\":\"" + name + "\",\"email\":\"" + email + "\"" + password + "}");
    }

    private String storedEmail(Buyer buyer) {
        return jdbc.queryForObject("SELECT email FROM person WHERE id = ?", String.class, buyer.id());
    }

    @Test
    @DisplayName("R-11: trocar o e-mail sem a senha atual → 400 e nada muda")
    void shouldRejectEmailChange_withoutCurrentPassword() {
        Buyer buyer = newBuyer("email-nopass");

        Response response = updateProfile(buyer, buyer.name(), uniqueEmail("email-nopass-new"), null);

        assertError(response, 400, "profile.password-required");
        assertThat(storedEmail(buyer)).isEqualTo(buyer.email());
    }

    @Test
    @DisplayName("R-11: trocar o e-mail com a senha errada → 400 e nada muda")
    void shouldRejectEmailChange_withWrongPassword() {
        Buyer buyer = newBuyer("email-wrong");

        Response response = updateProfile(buyer, "Nome Novo", uniqueEmail("email-wrong-new"), "senha-errada-1");

        assertError(response, 400, "password.current-invalid");
        assertThat(storedEmail(buyer)).isEqualTo(buyer.email());
        assertThat(jdbc.queryForObject("SELECT name FROM person WHERE id = ?", String.class, buyer.id()))
                .as("nem o nome muda").isEqualTo(buyer.name());
    }

    @Test
    @DisplayName("R-11: com a senha certa o e-mail muda, as sessões terminam e o e-mail antigo é avisado")
    void shouldChangeEmail_revokeSessionsAndNotifyOldAddress(CapturedOutput output) {
        Buyer buyer = newBuyer("email-ok");
        String newEmail = uniqueEmail("email-ok-new");

        Response response = updateProfile(buyer, buyer.name(), newEmail, PASSWORD);

        assertThat(response.status()).as(response.body()).isEqualTo(200);
        assertThat(storedEmail(buyer)).isEqualTo(newEmail);
        assertThat(refresh(buyer.refreshToken()).status()).as("sessão antiga").isNotEqualTo(200);
        assertThat(passwordLogin(newEmail, PASSWORD).status()).as("login com o e-mail novo").isEqualTo(200);
        await().atMost(Duration.ofSeconds(10)).until(() -> output.getOut().lines().anyMatch(line ->
                line.contains("[E-mail simulado] Aviso de troca de e-mail da pessoa " + buyer.id() + ":")));
    }

    @Test
    @DisplayName("R-11: trocar só o nome não exige a senha e mantém as sessões")
    void shouldChangeNameOnly_withoutPassword() {
        Buyer buyer = newBuyer("email-name");

        Response response = updateProfile(buyer, "Outro Nome", buyer.email().toUpperCase(), null);

        assertThat(response.status()).as(response.body()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT name FROM person WHERE id = ?", String.class, buyer.id()))
                .isEqualTo("Outro Nome");
        assertThat(refresh(buyer.refreshToken()).status()).as("sessão continua").isEqualTo(200);
    }
}
