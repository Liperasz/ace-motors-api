package io.github.liperasz.acemotors.audit.concurrency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.http.HttpMethod;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// O mesmo item de pedido entregue avaliado várias vezes ao mesmo tempo
class ReviewRaceTest extends ConcurrencyTestSupport {

    @RepeatedTest(ROUNDS)
    @DisplayName("I-18: 10 avaliações simultâneas do mesmo item → uma avaliação, as outras 409 review.already-exists")
    void sameItemReviewedOnlyOnce() {
        OrderFixture order = awaitingOrder("review-race");
        expectStatus(payByCard(order.buyer(), order.orderId()), 201, "pagamento");
        expectStatus(changeOrderStatus(order.orderId(), "SHIPPED"), 200, "envio");
        expectStatus(changeOrderStatus(order.orderId(), "DELIVERED"), 200, "entrega");
        long itemId = jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, order.orderId());

        List<Response> responses = race(THREADS, i -> call(HttpMethod.POST, "/me/order-items/" + itemId + "/review",
                order.buyer().token(), "{\"rating\":" + (i % 5 + 1) + ",\"comment\":\"avaliação " + i + "\"}"));

        assertThat(count("SELECT COUNT(*) FROM review WHERE order_item_id = ?", itemId))
                .as("avaliações do item; respostas: %s", statusCount(responses)).isEqualTo(1);
        assertThat(successes(responses)).as("avaliações aceitas: %s", statusCount(responses)).isEqualTo(1);
        for (Response response : responses) {
            if (!response.success()) {
                assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(409);
                assertThat(response.userMessage()).isEqualTo(message("review.already-exists"));
            }
        }
    }
}
