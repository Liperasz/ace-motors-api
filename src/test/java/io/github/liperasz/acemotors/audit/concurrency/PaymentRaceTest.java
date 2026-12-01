package io.github.liperasz.acemotors.audit.concurrency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// O mesmo pedido pago várias vezes ao mesmo tempo (duplo clique, retry da rede sem chave de idempotência)
// e o mesmo PIX confirmado várias vezes
class PaymentRaceTest extends ConcurrencyTestSupport {

    @RepeatedTest(ROUNDS)
    @DisplayName("R-05: 10 pagamentos por cartão simultâneos do mesmo pedido → uma única cobrança aprovada")
    void sameOrderPaidByCardOnlyOnce() {
        OrderFixture order = awaitingOrder("pay-race");

        List<Response> responses = race(THREADS, i -> payByCard(order.buyer(), order.orderId()));

        // I-03: sem cobrança dupla; quem perdeu não deixa tentativa gravada
        assertThat(payments(order.orderId(), "APPROVED")).as("pagamentos aprovados; respostas: %s",
                statusCount(responses)).isEqualTo(1);
        assertThat(allPayments(order.orderId())).as("pagamentos gravados (efeito parcial de quem perdeu)")
                .isEqualTo(1);
        assertThat(orderStatus(order.orderId())).isEqualTo("PAID");
        assertThat(orderTransitionsFrom(order.orderId(), "AWAITING_PAYMENT"))
                .as("o pedido sai de AWAITING_PAYMENT uma vez só (histórico)").isEqualTo(1);
        assertThat(successes(responses)).as("pagamentos aceitos: %s", statusCount(responses)).isEqualTo(1);
        assertLosers(responses, "payment.order-not-awaiting");
    }

    @RepeatedTest(ROUNDS)
    @DisplayName("R-05: 10 PIX gerados ao mesmo tempo para o mesmo pedido → no máximo um PENDING")
    void sameOrderGetsOnlyOnePendingPix() {
        OrderFixture order = awaitingOrder("pix-race");

        List<Response> responses = race(THREADS, i -> payByPix(order.buyer(), order.orderId()));

        assertThat(payments(order.orderId(), "PENDING")).as("PIX pendentes; respostas: %s", statusCount(responses))
                .isEqualTo(1);
        assertThat(allPayments(order.orderId())).as("pagamentos gravados").isEqualTo(1);
        assertThat(successes(responses)).as("PIX aceitos: %s", statusCount(responses)).isEqualTo(1);
        assertLosers(responses, "payment.pending-exists");
    }

    @RepeatedTest(ROUNDS)
    @DisplayName("R-05: 10 confirmações simultâneas do mesmo PIX → uma única aprovação, registrada uma vez")
    void samePixConfirmedOnlyOnce() {
        OrderFixture order = awaitingOrder("pix-confirm-race");
        long pix = expectStatus(payByPix(order.buyer(), order.orderId()), 201, "PIX").id();

        List<Response> responses = race(THREADS, i -> confirmPix(order.buyer(), pix));

        // A confirmação vale uma vez: uma transição PENDING → APPROVED no histórico do pagamento e uma
        // saída de AWAITING_PAYMENT no do pedido. Se a rota for fechada (R-04), nenhuma confirmação passa
        // e o pagamento continua PENDING; o que não pode é haver mais de uma
        long accepted = successes(responses);
        int approvals = count("""
                SELECT COUNT(*) FROM payment_status_history WHERE payment_id = ? AND new_status = 'APPROVED'""", pix);
        assertThat(approvals).as("transições para APPROVED no histórico; respostas: %s", statusCount(responses))
                .isLessThanOrEqualTo(1);
        assertThat(orderTransitionsFrom(order.orderId(), "AWAITING_PAYMENT"))
                .as("saídas de AWAITING_PAYMENT no histórico do pedido").isLessThanOrEqualTo(1);
        assertThat(accepted).as("confirmações aceitas: %s", statusCount(responses)).isLessThanOrEqualTo(1);
        assertThat(approvals).as("histórico de acordo com as respostas").isEqualTo((int) accepted);
        assertThat(payments(order.orderId(), "APPROVED")).isEqualTo((int) accepted);
        assertThat(orderStatus(order.orderId())).isEqualTo(accepted == 1 ? "PAID" : "AWAITING_PAYMENT");
        for (Response response : responses) {
            if (!response.success()) {
                assertThat(response.status()).as("corpo: %s", response.body()).isIn(400, 403, 409);
            }
        }
    }
}
