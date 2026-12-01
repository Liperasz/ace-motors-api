package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Paginação e ordenação com valores absurdos. Regra (CLAUDE.md, seção de erros): parâmetro inválido → 400
// parameter.invalid; 500 é só para erro inesperado. Logo, nenhum valor de page/size/sort pode dar 500:
// ou a API corrige para uma página válida (200), ou recusa com 400
class PaginationAbuseTest extends AbuseTestSupport {

    private String admin;

    private String clientToken;

    @BeforeEach
    void tokens() {
        admin = adminToken();
        clientToken = login(newClient("page"), PASSWORD);
    }

    // Listagens paginadas de cada área: pública com Criteria API, pública simples, cliente e administração
    static Stream<Arguments> listings() {
        return Stream.of(
                Arguments.of("/products", "none"),
                Arguments.of("/categories", "none"),
                Arguments.of("/products/1/reviews", "none"),
                Arguments.of("/me/orders", "client"),
                Arguments.of("/orders", "admin"),
                Arguments.of("/clients", "admin"),
                Arguments.of("/coupons", "admin"));
    }

    static Stream<Arguments> absurdPages() {
        return listings().flatMap(listing -> Stream.of(
                        "page=2147483647", "page=2147483647&size=2000", "page=1073741824&size=2",
                        "page=99999999999", "page=-1", "size=-5", "size=0", "size=99999999999",
                        "page=abc", "size=1e9")
                .map(query -> Arguments.of(listing.get()[0], listing.get()[1], query)));
    }

    @ParameterizedTest(name = "{0}?{2}")
    @MethodSource("absurdPages")
    @DisplayName("Paginação absurda nunca dá 500: página válida (200) ou 400 parameter.invalid")
    void shouldNeverFail_whenPageParametersAreAbsurd(String path, String who, String query) {
        Response response = call(HttpMethod.GET, path + "?" + query, token(who), null);

        if (response.status() == 200) {
            assertThat(page(response).get("content").isArray()).as("corpo paginado: %s", response.body()).isTrue();
        } else {
            assertError(response, 400, "parameter.invalid");
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("listings")
    @Tag("proposed-rule")
    @DisplayName("Paginação: size enorme não devolve tudo de uma vez (teto de 2000 itens por página)")
    void shouldCapPageSize_whenSizeIsHuge(String path, String who) {
        Response response = call(HttpMethod.GET, path + "?size=1000000", token(who), null);

        assertThat(response.status()).as("status; corpo: %s", response.body()).isEqualTo(200);
        assertThat(page(response).get("page").get("size").asInt()).as("tamanho efetivo da página")
                .isLessThanOrEqualTo(2000);
    }

    @ParameterizedTest(name = "sort={0}")
    @ValueSource(strings = {
            "orderItem.order.client.passwordHash", "orderItem.order.client.email",
            "orderItem.order.client.name", "orderItem.order.total"})
    @DisplayName("Ordenação: a listagem pública de avaliações não ordena por dados do comprador (oráculo de dados)")
    void shouldRejectSort_whenPublicReviewsSortByBuyerData(String sort) {
        Response response = call(HttpMethod.GET, "/products/1/reviews?sort=" + sort, null, null);

        assertError(response, 400, "parameter.invalid");
    }

    static Stream<Arguments> badSorts() {
        return listings().flatMap(listing -> Stream.of(
                        "nonexistent", "name;DROP TABLE person", "id' OR 1=1", "id,asc,extra", "1")
                .map(sort -> Arguments.of(listing.get()[0], listing.get()[1], sort)));
    }

    @ParameterizedTest(name = "{0}?sort={2}")
    @MethodSource("badSorts")
    @DisplayName("Ordenação: propriedade inexistente ou com SQL dá 400 parameter.invalid")
    void shouldRejectSort_whenPropertyIsUnknownOrInjected(String path, String who, String sort) {
        Response response = call(HttpMethod.GET, path + "?sort=" + sort, token(who), null);

        assertError(response, 400, "parameter.invalid");
        assertThat(count("SELECT COUNT(*) FROM person")).as("tabela person intacta").isPositive();
    }

    // As avaliações de um produto vêm embrulhadas ({productId, averageRating, reviews: {content, page}})
    private static tools.jackson.databind.JsonNode page(Response response) {
        tools.jackson.databind.JsonNode json = response.json();
        return json.has("reviews") ? json.get("reviews") : json;
    }

    private String token(String who) {
        return switch (who) {
            case "admin" -> admin;
            case "client" -> clientToken;
            default -> null;
        };
    }
}
