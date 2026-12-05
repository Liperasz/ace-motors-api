package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Ordem estável na paginação: percorrer as páginas 0, 1, 2... nunca repete nem pula uma linha. Para isso o ORDER BY
// precisa ser total: sem "sort" a API ordena por id e, com "sort", acrescenta o id como último critério de desempate
class StablePaginationOrderTest extends AbuseTestSupport {

    private static final int PAGE_SIZE = 4;

    private String admin;

    @BeforeEach
    void token() {
        admin = adminToken();
    }

    // Percorre todas as páginas e devolve os ids na ordem em que chegaram
    private List<Long> walk(String path, String bearer) {
        List<Long> ids = new ArrayList<>();
        String separator = path.contains("?") ? "&" : "?";
        for (int page = 0; page < 200; page++) {
            Response response = call(HttpMethod.GET, path + separator + "size=" + PAGE_SIZE + "&page=" + page,
                    bearer, null);
            assertThat(response.status()).as("%s página %d: %s", path, page, response.body()).isEqualTo(200);
            JsonNode json = response.json();
            JsonNode body = json.has("reviews") ? json.get("reviews") : json;
            body.get("content").forEach(item -> ids.add(item.get("id").asLong()));
            if (body.get("content").isEmpty() || ids.size() >= body.get("page").get("totalElements").asInt()) {
                break;
            }
        }
        return ids;
    }

