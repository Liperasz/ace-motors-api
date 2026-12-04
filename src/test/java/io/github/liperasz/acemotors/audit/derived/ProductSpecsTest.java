package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

// Ficha técnica do produto (lista ordenada de rótulo e valor), descrição longa e modelo de especificações da categoria
class ProductSpecsTest extends DerivedReadTestSupport {

    @Test
    @DisplayName("Specs: o produto guarda a ficha na ordem enviada, e o PUT substitui a lista inteira")
    void shouldKeepOrder_andReplaceOnUpdate() {
        String admin = adminToken();
        String name = unique("Ficha");
        JsonNode created = expectStatus(call(HttpMethod.POST, "/products", admin, product(name,
                "[{\"label\":\"Potência\",\"value\":\"1.000 cv\"},{\"label\":\"0-100 km/h\",\"value\":\"2,5 s\"},"
                        + "{\"label\":\"Velocidade máxima\",\"value\":\"350 km/h\"}]")), 201, "cadastro").json();

        assertThat(labels(created)).containsExactly("Potência", "0-100 km/h", "Velocidade máxima");
        assertThat(created.path("longDescription").asString()).isEqualTo("Texto longo do " + name);

        long id = created.path("id").asLong();
        expectStatus(call(HttpMethod.PUT, "/products/" + id, admin, product(name,
                "[{\"label\":\"Autonomia\",\"value\":\"500 km\"},{\"label\":\"Potência\",\"value\":\"1.100 cv\"}]")),
                200, "atualização");

        JsonNode read = expectStatus(call(HttpMethod.GET, "/products/" + id, null, null), 200, "leitura").json();
        assertThat(labels(read)).containsExactly("Autonomia", "Potência");
        assertThat(read.path("specs").get(1).path("value").asString()).isEqualTo("1.100 cv");
        assertThat(count("SELECT COUNT(*) FROM product_spec WHERE product_id = ?", id)).isEqualTo(2);
    }

    @Test
    @DisplayName("Specs: mais de 30 linhas ou rótulo em branco → 400")
    void shouldRejectInvalidSpecs() {
        String admin = adminToken();
        String tooMany = IntStream.range(0, 31)
                .mapToObj(i -> "{\"label\":\"Item " + i + "\",\"value\":\"" + i + "\"}")
                .collect(Collectors.joining(",", "[", "]"));

        expectStatus(call(HttpMethod.POST, "/products", admin, product(unique("Muitas"), tooMany)), 400, "31 specs");
        Response blank = expectStatus(call(HttpMethod.POST, "/products", admin,
                product(unique("Branco"), "[{\"label\":\" \",\"value\":\"1\"}]")), 400, "rótulo em branco");
        assertThat(blank.body()).contains("Rótulo");
    }

    @Test
    @DisplayName("Specs: o seed traz a ficha e a descrição longa do Ace Voltage R")
    void shouldExposeSeedSpecs() {
        JsonNode product = expectStatus(call(HttpMethod.GET, "/products/1", null, null), 200, "produto 1").json();

        assertThat(labels(product)).contains("Potência", "0-100 km/h", "Velocidade máxima");
        assertThat(product.path("longDescription").asString()).isNotBlank();
    }

    @Test
    @DisplayName("Modelo de specs: público, vem do seed e é trocado pelo PUT da categoria")
    void shouldServeAndReplaceSpecTemplate() {
        JsonNode cars = expectStatus(call(HttpMethod.GET, "/categories/1/spec-template", null, null), 200, "Carros")
                .json();
        assertThat(cars.get(0).asString()).isEqualTo("Potência");

        String admin = adminToken();
        String name = unique("Modelo");
        long id = expectStatus(call(HttpMethod.POST, "/categories", admin, "{\"name\":\"" + name
                + "\",\"group\":\"VEHICLE_TYPE\",\"specTemplate\":[\"Alcance\",\"Passageiros\"]}"), 201, "cadastro").id();
        expectStatus(call(HttpMethod.PUT, "/categories/" + id, admin, "{\"name\":\"" + name
                + "\",\"group\":\"VEHICLE_TYPE\",\"specTemplate\":[\"Passageiros\",\"Teto\",\"Alcance\"]}"), 200, "troca");

        JsonNode template = expectStatus(call(HttpMethod.GET, "/categories/" + id + "/spec-template", null, null),
                200, "modelo").json();
        List<String> labels = new ArrayList<>();
        template.forEach(label -> labels.add(label.asString()));
        assertThat(labels).containsExactly("Passageiros", "Teto", "Alcance");
        expectStatus(call(HttpMethod.GET, "/categories/999999/spec-template", null, null), 404, "inexistente");
    }

    private static String product(String name, String specs) {
        return "{\"name\":\"" + name + "\",\"price\":1000.00,\"categoryIds\":[1],"
                + "\"longDescription\":\"Texto longo do " + name + "\",\"specs\":" + specs + "}";
    }

    private static List<String> labels(JsonNode product) {
        List<String> labels = new ArrayList<>();
        product.path("specs").forEach(spec -> labels.add(spec.path("label").asString()));
        return labels;
    }

    private long count(String sql, long id) {
        return jdbc.queryForObject(sql, Long.class, id);
    }
}
