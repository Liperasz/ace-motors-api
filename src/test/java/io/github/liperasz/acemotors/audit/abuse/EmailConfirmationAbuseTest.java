package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Limite por IP na confirmação do e-mail: quem sabe o e-mail de outra pessoa poderia gastar as tentativas do código
// e os reenvios dela. Um IP que erra códigos demais (em qualquer conta) ou pede reenvio demais recebe 429 com
// Retry-After, e as tentativas recusadas assim não gastam nada da vítima
class EmailConfirmationAbuseTest extends AbuseTestSupport {

    // Limites do application.properties
    private static final int IP_MAX_FAILURES_PER_HOUR = 10;

    private static final int IP_MAX_RESENDS_PER_HOUR = 3;

    private static final String KNOWN_CODE = "654321";

    @Value("${app.email-confirmation.code-secret}")
    private String codeSecret;

    // IP novo a cada chamada: os testes não dividem a contagem
    private static String newIp() {
        UUID random = UUID.randomUUID();
        return "10.99." + (Math.abs(random.getMostSignificantBits()) % 250) + "."
                + (Math.abs(random.getLeastSignificantBits()) % 250 + 1);
    }

    private Response send(String uri, String json, String ip) {
        return toResponse(client.post().uri(uri)
                .headers(headers -> headers.set("X-Forwarded-For", ip))
                .contentType(MediaType.APPLICATION_JSON)
                .body(json)
                .exchange()
                .returnResult(String.class));
    }

    private Response confirm(String email, String code, String ip) {
        return send("/auth/email-confirmation", "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}", ip);
    }

    private Response resend(String email, String ip) {
        return send("/auth/email-confirmation/resend", "{\"email\":\"" + email + "\"}", ip);
    }

    // Cadastro sem confirmar, com o código atual trocado por KNOWN_CODE
    private String unconfirmedClientWithKnownCode() {
        String email = uniqueEmail("ipconfirm");
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente IP\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(response.status()).as("cadastro: %s", response.body()).isEqualTo(201);
        jdbc.update("UPDATE email_confirmation SET code_hash = ? WHERE used = FALSE AND person_id = "
                + "(SELECT id FROM person WHERE email = ?)", hmac(KNOWN_CODE), email);
        return email;
    }

    private int attempts(String email) {
        return count("SELECT attempts FROM email_confirmation WHERE used = FALSE AND person_id = "
                + "(SELECT id FROM person WHERE email = ?)", email);
    }

    private static void assertRetryAfter(Response response) {
        String retryAfter = response.headers().getFirst(HttpHeaders.RETRY_AFTER);
        assertThat(retryAfter).as("cabeçalho Retry-After").isNotNull();
        assertThat(Long.parseLong(retryAfter)).as("segundos até liberar").isPositive();
    }

    @Test
    @DisplayName("Confirmação: um IP que erra códigos demais (mesmo em e-mails sem conta) recebe 429 com Retry-After")
    void shouldLockIp_afterTooManyWrongCodes() {
        String attacker = newIp();
        for (int i = 0; i < IP_MAX_FAILURES_PER_HOUR; i++) {
            assertError(confirm(uniqueEmail("spray"), "000000", attacker), 400, "email-confirmation.invalid-code");
        }

        Response locked = confirm(uniqueEmail("spray"), "000000", attacker);

        assertError(locked, 429, "email-confirmation.too-many-attempts");
        assertThat(locked.body()).contains("\"code\":\"email-confirmation.too-many-attempts\"");
        assertRetryAfter(locked);
    }

    @Test
    @DisplayName("Confirmação: o IP travado não gasta as tentativas da vítima, que confirma do próprio IP")
    void shouldKeepVictimCode_whenAttackerIpIsLocked() {
        String victim = unconfirmedClientWithKnownCode();
        String attacker = newIp();
        for (int i = 0; i < IP_MAX_FAILURES_PER_HOUR; i++) {
            confirm(uniqueEmail("spray"), "000000", attacker);
        }

        for (int i = 0; i < 5; i++) {
            assertError(confirm(victim, "111111", attacker), 429, "email-confirmation.too-many-attempts");
        }

        assertThat(attempts(victim)).as("tentativas gastas no código da vítima").isZero();
        assertThat(confirm(victim, KNOWN_CODE, newIp()).status()).as("vítima confirma do próprio IP").isEqualTo(204);
        assertThat(tryLogin(victim, PASSWORD).status()).as("login depois de confirmar").isEqualTo(200);
    }

    @Test
    @DisplayName("Confirmação: com o IP travado nem o código certo passa (o limite vem antes da conferência)")
    void shouldRefuseRightCode_fromLockedIp() {
        String email = unconfirmedClientWithKnownCode();
        String ip = newIp();
        for (int i = 0; i < IP_MAX_FAILURES_PER_HOUR; i++) {
            confirm(uniqueEmail("spray"), "000000", ip);
        }

        assertError(confirm(email, KNOWN_CODE, ip), 429, "email-confirmation.too-many-attempts");
        assertThat(tryLogin(email, PASSWORD).status()).as("continua sem confirmar").isEqualTo(403);
    }

    @Test
    @DisplayName("Confirmação: código certo não conta como erro do IP")
    void shouldNotCountRightCodes() {
        String ip = newIp();
        for (int i = 0; i < IP_MAX_FAILURES_PER_HOUR + 2; i++) {
            String email = unconfirmedClientWithKnownCode();
            assertThat(confirm(email, KNOWN_CODE, ip).status()).as("confirmação %d", i + 1).isEqualTo(204);
        }
    }

    @Test
    @DisplayName("Reenvio: um IP que pede reenvio demais recebe 429 com Retry-After; outro IP continua livre")
    void shouldLimitResends_perIp() {
        String email = unconfirmedClientWithKnownCode();
        String attacker = newIp();
        for (int i = 0; i < IP_MAX_RESENDS_PER_HOUR; i++) {
            assertThat(resend(uniqueEmail("nobody"), attacker).status()).as("reenvio %d", i + 1).isEqualTo(204);
        }

        Response locked = resend(email, attacker);

        assertError(locked, 429, "email-confirmation.too-many-resends");
        assertRetryAfter(locked);
        assertThat(count("SELECT COUNT(*) FROM email_confirmation WHERE person_id = "
                + "(SELECT id FROM person WHERE email = ?)", email)).as("nenhum código novo").isEqualTo(1);
        assertThat(resend(email, newIp()).status()).as("outro IP").isEqualTo(204);
    }

    @Test
    @DisplayName("Reenvio: um IP sozinho não esgota os reenvios da vítima (o limite por IP é menor que o da conta)")
    void shouldNotExhaustVictimResends_fromOneIp() {
        String victim = unconfirmedClientWithKnownCode();
        String attacker = newIp();
        for (int i = 0; i < 10; i++) {
            resend(victim, attacker);
        }

        long before = count("SELECT COUNT(*) FROM email_confirmation WHERE person_id = "
                + "(SELECT id FROM person WHERE email = ?)", victim);
        assertThat(resend(victim, newIp()).status()).as("reenvio da vítima").isEqualTo(204);
        assertThat(count("SELECT COUNT(*) FROM email_confirmation WHERE person_id = "
                + "(SELECT id FROM person WHERE email = ?)", victim)).as("a vítima ainda recebe código novo")
                .isEqualTo(before + 1);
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
}
