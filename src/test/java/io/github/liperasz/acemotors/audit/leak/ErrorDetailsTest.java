package io.github.liperasz.acemotors.audit.leak;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import io.github.liperasz.acemotors.service.CategoryService;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.Mockito.doThrow;

// Família F, detalhes internos nas respostas de erro. Cada cenário provoca um caminho diferente do
// ApiExceptionHandler: violação de chave estrangeira (banco), erro inesperado (500), JSON inválido,
// campo desconhecido, tipo errado na URL, ordenação inexistente, token inválido e recurso inexistente.
// Regras: "todo erro sai como [{userMessage, developerMessage}]; 500 com mensagem genérica e a pilha só no
// log" (CLAUDE.md) e I-15 (nenhum detalhe interno: pilha, SQL, schema)
class ErrorDetailsTest extends LeakTestSupport {

    private static final long UNEXPECTED_ID = 987654321L;

    @MockitoSpyBean
    private CategoryService categoryService;

    // Linha de pilha Java: "at pacote.Classe.metodo(Arquivo.java:123)"
    private static final Pattern STACK_FRAME = Pattern.compile("at [\\w.$]+\\([\\w$]+\\.java:\\d+\\)");

    private static final Pattern SQL = Pattern.compile(
            "(?i)(sql|constraint|foreign key|duplicate entry|\\bfk_|\\buk_|insert into|delete from|select .+ from"
                    + "|cannot delete or update a parent row)");

    // Nome qualificado de classe Java (pacote.Classe), ex.: java.lang.IllegalArgumentException
    private static final Pattern QUALIFIED_CLASS = Pattern.compile(
            "\\b(java|jakarta|org|tools|com|io)\\.[a-z0-9_]+(\\.[a-z0-9_]+)*\\.[A-Z]\\w*");

    private static final Pattern EXCEPTION_NAME = Pattern.compile("\\b\\w+(Exception|Error)\\b");

    @Test
    @DisplayName("I-15: violação de chave estrangeira não devolve SQL, constraint ou tabela")
    void shouldHideSqlDetails_whenForeignKeyBlocksDelete() {
        Response response = foreignKeyViolation();

        assertThat(response.status()).as("status").isEqualTo(400);
        assertThat(response.body()).as("motivo").contains(message("resource.operation-not-allowed"));
        assertThat(SQL.matcher(response.body()).find()).as("SQL/schema em: %s", response.body()).isFalse();
        assertThat(response.body()).as("nome de tabela").doesNotContain("product_category");
    }

    @Test
    @DisplayName("Erro inesperado (500): mensagem genérica, sem o texto nem a classe da exceção")
    void shouldAnswerGenericMessage_whenUnexpectedErrorHappens() {
        Response response = unexpectedError();

        // O cenário só vale como 500; se a API passar a validar a senha longa (400), é preciso outro gatilho
        assumeThat(response.status()).as("cenário de erro inesperado: %s", response.body()).isEqualTo(500);
        assertThat(response.body()).contains(message("error.unexpected"));
        assertThat(EXCEPTION_NAME.matcher(response.body()).find()).as("classe da exceção em: %s", response.body())
                .isFalse();
        assertThat(response.body()).as("texto interno da exceção").doesNotContain("72 bytes");
    }

    @Test
    @DisplayName("Senha acima de 72 bytes (limite do BCrypt) → 400 com mensagem do campo, não 500")
    void shouldRejectPasswordAbove72Bytes() {
        Response ascii = call(HttpMethod.POST, "/auth/register", null, "{\"name\":\"Senha Longa\",\"email\":\""
                + uniqueEmail("leak.long") + "\",\"password\":\"" + "a".repeat(73) + "\"}");
        // 40 letras acentuadas = 80 bytes
        Response accented = call(HttpMethod.POST, "/auth/register", null, "{\"name\":\"Senha Acentuada\",\"email\":\""
                + uniqueEmail("leak.accent") + "\",\"password\":\"" + "é".repeat(40) + "\"}");

        assertThat(ascii.status()).as(ascii.body()).isEqualTo(400);
        assertThat(accented.status()).as(accented.body()).isEqualTo(400);
        assertThat(ascii.body()).contains("72 bytes");
    }

