package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Média e contagem de avaliações recalculadas depois de edição e exclusão, iguais em todas as leituras:
// detalhe do produto, catálogo resumido e lista de avaliações do produto
class ReviewRatingTest extends DerivedReadTestSupport {

    // O que as três leituras dizem sobre a avaliação do produto
    private record Rating(JsonNode detailAverage, long detailCount, JsonNode summaryAverage, long summaryCount,
                          JsonNode listAverage, List<Long> listedIds) {

    }

    private record Reviewed(Buyer buyer, long orderItemId, long reviewId) {

    }

    private Reviewed review(String admin, long productId, int rating) {
        Buyer buyer = newBuyer("avaliador");
        long itemId = orderItemId(deliveredOrder(admin, buyer, productId));
        long reviewId = expectStatus(call(HttpMethod.POST, "/me/order-items/" + itemId + "/review", buyer.token(),
                "{\"rating\":" + rating + ",\"comment\":\"Comentário\"}"), 201, "avaliação").id();
        return new Reviewed(buyer, itemId, reviewId);
    }

    private Rating rating(long productId) {
        JsonNode detail = expectStatus(call(HttpMethod.GET, "/products/" + productId, null, null),
                200, "detalhe").json();

        String name = URLEncoder.encode(productName(productId), StandardCharsets.UTF_8);
        JsonNode catalog = expectStatus(call(HttpMethod.GET, "/products?summary&name=" + name, null, null),
                200, "catálogo").json().get("content");
        JsonNode summary = null;
        for (JsonNode row : catalog) {
            if (row.get("id").asLong() == productId) {
                summary = row;
            }
        }
        assertThat(summary).as("produto %d no catálogo resumido", productId).isNotNull();

        JsonNode list = expectStatus(call(HttpMethod.GET, "/products/" + productId + "/reviews?size=50", null, null),
                200, "lista de avaliações").json();
        List<Long> ids = new ArrayList<>();
        list.get("reviews").get("content").forEach(review -> ids.add(review.get("id").asLong()));

        return new Rating(detail.get("averageRating"), detail.get("reviewCount").asLong(),
                summary.get("averageRating"), summary.get("reviewCount").asLong(),
                list.get("averageRating"), ids);
    }

    private static void assertRating(Rating rating, double average, long count) {
        assertThat(rating.detailAverage().asDouble()).as("média no detalhe").isEqualTo(average);
        assertThat(rating.summaryAverage().asDouble()).as("média no catálogo").isEqualTo(average);
        assertThat(rating.listAverage().asDouble()).as("média na lista de avaliações").isEqualTo(average);
        assertThat(rating.detailCount()).as("contagem no detalhe").isEqualTo(count);
        assertThat(rating.summaryCount()).as("contagem no catálogo").isEqualTo(count);
        assertThat(rating.listedIds()).as("avaliações listadas").hasSize((int) count);
    }

    @Test
    @DisplayName("Avaliações: a média muda em todas as leituras depois que o autor edita a nota")
    void shouldRecalculateAverage_afterEdit() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        review(admin, productId, 4);
        Reviewed low = review(admin, productId, 2);
        assertRating(rating(productId), 3.0, 2);

        expectStatus(call(HttpMethod.PUT, "/me/reviews/" + low.reviewId(), low.buyer().token(),
                "{\"rating\":5,\"comment\":\"Mudei de ideia\"}"), 200, "edição");

