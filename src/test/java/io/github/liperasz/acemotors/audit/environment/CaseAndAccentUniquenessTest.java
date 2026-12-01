package io.github.liperasz.acemotors.audit.environment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

// Unicidade com caixas e acentos diferentes. A collation padrão do MySQL 8.4 (utf8mb4_0900_ai_ci) não diferencia
// maiúsculas nem acentos; a padrão do PostgreSQL é determinística (compara os bytes). A regra deve ser a mesma nos dois
class CaseAndAccentUniquenessTest extends EnvironmentTestSupport {

    @Value("${app.oauth.clients[0].secret}")
    private String angularSecret;

    @Test
    @DisplayName("E-mail único: o mesmo e-mail com outra caixa → 409 e uma pessoa só")
    void shouldRejectRegistration_whenEmailDiffersOnlyInCase() {
        String email = "caixa." + unique() + "@test.com";
        expectStatus(register(email), 201, "primeiro cadastro");

        Response second = register(email.toUpperCase(Locale.ROOT));

        assertError(second, 409, "email.already-in-use");
        assertThat(count("SELECT COUNT(*) FROM person WHERE LOWER(email) = ?", email)).isEqualTo(1);
    }

    @Test
    @DisplayName("E-mail único: login com outra caixa entra na mesma conta")
    void shouldLogin_whenEmailDiffersOnlyInCase() {
        String email = "caixa.login." + unique() + "@test.com";
        expectStatus(register(email), 201, "cadastro");

        assertThat(login(email.toUpperCase(Locale.ROOT), PASSWORD)).isNotBlank();
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("Proposta: e-mails que só diferem no acento são caixas postais diferentes → os dois se cadastram")
    void shouldRegisterBoth_whenEmailsDifferOnlyInAccent() {
        String id = unique();
        String accented = "joão." + id + "@test.com";
        String plain = "joao." + id + "@test.com";
        expectStatus(register(accented), 201, "cadastro com acento");

        Response second = register(plain);

        assertThat(second.status())
                .as("%s: %s não é o mesmo endereço que %s; corpo: %s", engine(), plain, accented, second.body())
                .isEqualTo(201);
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("Proposta: login com o e-mail sem acento não entra na conta do e-mail com acento → 400")
    void shouldNotLogIntoAccentedAccount_whenEmailHasNoAccent() {
        String id = unique();
        String accented = "maria.josé." + id + "@test.com";
        expectStatus(register(accented), 201, "cadastro com acento");

        Response response = passwordLogin("maria.jose." + id + "@test.com", PASSWORD);

        assertThat(response.status())
                .as("%s: login com outro endereço autenticou a conta de %s; corpo: %s",
                        engine(), accented, response.body())
                .isEqualTo(400);
    }

    @Test
    @DisplayName("Categoria: nome igual com outra caixa → 409 e uma categoria só")
    void shouldRejectCategory_whenNameDiffersOnlyInCase() {
        String admin = adminToken();
        String name = "Caixa " + unique();
        expectStatus(createCategory(admin, name), 201, "primeira categoria");

        Response second = createCategory(admin, name.toUpperCase(Locale.ROOT));

        assertError(second, 409, "category.name-in-use");
        assertThat(count("SELECT COUNT(*) FROM category WHERE LOWER(name) = ?", name.toLowerCase(Locale.ROOT)))
                .isEqualTo(1);
    }

    @RepeatedTest(3)
    @DisplayName("Categoria: 10 cadastros simultâneos do mesmo nome em caixas diferentes → uma categoria só")
    void shouldKeepOneCategory_whenCaseVariantsAreCreatedConcurrently() throws Exception {
        String admin = adminToken();
        String base = "corrida " + unique();
        List<String> variants = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            variants.add(caseVariant(base, i));
        }

        List<Integer> statuses = race(variants.stream()
                .map(name -> (java.util.concurrent.Callable<Integer>) () -> createCategory(admin, name).status())
                .toList());

        assertThat(count("SELECT COUNT(*) FROM category WHERE LOWER(name) = ?", base))
                .as("%s: categorias gravadas para '%s' (status das respostas: %s)", engine(), base, statuses)
                .isEqualTo(1);
        assertThat(statuses).as("só uma requisição cria a categoria").containsOnlyOnce(201);
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("Proposta: nomes de categoria que só diferem no acento são a mesma categoria → 409")
    void shouldRejectCategory_whenNameDiffersOnlyInAccent() {
        String admin = adminToken();
        String id = unique();
        expectStatus(createCategory(admin, "Elétricos " + id), 201, "categoria com acento");

        Response second = createCategory(admin, "Eletricos " + id);

        // O nome único existe para não repetir opções no filtro do catálogo; "Eletricos" ao lado de "Elétricos" repete
        assertThat(second.status())
                .as("%s: 'Eletricos %s' ao lado de 'Elétricos %s'; corpo: %s", engine(), id, id, second.body())
                .isEqualTo(409);
    }

    // Login pela aplicação angular sem exigir sucesso (o login() da base exige 200)
    private Response passwordLogin(String email, String password) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("username", email);
        form.add("password", password);
        EntityExchangeResult<String> result = client.post().uri("/oauth/token")
                .headers(headers -> headers.setBasicAuth("angular", angularSecret))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .returnResult(String.class);
        return new Response(result.getStatus().value(), result.getResponseBody());
    }

    // Alterna maiúsculas e minúsculas pelas letras do nome, de um jeito diferente para cada i
    private static String caseVariant(String base, int i) {
        StringBuilder builder = new StringBuilder();
        for (int c = 0; c < base.length(); c++) {
            char ch = base.charAt(c);
            builder.append(((i >> (c % 4)) & 1) == 1 ? Character.toUpperCase(ch) : ch);
        }
        return builder.toString();
    }

    // Larga todas as chamadas juntas e devolve os resultados na ordem
    private static <T> List<T> race(List<java.util.concurrent.Callable<T>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (java.util.concurrent.Callable<T> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
