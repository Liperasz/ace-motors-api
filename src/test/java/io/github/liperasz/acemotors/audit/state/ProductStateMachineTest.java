package io.github.liperasz.acemotors.audit.state;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Máquina de estado do produto: ACTIVE, INACTIVE e OUT_OF_STOCK, qualquer troca pelo administrador,
// sempre com histórico; o mesmo status → 400 status.unchanged
class ProductStateMachineTest extends StateTestSupport {

    private static final List<String> STATES = List.of("ACTIVE", "INACTIVE", "OUT_OF_STOCK");

    private Response setStatus(String token, long productId, String status) {
        return call(HttpMethod.PUT, "/products/" + productId + "/status", token,
                "{\"status\":\"" + status + "\",\"notes\":\"teste de transição\"}");
    }

    private long productIn(String state) {
        String admin = adminToken();
        long id = expectStatus(call(HttpMethod.POST, "/products", admin,
                "{\"name\":\"Produto " + UUID.randomUUID() + "\",\"price\":1000.00,\"categoryIds\":[1]}"),
                201, "produto").id();
        if (!state.equals("ACTIVE")) {
            expectStatus(setStatus(admin, id, state), 200, "montagem do status");
        }
        assertThat(status(id)).isEqualTo(state);
        return id;
    }

    private String status(long productId) {
        return jdbc.queryForObject("SELECT status FROM product WHERE id = ?", String.class, productId);
    }

    private List<Map<String, Object>> history(long productId) {
        return jdbc.queryForList("""
                SELECT previous_status, new_status, changed_by_id FROM product_status_history
                WHERE product_id = ? ORDER BY id""", productId);
    }

    static Stream<Arguments> matrix() {
        List<Arguments> cells = new ArrayList<>();
        for (String from : STATES) {
            for (String to : STATES) {
                cells.add(Arguments.of(from, to));
            }
        }
        return cells.stream();
    }

    @ParameterizedTest(name = "{0} → {1}")
    @MethodSource("matrix")
    @DisplayName("Produto: matriz N×N do administrador (PUT /products/{id}/status)")
    void adminTransitionMatrix(String from, String to) {
        long productId = productIn(from);
        int historyBefore = history(productId).size();

        Response response = setStatus(adminToken(), productId, to);

        if (from.equals(to)) {
            assertThat(status(productId)).isEqualTo(from);
            assertThat(history(productId)).as("nenhum histórico novo").hasSize(historyBefore);
            assertError(response, 400, "status.unchanged");
            return;
        }
        assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(200);
        assertThat(status(productId)).isEqualTo(to);
        List<Map<String, Object>> rows = history(productId);
        assertThat(rows).hasSize(historyBefore + 1);
        assertThat(rows.get(rows.size() - 1)).containsEntry("previous_status", from).containsEntry("new_status", to);
        assertThat(((Number) rows.get(rows.size() - 1).get("changed_by_id")).longValue()).isEqualTo(adminId());
    }

    @Test
    @DisplayName("Produto: ator errado — o cliente não muda o status (403, nada muda)")
    void clientCannotChangeProductStatus() {
        long productId = productIn("ACTIVE");
        Buyer buyer = newBuyer("product-actor");
        int historyBefore = history(productId).size();

        Response response = setStatus(buyer.token(), productId, "INACTIVE");

        assertThat(status(productId)).isEqualTo("ACTIVE");
        assertThat(history(productId)).hasSize(historyBefore);
        assertError(response, 403, "auth.forbidden");
        // Controle: a mesma requisição pelo administrador muda o status
        expectStatus(setStatus(adminToken(), productId, "INACTIVE"), 200, "controle");
    }
}
