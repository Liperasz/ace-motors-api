package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// GET /me/order-items/reviewable: os itens que o cliente ainda pode avaliar, com as mesmas regras do
// POST /me/order-items/{id}/review (pedido entregue do próprio cliente, item sem avaliação, conta ativa)
class ReviewableItemsTest extends DerivedReadTestSupport {

    @Test
    @DisplayName("Avaliáveis: só itens entregues e sem avaliação, filtrados pelo produto")
    void shouldListOnlyDeliveredItemsWithoutReview() {
        String admin = adminToken();
        Buyer buyer = newBuyer("avaliaveis");
        long product = newProduct(admin, "100.00");
        long otherProduct = newProduct(admin, "200.00");
        long delivered = orderItemId(deliveredOrder(admin, buyer, product));
        long deliveredOther = orderItemId(deliveredOrder(admin, buyer, otherProduct));
        long paidOnly = orderItemId(paidOrder(buyer, product, 1));

        assertThat(reviewable(buyer, "?productId=" + product)).containsExactly(delivered).doesNotContain(paidOnly);
        assertThat(reviewable(buyer, "")).containsExactlyInAnyOrder(delivered, deliveredOther);

        expectStatus(call(HttpMethod.POST, "/me/order-items/" + delivered + "/review", buyer.token(),
                "{\"rating\":5,\"comment\":\"Excelente\"}"), 201, "avaliação");
        assertThat(reviewable(buyer, "?productId=" + product)).as("depois de avaliar").isEmpty();
    }

    @Test
    @DisplayName("Avaliáveis: outro cliente não vê os itens; avaliação removida pela moderação continua contando")
    void shouldHideOtherClientsItems_andKeepModeratedItemsReviewed() {
        String admin = adminToken();
        Buyer owner = newBuyer("avaliaveis.dono");
        Buyer other = newBuyer("avaliaveis.outro");
        long product = newProduct(admin, "100.00");
        long item = orderItemId(deliveredOrder(admin, owner, product));

        assertThat(reviewable(other, "?productId=" + product)).isEmpty();

        long review = expectStatus(call(HttpMethod.POST, "/me/order-items/" + item + "/review", owner.token(),
                "{\"rating\":1,\"comment\":\"Ruim\"}"), 201, "avaliação").id();
        expectStatus(call(HttpMethod.DELETE, "/reviews/" + review, admin, "{\"reason\":\"Moderação\"}"),
                204, "moderação");

        assertThat(reviewable(owner, "?productId=" + product)).as("item com avaliação removida").isEmpty();
    }

    @Test
    @DisplayName("Avaliáveis: conta desativada pelo próprio cliente não avalia, então a lista vem vazia")
    void shouldReturnEmpty_whenAccountIsNotActive() {
        String admin = adminToken();
        Buyer buyer = newBuyer("avaliaveis.inativo");
        long product = newProduct(admin, "100.00");
        deliveredOrder(admin, buyer, product);
        assertThat(reviewable(buyer, "?productId=" + product)).hasSize(1);

        expectStatus(call(HttpMethod.DELETE, "/me", buyer.token(), null), 204, "desativação");

        assertThat(reviewable(buyer, "?productId=" + product)).isEmpty();
    }

    private List<Long> reviewable(Buyer buyer, String query) {
        JsonNode items = expectStatus(call(HttpMethod.GET, "/me/order-items/reviewable" + query, buyer.token(), null),
                200, "avaliáveis").json();
        List<Long> ids = new ArrayList<>();
        items.forEach(item -> ids.add(item.path("orderItemId").asLong()));
        return ids;
    }
}
