package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Catálogo: as categorias se dividem em tipos de veículo e tecnologias, e o filtro combina várias categorias
class CatalogCategoryFilterTest extends DerivedReadTestSupport {

    @Test
    @DisplayName("Categorias: o seed separa tipos de veículo (1, 5–9) de tecnologias (2–4)")
    void shouldListCategoriesByGroup() {
        JsonNode vehicles = expectStatus(call(HttpMethod.GET,
                "/categories?group=VEHICLE_TYPE&size=50&sort=displayOrder", null, null), 200, "tipos").json();
        JsonNode technologies = expectStatus(call(HttpMethod.GET,
                "/categories?group=TECHNOLOGY&size=50", null, null), 200, "tecnologias").json();

        assertThat(ids(vehicles)).contains(1L, 5L, 6L, 7L, 8L, 9L).doesNotContain(2L, 3L, 4L);
        assertThat(ids(technologies)).contains(2L, 3L, 4L).doesNotContain(1L, 5L);
        vehicles.path("content").forEach(category -> assertThat(category.path("group").asString())
                .isEqualTo("VEHICLE_TYPE"));
        assertThat(vehicles.path("content").get(0).path("id").asLong()).as("Carros abre a faixa").isEqualTo(1L);
    }

    @Test
    @DisplayName("Categorias: grupo inexistente na URL → 400")
    void shouldRejectUnknownGroup() {
        expectStatus(call(HttpMethod.GET, "/categories?group=PLANETS", null, null), 400, "grupo inválido");
    }

    @Test
    @DisplayName("Categorias: cadastro sem grupo → 400; com grupo e ordem → 201 com os dois na resposta")
    void shouldRequireGroup_onCreate() {
        String admin = adminToken();
        expectStatus(call(HttpMethod.POST, "/categories", admin, "{\"name\":\"" + unique("Sem grupo") + "\"}"),
                400, "sem grupo");

        JsonNode created = expectStatus(call(HttpMethod.POST, "/categories", admin,
                "{\"name\":\"" + unique("Tipo") + "\",\"group\":\"VEHICLE_TYPE\",\"displayOrder\":7}"),
                201, "com grupo").json();
        assertThat(created.path("group").asString()).isEqualTo("VEHICLE_TYPE");
        assertThat(created.path("displayOrder").asInt()).isEqualTo(7);
    }

    @Test
    @DisplayName("Produtos: ?categoryId repetido exige todas as categorias (E), com o total da página certo")
    void shouldFilterProductsByAllCategories() {
        String admin = adminToken();
        long vehicle = newCategory(admin);
        long technology = newCategory(admin);
        long both = newProduct(admin, "1000.00", vehicle, technology);
        long onlyVehicle = newProduct(admin, "1000.00", vehicle);
        long onlyTechnology = newProduct(admin, "1000.00", technology);

        JsonNode single = expectStatus(call(HttpMethod.GET, "/products?categoryId=" + vehicle, null, null),
                200, "uma categoria").json();
        assertThat(ids(single)).containsExactlyInAnyOrder(both, onlyVehicle);

        for (String uri : List.of("/products?categoryId=" + vehicle + "&categoryId=" + technology,
                "/products?summary&categoryId=" + vehicle + "&categoryId=" + technology)) {
            JsonNode page = expectStatus(call(HttpMethod.GET, uri, null, null), 200, uri).json();
            assertThat(ids(page)).as(uri).containsExactly(both).doesNotContain(onlyTechnology);
            assertThat(page.path("page").path("totalElements").asLong()).as("total de " + uri).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("Produtos: seed com Motos + Elétricos devolve só a moto elétrica (14)")
    void shouldCombineVehicleTypeAndTechnology_inSeed() {
        JsonNode page = expectStatus(call(HttpMethod.GET, "/products?categoryId=5&categoryId=2", null, null),
                200, "motos elétricas").json();

        assertThat(ids(page)).contains(14L).doesNotContain(9L);
    }

    private static List<Long> ids(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.path("content").forEach(item -> ids.add(item.path("id").asLong()));
        return ids;
    }
}
