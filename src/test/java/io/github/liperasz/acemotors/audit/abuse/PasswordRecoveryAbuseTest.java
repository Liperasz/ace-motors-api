package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Recuperação de senha (README e Swagger): sempre 204; token aleatório de uso único, válido por 30 min,
// guardado só como SHA-256; um pedido novo invalida os anteriores; no máximo 5 links por conta por hora.
// Com MAIL_ENABLED=false o link sai no log: o teste lê o token de lá
@ExtendWith(OutputCaptureExtension.class)
class PasswordRecoveryAbuseTest extends AbuseTestSupport {

    private static final String NEW_PASSWORD = "senha-nova-456";

    private static final String OTHER_PASSWORD = "senha-outra-789";

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_\\-]+)");

    @Test
    @DisplayName("Recuperação: o token é de uso único; o segundo uso é recusado e a senha não muda de novo")
    void shouldRejectToken_whenUsedTwice(CapturedOutput output) {
        String email = newClient("once");
        String token = requestToken(email, output, 1);

        assertThat(reset(token, NEW_PASSWORD).status()).as("primeiro uso").isEqualTo(204);
        Response second = reset(token, OTHER_PASSWORD);

        assertError(second, 400, "password-recovery.invalid-token");
        assertThat(tryLogin(email, NEW_PASSWORD).status()).as("a senha do primeiro uso continua valendo").isEqualTo(200);
        assertThat(tryLogin(email, OTHER_PASSWORD).status()).as("a senha do segundo uso não vale").isNotEqualTo(200);
    }

    @Test
    @DisplayName("Recuperação: token vencido é recusado e a senha não muda")
    void shouldRejectToken_whenExpired(CapturedOutput output) {
        String email = newClient("expired");
        String token = requestToken(email, output, 1);
        // Sem esperar 30 min: o vencimento é movido no banco
        jdbc.update("UPDATE password_recovery SET expires_at = NOW(6) - INTERVAL 1 SECOND WHERE person_id = ?",
                personId(email));

        assertError(reset(token, NEW_PASSWORD), 400, "password-recovery.invalid-token");
        assertThat(tryLogin(email, PASSWORD).status()).as("a senha antiga continua valendo").isEqualTo(200);
    }

    @Test
    @DisplayName("Recuperação: um pedido novo invalida o link anterior")
    void shouldRejectOldToken_whenNewOneWasRequested(CapturedOutput output) {
        String email = newClient("renew");
        String first = requestToken(email, output, 1);
        String second = requestToken(email, output, 2);

        assertError(reset(first, NEW_PASSWORD), 400, "password-recovery.invalid-token");
        assertThat(reset(second, NEW_PASSWORD).status()).as("o link mais novo vale").isEqualTo(204);
    }

    @Test
    @DisplayName("Recuperação: o token de uma conta só troca a senha dela, nunca a de outra")
    void shouldChangeOnlyOwnerPassword_whenTokenIsUsed(CapturedOutput output) {
        String owner = newClient("owner");
        String other = newClient("other");
        String otherHashBefore = passwordHash(other);
        String token = requestToken(owner, output, 1);

        assertThat(reset(token, NEW_PASSWORD).status()).isEqualTo(204);

        assertThat(passwordHash(other)).as("senha da outra conta").isEqualTo(otherHashBefore);
        assertThat(tryLogin(owner, NEW_PASSWORD).status()).as("senha nova do dono").isEqualTo(200);
    }

    @Test
    @DisplayName("Recuperação: o banco guarda só o SHA-256 do token, nunca o token")
    void shouldStoreOnlyTokenHash(CapturedOutput output) {
        String email = newClient("hash");
        String token = requestToken(email, output, 1);

        String stored = jdbc.queryForObject("SELECT token FROM password_recovery WHERE person_id = ?",
                String.class, personId(email));

        assertThat(stored).as("valor guardado").isNotEqualTo(token).isIn(sha256Forms(token));
    }

    @Test
    @DisplayName("Recuperação: no máximo 5 links por conta por hora; o sexto pedido dá 204 sem gerar link")
    void shouldLimitLinksPerHour(CapturedOutput output) {
        String email = newClient("hourly");
        for (int i = 0; i < RECOVERY_MAX_PER_HOUR + 2; i++) {
            assertThat(recover(email).status()).as("pedido %d sempre 204", i + 1).isEqualTo(204);
        }

        awaitLinks(email, output, RECOVERY_MAX_PER_HOUR);
        assertThat(count("SELECT COUNT(*) FROM password_recovery WHERE person_id = ?", personId(email)))
                .as("links gerados na hora").isEqualTo(RECOVERY_MAX_PER_HOUR);
    }

    @Test
    @DisplayName("Recuperação: variar maiúsculas e espaços do e-mail não contorna o limite por hora")
    void shouldLimitLinksPerHour_whenEmailVaries(CapturedOutput output) {
        String email = newClient("hourvar");
        // Mais variações só de caixa do que o limite (as com espaço podem ser recusadas pela validação do e-mail),
        // para que, sem o limite, a conta receba mais de 5 links
        List<String> variants = List.of(email, email.toUpperCase(), capitalize(email), upperAt(email, 1),
                upperAt(email, 2), upperAt(email, 3), " " + email, email + " ", "  " + email.toUpperCase() + "  ");
        for (String variant : variants) {
            recover(variant);
        }

        awaitLinks(email, output, 1);
        assertThat(count("SELECT COUNT(*) FROM password_recovery WHERE person_id = ?", personId(email)))
                .as("links gerados na hora para a mesma conta").isLessThanOrEqualTo(RECOVERY_MAX_PER_HOUR);
    }

    @Test
    @DisplayName("Recuperação: trocar o X-Forwarded-For não contorna o limite por hora")
    void shouldLimitLinksPerHour_whenForwardedIpRotates(CapturedOutput output) {
        String email = newClient("hourxff");
        for (int i = 0; i < RECOVERY_MAX_PER_HOUR + 2; i++) {
            String ip = "198.19.7." + (i + 1);
            Response response = toResponse(client.post().uri("/auth/password-recovery")
                    .headers(headers -> headers.set("X-Forwarded-For", ip))
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body("{\"email\":\"" + email + "\"}")
                    .exchange().returnResult(String.class));
            assertThat(response.status()).isEqualTo(204);
        }

        awaitLinks(email, output, RECOVERY_MAX_PER_HOUR);
        assertThat(count("SELECT COUNT(*) FROM password_recovery WHERE person_id = ?", personId(email)))
                .as("links gerados na hora").isEqualTo(RECOVERY_MAX_PER_HOUR);
    }

    @Test
    @DisplayName("Recuperação: e-mail sem conta responde como um com conta (204, corpo vazio)")
    void shouldAnswerSameWay_forUnknownEmail() {
        Response unknown = recover(uniqueEmail("nobody"));

        assertThat(unknown.status()).isEqualTo(204);
        assertThat(unknown.body()).as("corpo").isNullOrEmpty();
    }

    // Apoio

    private Response recover(String email) {
        return call(HttpMethod.POST, "/auth/password-recovery", null, "{\"email\":\"" + email + "\"}");
    }

    private Response reset(String token, String newPassword) {
        return call(HttpMethod.POST, "/auth/password-reset", null,
                "{\"token\":\"" + token + "\",\"newPassword\":\"" + newPassword + "\"}");
    }

    // Pede um link e espera o envio (assíncrono) aparecer no log; devolve o token do n-ésimo link da conta
    private String requestToken(String email, CapturedOutput output, int nth) {
        assertThat(recover(email).status()).as("pedido de recuperação").isEqualTo(204);
        List<String> links = awaitLinks(email, output, nth);
        Matcher matcher = TOKEN.matcher(links.get(nth - 1));
        assertThat(matcher.find()).as("token no link: %s", links.get(nth - 1)).isTrue();
        return matcher.group(1);
    }

    private List<String> awaitLinks(String email, CapturedOutput output, int atLeast) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> links(email, output).size() >= atLeast);
        return links(email, output);
    }

    // R-16: o log identifica a pessoa pelo id, nunca pelo e-mail
    private List<String> links(String email, CapturedOutput output) {
        long id = jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email.toLowerCase());
        return output.getOut().lines()
                .filter(line -> line.contains("[E-mail simulado] Recuperação de senha da pessoa " + id + ":"))
                .toList();
    }

    private String passwordHash(String email) {
        return jdbc.queryForObject("SELECT password_hash FROM person WHERE email = ?", String.class, email);
    }

    private static String upperAt(String email, int index) {
        return email.substring(0, index) + Character.toUpperCase(email.charAt(index)) + email.substring(index + 1);
    }

    private static String capitalize(String email) {
        return Character.toUpperCase(email.charAt(0)) + email.substring(1);
    }

    // SHA-256 em hexadecimal (minúsculo ou maiúsculo) ou Base64 (padrão ou URL)
    private static List<String> sha256Forms(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            String hex = HexFormat.of().formatHex(digest);
            return List.of(hex, hex.toUpperCase(), Base64.getEncoder().encodeToString(digest),
                    Base64.getUrlEncoder().withoutPadding().encodeToString(digest));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