        assertRating(rating(productId), 4.5, 2);
    }

    @Test
    @DisplayName("Avaliações: a exclusão pelo autor tira a nota da média, da contagem e da lista, e libera o item")
    void shouldRecalculate_afterOwnerDeletes() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        review(admin, productId, 5);
        Reviewed removed = review(admin, productId, 1);

        expectStatus(call(HttpMethod.DELETE, "/me/reviews/" + removed.reviewId(), removed.buyer().token(), null),
                204, "exclusão");

        Rating rating = rating(productId);
        assertRating(rating, 5.0, 1);
        assertThat(rating.listedIds()).as("avaliações listadas").doesNotContain(removed.reviewId());
        JsonNode order = expectStatus(call(HttpMethod.GET, "/orders/"
                + jdbc.queryForObject("SELECT order_id FROM order_item WHERE id = ?", Long.class, removed.orderItemId()),
                admin, null), 200, "pedido").json();
        assertThat(order.get("items").get(0).get("reviewId").isNull()).as("reviewId do item depois da exclusão").isTrue();
    }

    @Test
    @DisplayName("Avaliações: sem nenhuma avaliação restante, a média volta a null e a contagem a 0")
    void shouldResetToNull_afterLastReviewIsDeleted() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        Reviewed only = review(admin, productId, 3);

        expectStatus(call(HttpMethod.DELETE, "/me/reviews/" + only.reviewId(), only.buyer().token(), null),
                204, "exclusão");

        Rating rating = rating(productId);
        assertThat(rating.detailAverage().isNull()).as("média no detalhe: %s", rating.detailAverage()).isTrue();
        assertThat(rating.summaryAverage().isNull()).as("média no catálogo: %s", rating.summaryAverage()).isTrue();
        assertThat(rating.listAverage().isNull()).as("média na lista: %s", rating.listAverage()).isTrue();
        assertThat(rating.detailCount()).as("contagem no detalhe").isZero();
        assertThat(rating.summaryCount()).as("contagem no catálogo").isZero();
        assertThat(rating.listedIds()).as("avaliações listadas").isEmpty();
    }

    @Test
    @DisplayName("R-14: avaliação removida pela moderação sai da média, da contagem e da lista pública")
    void shouldLeaveModeratedReviewOutOfRating() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        review(admin, productId, 4);
        Reviewed moderated = review(admin, productId, 1);

        expectStatus(call(HttpMethod.DELETE, "/reviews/" + moderated.reviewId(), admin,
                "{\"reason\":\"Moderação de teste\"}"), 204, "moderação");

        Rating rating = rating(productId);
        assertRating(rating, 4.0, 1);
        assertThat(rating.listedIds()).as("avaliações listadas").doesNotContain(moderated.reviewId());
    }

    @Test
    @DisplayName("R-14: item com avaliação removida pela moderação continua avaliado (nova avaliação → 409)")
    void shouldKeepItemReviewed_afterModeration() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        Reviewed moderated = review(admin, productId, 1);
        expectStatus(call(HttpMethod.DELETE, "/reviews/" + moderated.reviewId(), admin,
                "{\"reason\":\"Moderação de teste\"}"), 204, "moderação");

        Response again = call(HttpMethod.POST, "/me/order-items/" + moderated.orderItemId() + "/review",
                moderated.buyer().token(), "{\"rating\":1,\"comment\":\"De novo\"}");

        assertThat(again.status()).as("nova avaliação do item moderado: %s", again.body()).isEqualTo(409);
        assertThat(rating(productId).detailCount()).as("contagem depois da tentativa").isZero();
    }

    @Test
    @DisplayName("R-14: a remoção pela moderação guarda quem removeu, quando e o motivo, e some do público")
    void shouldKeepModerationRecord_whenReviewIsRemoved() {
        String admin = adminToken();
        Reviewed moderated = review(admin, newProduct(admin, "100.00"), 2);

        expectStatus(call(HttpMethod.DELETE, "/reviews/" + moderated.reviewId(), admin,
                "{\"reason\":\"Conteúdo ofensivo\"}"), 204, "moderação");

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT removed_at, removed_by_id, removal_reason FROM review WHERE id = ?", moderated.reviewId());
        assertThat(row.get("removed_at")).isNotNull();
        assertThat(((Number) row.get("removed_by_id")).longValue()).isEqualTo(1L);
        assertThat(row.get("removal_reason")).isEqualTo("Conteúdo ofensivo");
        assertThat(call(HttpMethod.GET, "/reviews/" + moderated.reviewId(), null, null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("R-14: remover sem motivo → 400 e a avaliação continua publicada")
    void shouldRequireReason_whenModerating() {
        String admin = adminToken();
        Reviewed reviewed = review(admin, newProduct(admin, "100.00"), 3);

        Response response = call(HttpMethod.DELETE, "/reviews/" + reviewed.reviewId(), admin, "{\"reason\":\" \"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(call(HttpMethod.GET, "/reviews/" + reviewed.reviewId(), null, null).status()).isEqualTo(200);
    }
}
