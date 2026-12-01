package io.github.liperasz.acemotors.audit.state;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Devolução (arrependimento) de um pedido entregue:
//   DELIVERED → RETURN_REQUESTED (o cliente, até 7 dias depois da entrega)
//   RETURN_REQUESTED → RETURNED (o administrador aprova: estorno, o cupom não volta) | DELIVERED (recusa)
class OrderReturnTest extends StateTestSupport {

    private Response requestReturn(OrderFixture order) {
        return call(HttpMethod.POST, "/me/orders/" + order.orderId() + "/return", order.buyer().token(),
                "{\"reason\":\"Desisti da compra\"}");
    }

    // O relógio não é injetável: a entrega é movida para o passado no histórico
    private void deliveredDaysAgo(OrderFixture order, int days) {
        jdbc.update("""
                UPDATE order_status_history SET update_time = DATE_SUB(update_time, INTERVAL ? DAY)
                WHERE order_id = ? AND new_status = 'DELIVERED'""", days, order.orderId());
    }

    private OrderFixture returnRequested() {
        OrderFixture order = orderIn("DELIVERED");
        expectStatus(requestReturn(order), 200, "pedido de devolução");
        return order;
    }

    @Test
    @DisplayName("R-08: o cliente pede a devolução dentro de 7 dias da entrega → RETURN_REQUESTED, sem administrador")
    void shouldRequestReturn_withinSevenDays() {
        OrderFixture order = orderIn("DELIVERED");
        deliveredDaysAgo(order, 6);

        Response response = requestReturn(order);

        assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(200);
        assertThat(orderStatus(order.orderId())).isEqualTo("RETURN_REQUESTED");
        List<Map<String, Object>> history = orderHistory(order.orderId());
        assertThat(history.get(history.size() - 1)).containsEntry("previous_status", "DELIVERED")
                .containsEntry("new_status", "RETURN_REQUESTED").containsEntry("changed_by_id", null);
        assertThat(paymentStatus(order.paymentId())).as("o estorno só vem com a aprovação").isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("R-08: depois de 7 dias da entrega a devolução é recusada (400) e nada muda")
    void shouldRejectReturn_afterSevenDays() {
        OrderFixture order = orderIn("DELIVERED");
        deliveredDaysAgo(order, 8);
        OrderSnapshot before = snapshot(order);

        Response response = requestReturn(order);

        assertThat(snapshot(order)).isEqualTo(before);
        assertError(response, 400, "order.return-expired");
    }

    @ParameterizedTest(name = "pedido {0}")
    @ValueSource(strings = {"AWAITING_PAYMENT", "PAID", "SHIPPED", "CANCELLED"})
    @DisplayName("R-08: só pedido entregue pode ser devolvido")
    void shouldRejectReturn_whenOrderIsNotDelivered(String state) {
        OrderFixture order = orderIn(state);
        OrderSnapshot before = snapshot(order);

        Response response = requestReturn(order);

        assertThat(snapshot(order)).isEqualTo(before);
        assertError(response, 400, "order.return-not-allowed");
    }

    @Test
    @DisplayName("R-08: pedido de devolução de outro cliente → 404")
    void shouldHideOrder_whenReturnIsRequestedByAnotherClient() {
        OrderFixture order = orderIn("DELIVERED");
        Buyer other = newBuyer("return-other");

        Response response = call(HttpMethod.POST, "/me/orders/" + order.orderId() + "/return", other.token(),
                "{\"reason\":\"Não é meu\"}");

        assertThat(response.status()).isEqualTo(404);
        assertThat(orderStatus(order.orderId())).isEqualTo("DELIVERED");
    }

    @Test
    @DisplayName("R-08: o administrador aprova a devolução → RETURNED, pagamento estornado, cupom não volta")
    void shouldRefund_whenAdminApprovesReturn() {
        OrderFixture order = returnRequested();
        int usage = couponUsage(order.couponId());

        Response response = changeOrderStatus(adminToken(), order.orderId(), "RETURNED");

        assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(200);
        assertThat(orderStatus(order.orderId())).isEqualTo("RETURNED");
        assertThat(paymentStatus(order.paymentId())).isEqualTo("REFUNDED");
        assertThat(couponUsage(order.couponId())).as("o benefício do cupom já foi usado").isEqualTo(usage);
        List<Map<String, Object>> history = orderHistory(order.orderId());
        assertThat(((Number) history.get(history.size() - 1).get("changed_by_id")).longValue()).isEqualTo(adminId());
    }

    @Test
    @DisplayName("R-08: o administrador recusa a devolução → volta a DELIVERED, sem estorno")
    void shouldKeepPayment_whenAdminRefusesReturn() {
        OrderFixture order = returnRequested();

        Response response = changeOrderStatus(adminToken(), order.orderId(), "DELIVERED");

        assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(200);
        assertThat(orderStatus(order.orderId())).isEqualTo("DELIVERED");
        assertThat(paymentStatus(order.paymentId())).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("R-08: o prazo conta da primeira entrega, mesmo depois de uma devolução recusada")
    void shouldCountDeadlineFromFirstDelivery_afterRefusal() {
        OrderFixture order = returnRequested();
        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "DELIVERED"), 200, "recusa");
        jdbc.update("""
                UPDATE order_status_history SET update_time = DATE_SUB(update_time, INTERVAL 8 DAY)
                WHERE order_id = ? AND new_status = 'DELIVERED' AND previous_status = 'SHIPPED'""", order.orderId());

        Response response = requestReturn(order);

        assertError(response, 400, "order.return-expired");
    }

    @ParameterizedTest(name = "pedido {0}")
    @ValueSource(strings = {"DELIVERED", "PAID", "SHIPPED"})
    @DisplayName("R-08: o administrador não abre a devolução pelo cliente (PUT para RETURN_REQUESTED → 400)")
    void shouldRejectAdminRequestingReturn(String state) {
        OrderFixture order = orderIn(state);
        OrderSnapshot before = snapshot(order);

        Response response = changeOrderStatus(adminToken(), order.orderId(), "RETURN_REQUESTED");

        assertThat(snapshot(order)).isEqualTo(before);
        assertError(response, 400, "order.invalid-transition");
    }

    @Test
    @DisplayName("R-08: pedido devolvido é final (nenhuma outra transição)")
    void returnedOrderIsFinal() {
        OrderFixture order = returnRequested();
        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "RETURNED"), 200, "aprovação");
        OrderSnapshot before = snapshot(order);

        Response response = changeOrderStatus(adminToken(), order.orderId(), "DELIVERED");

        assertThat(snapshot(order)).isEqualTo(before);
        assertError(response, 400, "order.invalid-transition");
    }
}
