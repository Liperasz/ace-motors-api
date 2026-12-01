package io.github.liperasz.acemotors.audit.state;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Máquina de estado do pedido. Tabela esperada (regras do projeto + R-08):
//   AWAITING_PAYMENT → PAID (só pagamento aprovado) | CANCELLED (cliente, admin, sistema)
//   PAID → SHIPPED | CANCELLED (admin, com estorno)
//   SHIPPED → DELIVERED | CANCELLED (admin, extravio ou recusa na entrega, com estorno: R-08)
//   DELIVERED e CANCELLED: finais para o PUT /orders/{id}/status
// Toda recusa deixa o pedido, o histórico, o cupom e os pagamentos como estavam
class OrderStateMachineTest extends StateTestSupport {

    private static final List<String> STATES =
            List.of("AWAITING_PAYMENT", "PAID", "SHIPPED", "DELIVERED", "CANCELLED");

    // Transições permitidas ao administrador
    private static final List<String> ALLOWED = List.of(
            "AWAITING_PAYMENT>CANCELLED",
            "PAID>SHIPPED", "PAID>CANCELLED",
            "SHIPPED>DELIVERED", "SHIPPED>CANCELLED");

    static Stream<Arguments> adminMatrix() {
        List<Arguments> cells = new ArrayList<>();
        for (String from : STATES) {
            for (String to : STATES) {
                cells.add(Arguments.of(from, to));
            }
        }
        return cells.stream();
    }

    @ParameterizedTest(name = "{0} → {1}")
    @MethodSource("adminMatrix")
    @DisplayName("Pedido: matriz N×N do administrador (PUT /orders/{id}/status)")
    void adminTransitionMatrix(String from, String to) {
        OrderFixture order = orderIn(from);
        OrderSnapshot before = snapshot(order);

        Response response = changeOrderStatus(adminToken(), order.orderId(), to);

        if (ALLOWED.contains(from + ">" + to)) {
            assertThat(response.status()).as("transição permitida; corpo: %s", response.body()).isEqualTo(200);
            assertThat(orderStatus(order.orderId())).isEqualTo(to);
            List<Map<String, Object>> history = orderHistory(order.orderId());
            assertThat(history).as("exatamente um registro novo no histórico").hasSize(before.history() + 1);
            Map<String, Object> last = history.get(history.size() - 1);
            assertThat(last.get("previous_status")).isEqualTo(from);
            assertThat(last.get("new_status")).isEqualTo(to);
            assertThat(((Number) last.get("changed_by_id")).longValue())
                    .as("o autor é o administrador do token").isEqualTo(adminId());
            return;
        }
        // Primeiro o efeito (o mais grave), depois o motivo da recusa
        assertThat(snapshot(order)).as("transição recusada sem efeito colateral").isEqualTo(before);
        if (from.equals(to)) {
            assertError(response, 400, "status.unchanged");
        } else if (to.equals("PAID")) {
            assertError(response, 400, "order.paid-only-by-payment", "order.invalid-transition");
        } else {
            assertError(response, 400, "order.invalid-transition");
        }
    }

