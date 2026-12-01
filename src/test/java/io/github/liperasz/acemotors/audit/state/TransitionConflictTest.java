package io.github.liperasz.acemotors.audit.state;

import io.github.liperasz.acemotors.job.ExpiredOrderJob;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Transições automáticas (pagamento aprovado, cancelamento pela desativação da conta, prazo de pagamento)
// que disputam o mesmo pedido com uma transição manual (cancelamento, confirmação do PIX)
class TransitionConflictTest extends StateTestSupport {

    @Autowired
    private ExpiredOrderJob expiredOrderJob;

    private long pendingPix(OrderFixture order) {
        return expectStatus(payByPix(order.buyer(), order.orderId()), 201, "PIX").id();
    }

    private Response confirm(OrderFixture order, long paymentId) {
        return call(HttpMethod.POST, "/me/payments/" + paymentId + "/confirm", order.buyer().token(), null);
    }

    private int approvedPayments(long orderId) {
        return count("SELECT COUNT(*) FROM payment WHERE order_id = ? AND status = 'APPROVED'", orderId);
    }

    @Test
    @DisplayName("Conflito: o administrador cancela com PIX pendente → PIX recusado e cupom devolvido")
    void adminCancelDeclinesPendingPix() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        long pix = pendingPix(order);
        int usage = couponUsage(order.couponId());

        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "CANCELLED"), 200, "cancelamento");

        assertThat(paymentStatus(pix)).isEqualTo("DECLINED");
        List<Map<String, Object>> history = paymentHistory(pix);
        assertThat(history.get(history.size() - 1)).containsEntry("previous_status", "PENDING")
                .containsEntry("new_status", "DECLINED");
        assertThat(couponUsage(order.couponId())).isEqualTo(usage - 1);
    }

    @Test
    @DisplayName("Conflito: confirmar o PIX depois que o pedido foi cancelado é recusado; o pedido não volta a PAID")
    void confirmAfterCancelIsRejected() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        long pix = pendingPix(order);
        expectStatus(changeOrderStatus(adminToken(), order.orderId(), "CANCELLED"), 200, "cancelamento");
        OrderSnapshot before = snapshot(order);

        Response response = confirm(order, pix);

        assertThat(snapshot(order)).isEqualTo(before);
        assertThat(response.status()).as("corpo: %s", response.body()).isIn(400, 403);
    }

    @Test
    @DisplayName("Conflito: o cliente cancela com PIX pendente → PIX recusado")
    void clientCancelDeclinesPendingPix() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        long pix = pendingPix(order);

        expectStatus(call(HttpMethod.POST, "/me/orders/" + order.orderId() + "/cancel", order.buyer().token(), null),
                200, "cancelamento");

        assertThat(paymentStatus(pix)).isEqualTo("DECLINED");
    }

    @Test
    @DisplayName("R-05: cartão aprovado com PIX pendente — confirmar o PIX depois não gera segunda cobrança")
    void cardApprovedWhilePixPendingNeverChargesTwice() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        long pix = pendingPix(order);

        Response card = payByCard(order.buyer(), order.orderId(), VALID_CARD);
        Response pixConfirm = confirm(order, pix);

        assertThat(approvedPayments(order.orderId()))
                .as("no máximo um pagamento aprovado (cartão: %d, confirmação do PIX: %d)",
                        card.status(), pixConfirm.status())
                .isLessThanOrEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM payment WHERE order_id = ? AND status = 'PENDING'", order.orderId())
                + approvedPayments(order.orderId()))
                .as("pedido pago não fica com PIX pendente para confirmar depois")
                .isLessThanOrEqualTo(1);
    }

    @Test
    @DisplayName("Conflito: desativar a conta cancela o pedido aguardando pagamento (sistema), recusa o PIX e devolve o cupom")
    void accountDeactivationCancelsAwaitingOrders() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        long pix = pendingPix(order);
        int usage = couponUsage(order.couponId());

        expectStatus(call(HttpMethod.DELETE, "/me", order.buyer().token(), null), 204, "desativação");

        assertThat(orderStatus(order.orderId())).isEqualTo("CANCELLED");
        assertThat(paymentStatus(pix)).isEqualTo("DECLINED");
        assertThat(couponUsage(order.couponId())).isEqualTo(usage - 1);
        List<Map<String, Object>> history = orderHistory(order.orderId());
        assertThat(history.get(history.size() - 1)).containsEntry("new_status", "CANCELLED")
                .containsEntry("changed_by_id", null);
    }

    @Test
    @DisplayName("Conflito: com pedido pago a desativação é recusada e nada muda")
    void accountDeactivationRefusedWithPaidOrder() {
        OrderFixture order = orderIn("PAID");
        OrderSnapshot before = snapshot(order);

        Response response = call(HttpMethod.DELETE, "/me", order.buyer().token(), null);

        assertThat(snapshot(order)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT status FROM client WHERE id = ?", String.class, order.buyer().id()))
                .isEqualTo("ACTIVE");
        assertError(response, 400, "account.orders-in-progress");
    }

    @Test
    @DisplayName("R-03: pagar por cartão depois de 1 hora do checkout é recusado, mesmo sem a tarefa ter rodado")
    void cardPaymentAfterDeadlineIsRejected() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        expireDeadline(order);

        Response response = payByCard(order.buyer(), order.orderId(), VALID_CARD);

        assertThat(approvedPayments(order.orderId())).isZero();
        assertThat(orderStatus(order.orderId())).isNotEqualTo("PAID");
        assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(400);
    }

    @Test
    @DisplayName("R-03: gerar PIX depois de 1 hora do checkout é recusado")
    void pixAfterDeadlineIsRejected() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        expireDeadline(order);

        Response response = payByPix(order.buyer(), order.orderId());

        assertThat(paymentStatuses(order.orderId())).isEmpty();
        assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(400);
    }

    @Test
    @DisplayName("R-03: confirmar um PIX depois de 1 hora do checkout não aprova o pagamento")
    void pixConfirmAfterDeadlineIsRejected() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        long pix = pendingPix(order);
        expireDeadline(order);

        Response response = confirm(order, pix);

        assertThat(approvedPayments(order.orderId())).as("corpo: %s", response.body()).isZero();
        assertThat(orderStatus(order.orderId())).isNotEqualTo("PAID");
    }

    @Test
    @DisplayName("R-03: a tarefa cancela o pedido vencido pela rotina de cancelamento (cupom devolvido, PIX recusado)")
    void expirationJobCancelsOverdueOrder() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        long pix = pendingPix(order);
        int usage = couponUsage(order.couponId());
        expireDeadline(order);

        expiredOrderJob.run();

        assertThat(orderStatus(order.orderId())).isEqualTo("CANCELLED");
        assertThat(paymentStatus(pix)).isEqualTo("DECLINED");
        assertThat(couponUsage(order.couponId())).isEqualTo(usage - 1);
        List<Map<String, Object>> history = orderHistory(order.orderId());
        assertThat(history.get(history.size() - 1)).containsEntry("new_status", "CANCELLED")
                .containsEntry("changed_by_id", null);
        assertThat(jdbc.queryForObject("""
                SELECT update_notes FROM order_status_history WHERE order_id = ? AND new_status = 'CANCELLED'""",
                String.class, order.orderId())).contains("prazo");
    }

    @Test
    @DisplayName("R-03: a tarefa não mexe no pedido ainda dentro do prazo")
    void expirationJobKeepsOrderWithinDeadline() {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        OrderSnapshot before = snapshot(order);

        expiredOrderJob.run();

        assertThat(snapshot(order)).isEqualTo(before);
    }

    // O relógio não é injetável: o prazo vence movendo a data do checkout para 2 horas atrás
    private void expireDeadline(OrderFixture order) {
        jdbc.update("UPDATE orders SET created_at = DATE_SUB(created_at, INTERVAL 2 HOUR) WHERE id = ?",
                order.orderId());
    }
}