    @Test
    @DisplayName("I-15: nenhuma resposta de erro traz pilha de execução")
    void shouldNotReturnStackTrace_inAnyErrorResponse() {
        List<String> violations = new ArrayList<>();
        errorResponses().forEach((scenario, response) -> {
            if (STACK_FRAME.matcher(response.body()).find() || response.body().contains("\tat ")) {
                violations.add(scenario + " → " + response.body());
            }
        });

        assertThat(violations).as("respostas com pilha").isEmpty();
    }

    @Test
    @DisplayName("I-15: nenhuma resposta de erro traz SQL ou nomes do schema")
    void shouldNotReturnSql_inAnyErrorResponse() {
        List<String> violations = new ArrayList<>();
        errorResponses().forEach((scenario, response) -> {
            if (SQL.matcher(response.body()).find()) {
                violations.add(scenario + " → " + response.body());
            }
        });

        assertThat(violations).as("respostas com SQL/schema").isEmpty();
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("Proposta F-01: nenhuma resposta de erro revela classes internas (pacotes, exceções, DTOs)")
    void shouldNotRevealInternalClassNames_inAnyErrorResponse() {
        List<String> violations = new ArrayList<>();
        errorResponses().forEach((scenario, response) -> {
            if (QUALIFIED_CLASS.matcher(response.body()).find() || EXCEPTION_NAME.matcher(response.body()).find()) {
                violations.add(scenario + " → " + response.body());
            }
        });

        assertThat(violations).as("respostas com nomes de classes internas").isEmpty();
    }

    // Um exemplo de cada caminho de erro; todos precisam ser respostas de erro de verdade
    private Map<String, Response> errorResponses() {
        String admin = adminToken();
        Map<String, Response> responses = new LinkedHashMap<>();
        responses.put("chave estrangeira", foreignKeyViolation());
        responses.put("erro inesperado", unexpectedError());
        responses.put("JSON malformado", call(HttpMethod.POST, "/categories", admin, "{\"name\":"));
        responses.put("campo desconhecido", call(HttpMethod.POST, "/categories", admin,
                "{\"name\":\"X" + UUID.randomUUID() + "\",\"extra\":1}"));
        responses.put("enum inválido", call(HttpMethod.PUT, "/products/1/status", admin,
                "{\"status\":\"QUALQUER\",\"notes\":\"x\"}"));
        responses.put("tipo errado na URL", call(HttpMethod.GET, "/products/abc", null, null));
        responses.put("ordenação inexistente", call(HttpMethod.GET, "/products?sort=naoExiste", null, null));
        responses.put("token inválido", call(HttpMethod.GET, "/me", "eyJhbGciOiJIUzI1NiJ9.e30.invalida", null));
        responses.put("recurso inexistente", call(HttpMethod.GET, "/products/999999999", null, null));
        responses.forEach((scenario, response) -> assertThat(response.status())
                .as("cenário %s precisa ser erro: %s", scenario, response.body()).isGreaterThanOrEqualTo(400));
        return responses;
    }

    // Categoria usada por um produto: a exclusão bate na chave estrangeira de product_category
    private Response foreignKeyViolation() {
        String admin = adminToken();
        long categoryId = expectStatus(call(HttpMethod.POST, "/categories", admin,
                "{\"name\":\"FK " + UUID.randomUUID().toString().substring(0, 8) + "\",\"group\":\"TECHNOLOGY\"}"), 201, "categoria").id();
        expectStatus(call(HttpMethod.POST, "/products", admin, "{\"name\":\"Produto FK\",\"price\":"
                + new BigDecimal("10.00") + ",\"categoryIds\":[" + categoryId + "]}"), 201, "produto");
        return call(HttpMethod.DELETE, "/categories/" + categoryId, admin, null);
    }

    // Erro que a API não prevê: o service de categorias falha com uma mensagem interna (só para este id)
    private Response unexpectedError() {
        doThrow(new IllegalArgumentException("password cannot be more than 72 bytes"))
                .when(categoryService).findById(UNEXPECTED_ID);
        return call(HttpMethod.GET, "/categories/" + UNEXPECTED_ID, null, null);
    }
}
