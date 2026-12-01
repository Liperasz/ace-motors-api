package io.github.liperasz.acemotors.audit.concurrency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// O cliente desativa a conta enquanto paga: a desativação cancela os pedidos aguardando pagamento e é
// recusada com pedido pago, então só dois desfechos são coerentes. As threads pares pagam, as ímpares desativam
class DeactivateWhilePayingTest extends ConcurrencyTestSupport {

    @RepeatedTest(ROUNDS)
    @DisplayName("R-05: 5 pagamentos por cartão × 5 desativações da conta → conta ativa com pedido pago, ou inativa com pedido cancelado e sem cobrança")
    void cardPaymentRacingAccountDeactivation() {
        OrderFixture order = awaitingOrder("deactivate-race");

        List<Response> responses = race(THREADS, i -> i % 2 == 0
                ? payByCard(order.buyer(), order.orderId())
                : deactivate(order.buyer()));

        long paid = 0;
        long deactivated = 0;
        for (int i = 0; i < responses.size(); i++) {
            if (responses.get(i).success()) {
                if (i % 2 == 0) {
                    paid++;
                } else {
                    deactivated++;
                }
            }
        }
        String client = clientStatus(order.buyer().id());
        String status = orderStatus(order.orderId());
        int approved = payments(order.orderId(), "APPROVED");
        String summary = "pagamentos aceitos=" + paid + ", desativações aceitas=" + deactivated + ", conta=" + client
                + ", pedido=" + status + ", aprovados=" + approved + "; respostas: " + statusCount(responses);

        // Próprio desta disputa: a conta não fica inativa com pedido pago, nem o pedido cancelado com cobrança
        assertThat(paid > 0 && deactivated > 0).as("pagamento e desativação venceram juntos (%s)", summary).isFalse();
        assertThat(client + "/" + status).as(summary).isIn("ACTIVE/PAID", "INACTIVE/CANCELLED");
        if (status.equals("CANCELLED")) {
            assertThat(approved).as("pedido cancelado com cobrança (%s)", summary).isZero();
        }
        assertThat(count("SELECT COUNT(*) FROM client_status_history WHERE client_id = ? AND new_status = 'INACTIVE'",
                order.buyer().id())).as("desativações registradas (%s)", summary).isLessThanOrEqualTo(1);
        assertThat(couponUsage(order.couponId())).as("current_usage = pedidos não cancelados com o cupom (%s)",
                summary).isEqualTo(openOrdersWithCoupon(order.couponId()));
        assertThat(orderTransitionsFrom(order.orderId(), "AWAITING_PAYMENT"))
                .as("o pedido sai de AWAITING_PAYMENT uma vez só (%s)", summary).isEqualTo(1);
        // Já coberto pelo PaymentRaceTest: pedido pago tem uma cobrança só
        if (status.equals("PAID")) {
            assertThat(approved).as("pedido pago: uma cobrança (%s)", summary).isEqualTo(1);
        }
        for (Response response : responses) {
            if (!response.success()) {
                assertThat(response.status()).as("corpo: %s", response.body()).isIn(400, 409);
            }
        }
    }
}