    private static void assertEachOnce(List<Long> ids) {
        assertThat(ids).as("cada id aparece uma única vez nas páginas").doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("Categorias: sort=group,displayOrder com valores iguais percorre cada categoria uma vez, desempatando por id")
    void shouldWalkEveryCategoryOnce_whenSortValuesTie() {
        for (int i = 0; i < 30; i++) {
            jdbc.update("INSERT INTO category (name, category_group, display_order) VALUES (?, 'TECHNOLOGY', NULL)",
                    "Empate " + UUID.randomUUID());
        }

        List<Long> ids = walk("/categories?sort=group,displayOrder", null);

        assertEachOnce(ids);
        assertThat(ids).as("todas as categorias").hasSize(count("SELECT COUNT(*) FROM category"));
        List<Long> tied = jdbc.queryForList(
                "SELECT id FROM category WHERE category_group = 'TECHNOLOGY' AND display_order IS NULL ORDER BY id",
                Long.class);
        assertThat(ids.stream().filter(tied::contains).toList()).as("empatadas saem em ordem de id").isEqualTo(tied);
    }

    @Test
    @DisplayName("Categorias: sem sort a ordem é por id crescente")
    void shouldOrderById_whenCategoriesHaveNoSort() {
        List<Long> ids = walk("/categories", null);

        assertEachOnce(ids);
        assertThat(ids).isSorted();
    }

    @Test
    @DisplayName("Categorias: o desempate acompanha a direção do último critério (sort=group,desc → id decrescente)")
    void shouldTieBreakInSameDirection_whenSortIsDescending() {
        List<Long> ids = walk("/categories?sort=group,desc&sort=displayOrder,desc", null);

        assertEachOnce(ids);
        List<Long> expected = jdbc.queryForList(
                "SELECT id FROM category ORDER BY category_group DESC, display_order DESC, id DESC", Long.class);
        assertThat(ids).isEqualTo(expected);
    }

    @Test
    @DisplayName("Clientes (admin): sort por coluna repetida (status) percorre todos uma vez, empates por id")
    void shouldWalkEveryClientOnce_whenSortColumnIsNotUnique() {
        for (int i = 0; i < 9; i++) {
            newClient("page");
        }

        List<Long> ids = walk("/clients?sort=status", admin);

        assertEachOnce(ids);
        assertThat(ids).hasSize(count("SELECT COUNT(*) FROM client"));
        assertThat(ids).as("todos ACTIVE ou não, o id desempata dentro de cada status").isNotEmpty();
        List<Long> expected = jdbc.queryForList(
                "SELECT id FROM client ORDER BY status, id", Long.class);
        assertThat(ids).isEqualTo(expected);
    }

    @Test
    @DisplayName("Endereços do cliente: sem sort, ordem por id crescente em todas as páginas")
    void shouldOrderAddressesById_whenNoSort() {
        String email = newClient("addr");
        long personId = personId(email);
        for (int i = 0; i < 11; i++) {
            jdbc.update("INSERT INTO address (person_id, street, number, neighborhood, city, state, zip_code, active,"
                    + " created_at) VALUES (?, 'Rua', '1', 'Centro', 'Curitiba', 'PR', '80000000', 1, '2030-01-01')",
                    personId);
        }

        List<Long> ids = walk("/me/addresses", login(email, PASSWORD));

        assertEachOnce(ids);
        assertThat(ids).hasSize(11).isSorted();
    }

    @Test
    @DisplayName("Formas de pagamento salvas: sem sort, ordem por id crescente em todas as páginas")
    void shouldOrderSavedPaymentMethodsById_whenNoSort() {
        String email = newClient("card");
        long personId = personId(email);
        for (int i = 0; i < 9; i++) {
            jdbc.update("INSERT INTO saved_payment_method (client_id, type, nickname, masked_data, created_at)"
                    + " VALUES (?, 'CREDIT_CARD', 'Cartão', '**** 1234', '2030-01-01')", personId);
        }

        List<Long> ids = walk("/me/payment-methods", login(email, PASSWORD));

        assertEachOnce(ids);
        assertThat(ids).hasSize(9).isSorted();
    }

    @Test
    @DisplayName("Histórico de status: mais novo primeiro e, com a mesma data, id decrescente, sem repetir nem pular")
    void shouldWalkHistoryNewestFirst_whenUpdateTimesTie() {
        List<Long> inserted = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            jdbc.update("INSERT INTO product_status_history (product_id, changed_by_id, previous_status, new_status,"
                    + " update_notes, update_time) VALUES (1, 1, 'ACTIVE', 'INACTIVE', 'empate', '2099-01-01 00:00:00')");
            inserted.add(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
        }

        List<Long> ids = walk("/products/1/status-history", admin);

        assertEachOnce(ids);
        assertThat(ids).hasSize(count("SELECT COUNT(*) FROM product_status_history WHERE product_id = 1"));
        List<Long> newestFirst = new ArrayList<>(inserted);
        newestFirst.sort(java.util.Comparator.reverseOrder());
        assertThat(ids.subList(0, inserted.size())).as("os empatados mais novos, por id decrescente")
                .isEqualTo(newestFirst);
    }

    @ParameterizedTest(name = "sort={0}")
    @ValueSource(strings = {"id", "rating", "createdAt", "rating,desc", "createdAt,desc&sort=rating"})
    @DisplayName("Avaliações públicas: continuam aceitando id, rating e createdAt, e o id desempata")
    void shouldAcceptPublicReviewSorts(String sort) {
        Response response = call(HttpMethod.GET, "/products/1/reviews?sort=" + sort, null, null);

        assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(200);
    }

    @ParameterizedTest(name = "sort={0}")
    @ValueSource(strings = {"comment", "orderItem.order.total", "removalReason", "id,asc&sort=comment"})
    @DisplayName("Avaliações públicas: outros campos continuam recusados (400 parameter.invalid)")
    void shouldStillRejectOtherReviewSorts(String sort) {
        assertError(call(HttpMethod.GET, "/products/1/reviews?sort=" + sort, null, null), 400, "parameter.invalid");
    }

    @Test
    @DisplayName("Ordenação inexistente continua dando 400 parameter.invalid com o desempate por id")
    void shouldStillRejectUnknownSort() {
        assertError(call(HttpMethod.GET, "/categories?sort=nonexistent", null, null), 400, "parameter.invalid");
        assertError(call(HttpMethod.GET, "/coupons?sort=nonexistent", admin, null), 400, "parameter.invalid");
    }

    @Test
    @DisplayName("Pedidos: sem sort continuam do mais novo para o mais antigo")
    void shouldKeepNewestFirst_whenOrdersHaveNoSort() {
        Response response = call(HttpMethod.GET, "/orders?size=50", admin, null);

        assertThat(response.status()).isEqualTo(200);
        List<Long> ids = new ArrayList<>();
        response.json().get("content").forEach(item -> ids.add(item.get("id").asLong()));
        List<Long> expected = jdbc.queryForList(
                "SELECT id FROM orders ORDER BY created_at DESC, id DESC LIMIT 50", Long.class);
        assertThat(ids).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/products/1/status-history", "/clients/2/status-history"})
    @DisplayName("Históricos de status: a ordem é fixa (mais novo primeiro) e o sort enviado é ignorado")
    void shouldIgnoreSort_whenListHasFixedOrder(String path) {
        Response plain = call(HttpMethod.GET, path + "?size=50", admin, null);
        Response reversed = call(HttpMethod.GET, path + "?size=50&sort=updateTime,asc", admin, null);
        Response unknown = call(HttpMethod.GET, path + "?size=50&sort=nonexistent", admin, null);

        assertThat(plain.status()).isEqualTo(200);
        assertThat(reversed.status()).as("corpo: %s", reversed.body()).isEqualTo(200);
        assertThat(unknown.status()).as("corpo: %s", unknown.body()).isEqualTo(200);
        assertThat(reversed.json().get("content")).isEqualTo(plain.json().get("content"));
        assertThat(unknown.json().get("content")).isEqualTo(plain.json().get("content"));
    }
}
