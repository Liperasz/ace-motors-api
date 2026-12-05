package io.github.liperasz.acemotors.audit.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

// Confirmação do e-mail no cadastro: a conta só entra com o código enviado por e-mail, que tem validade,
// limite de erros e limite de reenvios. O teste não lê o e-mail: troca o hash do código por um conhecido.
// Cada teste usa um IP próprio (X-Forwarded-For), para o limite por IP de um teste não atrapalhar o outro
class EmailConfirmationTest extends LifecycleTestSupport {

    private static final String KNOWN_CODE = "123456";

    private static final AtomicInteger NEXT_IP = new AtomicInteger();

    private final Consumer<HttpHeaders> ownIp = fromNewIp();

    @Value("${app.email-confirmation.code-secret}")
    private String codeSecret;

    private static Consumer<HttpHeaders> fromNewIp() {
        int n = NEXT_IP.incrementAndGet();
        String ip = "10.54." + (n / 250) + "." + (n % 250 + 1);
        return headers -> headers.set("X-Forwarded-For", ip);
    }

    private String newUnconfirmedEmail() {
        String email = uniqueEmail("confirm");
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente Confirmação\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}",
                ownIp);
        expectStatus(response, 201, "cadastro");
        return email;
    }

    // Faz o código atual da conta ser KNOWN_CODE (o código real só existe no e-mail)
    private void knowCode(String email) {
        setCodeHash(email, hmac(KNOWN_CODE));
    }

    private void setCodeHash(String email, String codeHash) {
        jdbc.update("UPDATE email_confirmation SET code_hash = ? WHERE used = FALSE AND person_id = "
                + "(SELECT id FROM person WHERE email = ?)", codeHash, email);
    }

    private Response confirm(String email, String code) {
        return call(HttpMethod.POST, "/auth/email-confirmation", null,
                "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}", ownIp);
    }

    private Response resend(String email) {
        return resend(email, ownIp);
    }

    private Response resend(String email, Consumer<HttpHeaders> ip) {
        return call(HttpMethod.POST, "/auth/email-confirmation/resend", null, "{\"email\":\"" + email + "\"}", ip);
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
    @DisplayName("Confirmação: o banco guarda o HMAC do código com o segredo do servidor, não o SHA-256 puro")
    void storedHashNeedsTheServerSecret() {
        String email = newUnconfirmedEmail();

        setCodeHash(email, sha256(KNOWN_CODE));
        expectStatus(confirm(email, KNOWN_CODE), 400, "SHA-256 sem o segredo não vale");

        knowCode(email);
        expectStatus(confirm(email, KNOWN_CODE), 204, "HMAC com o segredo do servidor");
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
    @DisplayName("Reenvio: no máximo 5 códigos por conta por hora, venham de quantos IPs vierem "
            + "(os extras respondem 204 e não geram código)")
    void resendHasHourlyLimit() {
        String email = newUnconfirmedEmail();
        assertThat(codes(email)).as("cadastro gera o primeiro código").isEqualTo(1);

        for (int i = 0; i < 10; i++) {
            expectStatus(resend(email, fromNewIp()), 204, "reenvio " + (i + 1));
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

    private String hmac(String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(codeSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(code.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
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
