package io.github.liperasz.acemotors.audit.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

// Confirmação do e-mail no cadastro: a conta só entra com o código enviado por e-mail, que tem validade,
// limite de erros e limite de reenvios. O teste não lê o e-mail: troca o hash do código por um conhecido
class EmailConfirmationTest extends LifecycleTestSupport {

    private static final String KNOWN_CODE = "123456";

    private String newUnconfirmedEmail() {
        String email = uniqueEmail("confirm");
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente Confirmação\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        expectStatus(response, 201, "cadastro");
        return email;
    }

    // Faz o código atual da conta ser KNOWN_CODE (o código real só existe no e-mail)
    private void knowCode(String email) {
        jdbc.update("UPDATE email_confirmation SET code_hash = ? WHERE used = FALSE AND person_id = "
                + "(SELECT id FROM person WHERE email = ?)", sha256(KNOWN_CODE), email);
    }

    private Response confirm(String email, String code) {
        return call(HttpMethod.POST, "/auth/email-confirmation", null,
                "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}");
    }

    private Response resend(String email) {
        return call(HttpMethod.POST, "/auth/email-confirmation/resend", null, "{\"email\":\"" + email + "\"}");
    }

    private long codes(String email) {
        return count("SELECT COUNT(*) FROM email_confirmation WHERE person_id = "
                + "(SELECT id FROM person WHERE email = ?)", email);
    }

    @Test
    @DisplayName("Cadastro: sem o código confirmado a conta não entra (403), mesmo com a senha certa")
    void unconfirmedAccountCannotLogIn() {
        String email = newUnconfirmedEmail();

        Response login = passwordLogin(email, PASSWORD);

        assertThat(login.status()).as(login.body()).isEqualTo(403);
        assertThat(login.body()).contains("\"code\":\"auth.email-not-confirmed\"").contains("Confirme o seu e-mail");
    }

    @Test
    @DisplayName("Confirmação: código certo libera o login; depois disso o mesmo código não faz mais nada")
    void rightCodeConfirmsAccount() {
        String email = newUnconfirmedEmail();
        knowCode(email);

        expectStatus(confirm(email, KNOWN_CODE), 204, "código certo");
        expectStatus(passwordLogin(email, PASSWORD), 200, "login depois de confirmar");
        expectStatus(confirm(email, KNOWN_CODE), 204, "confirmar de novo é inofensivo");
    }

    @Test
    @DisplayName("Confirmação: código errado → 400, e cinco erros invalidam o código até mesmo o certo")
    void wrongCodesExhaustTheAttempts() {
        String email = newUnconfirmedEmail();
        knowCode(email);

        for (int i = 0; i < 5; i++) {
            expectStatus(confirm(email, "000000"), 400, "código errado " + (i + 1));
        }

        Response right = confirm(email, KNOWN_CODE);
        assertThat(right.status()).as("código certo depois de 5 erros").isEqualTo(400);
        expectStatus(passwordLogin(email, PASSWORD), 403, "continua sem entrar");
    }

    @Test
    @DisplayName("Confirmação: código vencido → 400 (validade de 15 minutos)")
    void expiredCodeIsRejected() {
        String email = newUnconfirmedEmail();
        knowCode(email);
        jdbc.update("UPDATE email_confirmation SET expires_at = NOW(6) - INTERVAL 1 MINUTE WHERE used = FALSE "
                + "AND person_id = (SELECT id FROM person WHERE email = ?)", email);

        expectStatus(confirm(email, KNOWN_CODE), 400, "código vencido");
    }

    @Test
    @DisplayName("Confirmação: e-mail sem conta recebe a mesma resposta de código errado (400)")
    void unknownEmailLooksLikeWrongCode() {
        Response response = expectStatus(confirm(uniqueEmail("nobody"), KNOWN_CODE), 400, "e-mail sem conta");
        assertThat(response.body()).contains("\"code\":\"email-confirmation.invalid-code\"");
    }

    @Test
    @DisplayName("Erros: código com letras → 400 por campo, com o código estável field.invalid")
    void malformedCodeIsAFieldError() {
        Response response = expectStatus(confirm(uniqueEmail("nobody"), "12ab"), 400, "código mal formado");
        assertThat(response.body()).contains("\"code\":\"field.invalid\"").contains("Campo inválido: code");
    }

    @Test
    @DisplayName("Reenvio: sempre 204 (e sem novo código para conta sem cadastro ou já confirmada)")
    void resendAlwaysAnswers204() {
        expectStatus(resend(uniqueEmail("nobody")), 204, "reenvio para e-mail sem conta");

        String email = newUnconfirmedEmail();
        expectStatus(confirm(email, "000000"), 400, "montagem");
        knowCode(email);
        expectStatus(confirm(email, KNOWN_CODE), 204, "confirma");
        long before = codes(email);

        expectStatus(resend(email), 204, "reenvio para conta já confirmada");
        assertThat(codes(email)).as("nenhum código novo").isEqualTo(before);
    }

    @Test
    @DisplayName("Reenvio: no máximo 5 códigos por conta por hora (os extras respondem 204 e não geram código)")
    void resendHasHourlyLimit() {
        String email = newUnconfirmedEmail();
        assertThat(codes(email)).as("cadastro gera o primeiro código").isEqualTo(1);

        for (int i = 0; i < 10; i++) {
            expectStatus(resend(email), 204, "reenvio " + (i + 1));
        }

        assertThat(codes(email)).as("cadastro + 4 reenvios").isEqualTo(5);
    }

    @Test
    @DisplayName("Confirmação: redefinir a senha pelo link do e-mail também confirma o e-mail")
    void passwordResetConfirmsEmail() {
        String email = newUnconfirmedEmail();
        String token = "token-de-teste-" + System.nanoTime();
        jdbc.update("INSERT INTO password_recovery (person_id, token, used, expires_at, created_at) "
                + "SELECT id, ?, FALSE, NOW(6) + INTERVAL 30 MINUTE, NOW(6) FROM person WHERE email = ?",
                sha256(token), email);

        expectStatus(call(HttpMethod.POST, "/auth/password-reset", null,
                "{\"token\":\"" + token + "\",\"newPassword\":\"outra-senha-123\"}"), 204, "redefinição");

        expectStatus(passwordLogin(email, "outra-senha-123"), 200, "login com a senha nova, sem o código");
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
