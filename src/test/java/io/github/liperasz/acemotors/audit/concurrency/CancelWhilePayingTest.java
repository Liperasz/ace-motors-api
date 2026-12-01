package io.github.liperasz.acemotors.audit.concurrency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Pagamento e cancelamento do mesmo pedido ao mesmo tempo: um dos dois vence, e o pedido termina
// coerente com os pagamentos e com o cupom. As threads pares pagam, as ímpares cancelam
class CancelWhilePayingTest extends ConcurrencyTestSupport {

    @RepeatedTest(ROUNDS)
    @DisplayName("R-05: 5 pagamentos por cartão × 5 cancelamentos do cliente → ou pago, ou cancelado sem cobrança")
    void cardPaymentRacingClientCancel() {
        OrderFixture order = awaitingOrder("cancel-card-race");

        List<Response> responses = race(THREADS, i -> i % 2 == 0
                ? payByCard(order.buyer(), order.orderId())
                : clientCancel(order.buyer(), order.orderId()));

        assertOneOutcome(order, responses);
        assertLosers(responses, "payment.order-not-awaiting", "order.cancel-not-allowed");
    }

    @RepeatedTest(ROUNDS)
    @DisplayName("R-05: 5 confirmações do PIX × 5 cancelamentos do cliente → nunca pedido cancelado com PIX aprovado")
    void pixConfirmRacingClientCancel() {
        OrderFixture order = awaitingOrder("cancel-pix-race");
        long pix = expectStatus(payByPix(order.buyer(), order.orderId()), 201, "PIX").id();

        List<Response> responses = race(THREADS, i -> i % 2 == 0
                ? confirmPix(order.buyer(), pix)
                : clientCancel(order.buyer(), order.orderId()));

        assertOneOutcome(order, responses);
        String pixStatus = jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, pix);
        assertThat(pixStatus).as("o PIX acompanha o pedido")
                .isEqualTo(orderStatus(order.orderId()).equals("PAID") ? "APPROVED" : "DECLINED");
        for (Response response : responses) {
            if (!response.success()) {
                // 403 só se a confirmação pelo cliente for fechada (R-04)
                assertThat(response.status()).as("corpo: %s", response.body()).isIn(400, 403, 409);
            }
        }
    }

    // I-04, I-05 e I-09. A ordem importa: primeiro o que é próprio desta disputa (pagar e cancelar não vencem
    // juntos; cancelado não fica com cobrança), depois o que o PaymentRaceTest já cobre (cobrança única)
    private void assertOneOutcome(OrderFixture order, List<Response> responses) {
        long paid = countSuccesses(responses, 0);
        long cancelled = countSuccesses(responses, 1);
        String status = orderStatus(order.orderId());
        String summary = "pagamentos aceitos=" + paid + ", cancelamentos aceitos=" + cancelled + ", pedido=" + status
                + ", aprovados=" + payments(order.orderId(), "APPROVED") + "; respostas: " + statusCount(responses);

        assertThat(paid > 0 && cancelled > 0).as("pagamento e cancelamento venceram juntos (%s)", summary).isFalse();
        assertThat(status).as(summary).isIn("PAID", "CANCELLED");
        if (status.equals("CANCELLED")) {
            assertThat(payments(order.orderId(), "APPROVED")).as("pedido cancelado com pagamento aprovado (%s)",
                    summary).isZero();
            assertThat(payments(order.orderId(), "PENDING")).as("pedido cancelado com PIX pendente (%s)", summary)
                    .isZero();
        }
        assertThat(couponUsage(order.couponId())).as("current_usage = pedidos não cancelados com o cupom (%s)",
                summary).isEqualTo(openOrdersWithCoupon(order.couponId()));
        assertThat(cancelled).as("cancelamentos aceitos (%s)", summary).isLessThanOrEqualTo(1);
        assertThat(orderTransitionsFrom(order.orderId(), "AWAITING_PAYMENT"))
                .as("o pedido sai de AWAITING_PAYMENT uma vez só (%s)", summary).isEqualTo(1);
        if (status.equals("PAID")) {
            assertThat(payments(order.orderId(), "APPROVED")).as("pedido pago: uma cobrança (%s)", summary)
                    .isEqualTo(1);
        }
    }

    // Sucessos das threads pares (0: pagamento) ou ímpares (1: cancelamento)
    private static long countSuccesses(List<Response> responses, int parity) {
        long total = 0;
        for (int i = parity; i < responses.size(); i += 2) {
            if (responses.get(i).success()) {
                total++;
            }
        }
        return total;
    }
}
