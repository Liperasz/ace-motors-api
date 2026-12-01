package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Limite de tentativas de login (README: 5 senhas erradas travam o login com 429 + Retry-After; R-17:
// limite por e-mail de qualquer IP, limite por IP para qualquer e-mail, espera crescente).
// Cada teste usa um e-mail novo e, quando simula IPs, endereços próprios (o contador fica em memória)
class LoginRateLimitTest extends AbuseTestSupport {

    private static final String WRONG = "senha-errada-999";

    @Test
    @DisplayName("R-17: depois de 5 senhas erradas, nem a senha certa entra (429 + Retry-After) e nenhuma sessão é criada")
    void shouldLockLogin_afterMaxFailures() {
        String email = newClient("lock");
        for (int i = 0; i < LOGIN_MAX_FAILURES; i++) {
            assertError(tryLogin(email, WRONG), 400, "auth.invalid-grant");
        }

        Response locked = tryLogin(email, PASSWORD);

        assertError(locked, 429, "auth.too-many-attempts");
        assertThat(locked.headers().getFirst("Retry-After")).as("cabeçalho Retry-After").matches("\\d+");
        assertThat(count("SELECT COUNT(*) FROM refresh_token WHERE person_id = ?", personId(email)))
                .as("nenhuma sessão criada durante o bloqueio").isZero();
    }

    @Test
    @DisplayName("R-17: variar maiúsculas do e-mail não zera o contador de senhas erradas")
    void shouldLockLogin_whenEmailCaseVaries() {
        String email = newClient("case");
        for (int i = 0; i < LOGIN_MAX_FAILURES; i++) {
            tryLogin(caseVariant(email, i), WRONG);
        }

        assertError(tryLogin(email.toUpperCase(), PASSWORD), 429, "auth.too-many-attempts");
    }

    @Test
    @DisplayName("R-17: espaços em volta do e-mail não zeram o contador de senhas erradas")
    void shouldLockLogin_whenEmailHasSurroundingSpaces() {
        String email = newClient("spaces");
        for (int i = 0; i < LOGIN_MAX_FAILURES; i++) {
            tryLogin(" ".repeat(i) + email + " ".repeat(i + 1), WRONG);
        }

        assertError(tryLogin(email, PASSWORD), 429, "auth.too-many-attempts");
    }

    @Test
    @DisplayName("R-17: trocar o X-Forwarded-For a cada tentativa não contorna o limite por e-mail")
    void shouldLockLogin_whenForwardedIpRotates() {
        String email = newClient("xff");
        String prefix = randomIpPrefix();
        for (int i = 0; i < LOGIN_MAX_FAILURES; i++) {
            tryLogin(email, WRONG, fromIp(prefix + (i + 1)));
        }

        assertError(tryLogin(email, PASSWORD, fromIp(prefix + 200)), 429, "auth.too-many-attempts");
    }

    @Test
    @DisplayName("R-17: e-mail sem conta trava igual a um e-mail com conta (o 429 não revela quem é cliente)")
    void shouldLockLogin_forUnknownEmailLikeKnownEmail() {
        String unknown = uniqueEmail("ghost");
        for (int i = 0; i < LOGIN_MAX_FAILURES; i++) {
            assertError(tryLogin(unknown, WRONG), 400, "auth.invalid-grant");
        }

        assertError(tryLogin(unknown, WRONG), 429, "auth.too-many-attempts");
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("R-17: um IP que tenta uma senha contra muitos e-mails (pulverização) é limitado")
    void shouldLimitIp_whenSprayingManyAccounts() {
        String ip = randomIpPrefix() + 7;
        List<Integer> statuses = new ArrayList<>();
        // Limite por IP ainda sem número definido: 30 contas diferentes já são abuso claro
        for (int i = 0; i < 30; i++) {
            statuses.add(tryLogin(uniqueEmail("spray" + i), WRONG, fromIp(ip)).status());
        }

        assertThat(statuses).as("alguma tentativa do mesmo IP deveria receber 429").contains(429);
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("R-17: o primeiro bloqueio é curto (espera crescente), não os 15 min que um terceiro dispara à vontade")
    void shouldStartWithShortDelay_whenFirstLocked() {
        String email = newClient("delay");
        // Mesmo IP em todas as tentativas: o teste mede só a espera, não o contorno por IP
        for (int i = 0; i < LOGIN_MAX_FAILURES; i++) {
            tryLogin(email, WRONG);
        }

        Response locked = tryLogin(email, PASSWORD);

        assertThat(locked.status()).as("bloqueado; corpo: %s", locked.body()).isEqualTo(429);
        // [decisão do agente] primeira espera de no máximo 1 min; cresce nos bloqueios seguintes
        assertThat(Long.parseLong(locked.headers().getFirst("Retry-After")))
                .as("Retry-After do primeiro bloqueio, em segundos").isLessThanOrEqualTo(60);
    }

    // Alterna a caixa de letras diferentes a cada tentativa: ana@x → Ana@x → aNa@x ...
    private static String caseVariant(String email, int seed) {
        StringBuilder builder = new StringBuilder(email);
        int index = seed % email.indexOf('@');
        builder.setCharAt(index, Character.toUpperCase(builder.charAt(index)));
        return builder.toString();
    }

    // Prefixo de IP da faixa de documentação (198.18.0.0/15), diferente a cada teste
    private static String randomIpPrefix() {
        int third = Math.floorMod(UUID.randomUUID().hashCode(), 250);
        return "198.18." + third + ".";
    }
}