    @Test
    @DisplayName("Pedido: cancelar aguardando pagamento devolve o uso do cupom")
    void adminCancelOfAwaitingPaymentReturnsCoupon() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        int usage = couponUsage(order.couponId());

        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "CANCELLED"), 200, "cancelamento");

        assertThat(couponUsage(order.couponId())).isEqualTo(usage - 1);
    }

    @Test
    @DisplayName("Pedido: cancelar pago estorna o pagamento (com histórico) e devolve o cupom")
    void adminCancelOfPaidRefunds() {
        OrderFixture order = orderIn("PAID");
        int usage = couponUsage(order.couponId());

        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "CANCELLED"), 200, "cancelamento");

        assertThat(paymentStatus(order.paymentId())).isEqualTo("REFUNDED");
        List<Map<String, Object>> history = paymentHistory(order.paymentId());
        assertThat(history.get(history.size() - 1))
                .containsEntry("previous_status", "APPROVED").containsEntry("new_status", "REFUNDED");
        assertThat(couponUsage(order.couponId())).isEqualTo(usage - 1);
    }

    @Test
    @DisplayName("R-08: cancelar pedido enviado (extravio) estorna o pagamento")
    void adminCancelOfShippedRefunds() {
        OrderFixture order = orderIn("SHIPPED");

        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "CANCELLED"), 200, "cancelamento");

        assertThat(paymentStatus(order.paymentId())).isEqualTo("REFUNDED");
    }

    @ParameterizedTest(name = "cliente cancela pedido {0}")
    @ValueSource(strings = {"AWAITING_PAYMENT", "PAID", "SHIPPED", "DELIVERED", "CANCELLED"})
    @DisplayName("Pedido: o cliente só cancela enquanto aguarda pagamento (POST /me/orders/{id}/cancel)")
    void clientCancelMatrix(String from) {
        OrderFixture order = orderIn(from);
        OrderSnapshot before = snapshot(order);

        Response response = call(HttpMethod.POST, "/me/orders/" + order.orderId() + "/cancel",
                order.buyer().token(), null);

        if (from.equals("AWAITING_PAYMENT")) {
            assertThat(response.status()).as("corpo: %s", response.body()).isIn(200, 204);
            assertThat(orderStatus(order.orderId())).isEqualTo("CANCELLED");
            assertThat(couponUsage(order.couponId())).isEqualTo(before.couponUsage() - 1);
            List<Map<String, Object>> history = orderHistory(order.orderId());
            assertThat(history).hasSize(before.history() + 1);
            assertThat(history.get(history.size() - 1).get("changed_by_id"))
                    .as("mudança feita pelo próprio cliente fica sem administrador").isNull();
            return;
        }
        assertThat(snapshot(order)).isEqualTo(before);
        if (from.equals("CANCELLED")) {
            assertError(response, 400, "order.cancel-not-allowed", "status.unchanged");
        } else {
            assertError(response, 400, "order.cancel-not-allowed");
        }
    }

    @ParameterizedTest(name = "pagar pedido {0}")
    @ValueSource(strings = {"PAID", "SHIPPED", "DELIVERED", "CANCELLED"})
    @DisplayName("Pedido: pagamento (transição do sistema) só vale em AWAITING_PAYMENT; repetir é recusado")
    void paymentOnlyWhileAwaitingPayment(String from) {
        OrderFixture order = orderIn(from);
        OrderSnapshot before = snapshot(order);

        Response card = payByCard(order.buyer(), order.orderId(), VALID_CARD);
        Response pix = payByPix(order.buyer(), order.orderId());

        assertThat(snapshot(order)).as("nenhum pagamento novo, nada muda").isEqualTo(before);
        assertError(card, 400, "payment.order-not-awaiting");
        assertError(pix, 400, "payment.order-not-awaiting");
    }

    @Test
    @DisplayName("Pedido: pagamento aprovado leva a PAID com um registro no histórico, sem administrador")
    void approvedPaymentMovesToPaid() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        int history = orderHistory(order.orderId()).size();

        expectStatus(payByCard(order.buyer(), order.orderId(), VALID_CARD), 201, "pagamento");

        assertThat(orderStatus(order.orderId())).isEqualTo("PAID");
        List<Map<String, Object>> rows = orderHistory(order.orderId());
        assertThat(rows).hasSize(history + 1);
        assertThat(rows.get(rows.size() - 1)).containsEntry("previous_status", "AWAITING_PAYMENT")
                .containsEntry("new_status", "PAID").containsEntry("changed_by_id", null);
    }

    @Test
    @DisplayName("Pedido: cartão recusado não muda o pedido (a tentativa fica registrada)")
    void declinedPaymentKeepsAwaitingPayment() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        int history = orderHistory(order.orderId()).size();

        Response response = expectStatus(payByCard(order.buyer(), order.orderId(), INVALID_CARD), 201, "tentativa");

        assertThat(response.json().get("status").asString()).isEqualTo("DECLINED");
        assertThat(orderStatus(order.orderId())).isEqualTo("AWAITING_PAYMENT");
        assertThat(orderHistory(order.orderId())).hasSize(history);
    }

    @Test
    @DisplayName("Pedido: o checkout cria o pedido com exatamente um registro inicial (sem status anterior)")
    void checkoutCreatesInitialHistory() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");

        List<Map<String, Object>> history = orderHistory(order.orderId());

        assertThat(history).hasSize(1);
        assertThat(history.get(0)).containsEntry("previous_status", null)
                .containsEntry("new_status", "AWAITING_PAYMENT").containsEntry("changed_by_id", null);
    }

    @Test
    @DisplayName("Pedido: total zero nasce PAID e não aceita pagamento")
    void zeroTotalOrderIsBornPaid() {
        Buyer buyer = newBuyer("zero-total");
        long couponId = newCoupon("PERCENTAGE", "100");
        long orderId = checkout(buyer, couponId);

        assertThat(orderStatus(orderId)).isEqualTo("PAID");
        List<Map<String, Object>> history = orderHistory(orderId);
        assertThat(history.get(history.size() - 1).get("new_status")).isEqualTo("PAID");
        assertError(payByCard(buyer, orderId, VALID_CARD), 400, "payment.order-not-awaiting");
        assertThat(paymentStatuses(orderId)).isEmpty();
    }

    @Test
    @DisplayName("Pedido: ator errado — o cliente não usa a rota do administrador (403, nada muda)")
    void clientCannotUseAdminStatusRoute() {
        OrderFixture order = orderIn("PAID");
        OrderSnapshot before = snapshot(order);

        Response response = changeOrderStatus(order.buyer().token(), order.orderId(), "SHIPPED");

        assertThat(snapshot(order)).isEqualTo(before);
        assertError(response, 403, "auth.forbidden");
        // Controle: a mesma requisição pelo administrador muda o pedido
        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "SHIPPED"), 200, "controle");
    }

    @Test
    @DisplayName("Pedido: ator errado — o administrador não usa a rota de cancelamento do cliente (403)")
    void adminCannotUseClientCancelRoute() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        OrderSnapshot before = snapshot(order);

        Response response = call(HttpMethod.POST, "/me/orders/" + order.orderId() + "/cancel", adminToken(), null);

        assertThat(snapshot(order)).isEqualTo(before);
        assertError(response, 403, "auth.forbidden");
        // Controle: a mesma requisição pelo dono cancela o pedido
        expectStatus(call(HttpMethod.POST, "/me/orders/" + order.orderId() + "/cancel", order.buyer().token(), null),
                200, "controle");
    }
}
