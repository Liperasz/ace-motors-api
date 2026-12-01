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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Máquina de estado do pagamento. Tabela esperada:
//   PENDING (só PIX) → APPROVED (confirmação do banco simulado ou do administrador: R-04) | DECLINED (cliente cancela
//   ou pedido cancelado); APPROVED → REFUNDED (só pelo cancelamento do pedido); DECLINED e REFUNDED são finais.
// As ações do cliente sobre um pagamento são confirmar e cancelar; fora de PENDING as duas são recusadas sem efeito.
// Pela R-04 o cliente nunca confirma o próprio PIX (403)
class PaymentStateMachineTest extends StateTestSupport {

    private static final List<String> STATES =
            List.of("PIX_PENDING", "CARD_APPROVED", "CARD_DECLINED", "PIX_DECLINED", "CARD_REFUNDED");

    private record PaymentFixture(OrderFixture order, long paymentId) {

    }

    private PaymentFixture paymentIn(String state) {
        OrderFixture order = orderIn("AWAITING_PAYMENT");
        Buyer buyer = order.buyer();
        String admin = adminToken();
        long paymentId = switch (state) {
            case "PIX_PENDING" -> expectStatus(payByPix(buyer, order.orderId()), 201, "PIX").id();
            case "PIX_DECLINED" -> {
                long id = expectStatus(payByPix(buyer, order.orderId()), 201, "PIX").id();
                expectStatus(call(HttpMethod.POST, "/me/payments/" + id + "/cancel", buyer.token(), null),
                        200, "cancelar PIX");
                yield id;
            }
            case "CARD_APPROVED" -> expectStatus(payByCard(buyer, order.orderId(), VALID_CARD), 201, "cartão").id();
            case "CARD_DECLINED" -> expectStatus(payByCard(buyer, order.orderId(), INVALID_CARD), 201, "cartão").id();
            case "CARD_REFUNDED" -> {
                long id = expectStatus(payByCard(buyer, order.orderId(), VALID_CARD), 201, "cartão").id();
                expectStatus(changeOrderStatus(admin, order.orderId(), "CANCELLED"), 200, "cancelar pedido");
                yield id;
            }
            default -> throw new IllegalArgumentException(state);
        };
        assertThat(paymentStatus(paymentId)).as("montagem do pagamento")
                .isEqualTo(state.substring(state.indexOf('_') + 1));
        return new PaymentFixture(order, paymentId);
    }

    static Stream<Arguments> clientActions() {
        List<Arguments> cells = new ArrayList<>();
        for (String state : STATES) {
            for (String action : List.of("confirm", "cancel")) {
                cells.add(Arguments.of(state, action));
            }
        }
        return cells.stream();
    }

    @ParameterizedTest(name = "{1} pagamento {0}")
    @MethodSource("clientActions")
    @DisplayName("R-04 / Pagamento: matriz estado × ação do cliente (confirm/cancel)")
    void clientActionMatrix(String state, String action) {
        PaymentFixture payment = paymentIn(state);
        OrderSnapshot before = snapshot(payment.order());

        Response response = call(HttpMethod.POST, "/me/payments/" + payment.paymentId() + "/" + action,
                payment.order().buyer().token(), null);

        if (state.equals("PIX_PENDING") && action.equals("cancel")) {
            assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(200);
            assertThat(paymentStatus(payment.paymentId())).isEqualTo("DECLINED");
            List<Map<String, Object>> history = paymentHistory(payment.paymentId());
            assertThat(history.get(history.size() - 1)).containsEntry("previous_status", "PENDING")
                    .containsEntry("new_status", "DECLINED").containsEntry("changed_by_id", null);
            assertThat(orderStatus(payment.order().orderId()))
                    .as("cancelar o PIX não cancela o pedido").isEqualTo("AWAITING_PAYMENT");
            return;
        }
        assertThat(snapshot(payment.order())).as("recusa sem efeito colateral").isEqualTo(before);
        if (action.equals("confirm") && state.equals("PIX_PENDING")) {
            assertError(response, 403, "auth.forbidden");
        } else if (action.equals("confirm")) {
            // Hoje 400; com a R-04 a rota do cliente responde 403 antes de olhar o estado: as duas são recusa correta
            assertThat(response.status()).as("corpo: %s", response.body()).isIn(400, 403);
            if (response.status() == 400) {
                assertError(response, 400, "payment.not-pending-pix");
            }
        } else {
            assertError(response, 400, "payment.not-pending-pix");
        }
    }

    @Test
    @DisplayName("Pagamento: só um PIX pendente por pedido (repetir é recusado sem gravar nada)")
    void secondPendingPixIsRejected() {
        PaymentFixture payment = paymentIn("PIX_PENDING");
        OrderSnapshot before = snapshot(payment.order());

        Response response = payByPix(payment.order().buyer(), payment.order().orderId());

        assertThat(snapshot(payment.order())).isEqualTo(before);
        assertError(response, 400, "payment.pending-exists");
    }

    @Test
    @DisplayName("Pagamento: cartão nasce APPROVED ou DECLINED com um registro inicial no histórico")
    void cardPaymentIsBornFinalWithHistory() {
        PaymentFixture approved = paymentIn("CARD_APPROVED");
        PaymentFixture declined = paymentIn("CARD_DECLINED");

        List<Map<String, Object>> approvedHistory = paymentHistory(approved.paymentId());
        List<Map<String, Object>> declinedHistory = paymentHistory(declined.paymentId());

        assertThat(approvedHistory).hasSize(1);
        assertThat(approvedHistory.get(0)).containsEntry("previous_status", null)
                .containsEntry("new_status", "APPROVED");
        assertThat(declinedHistory).hasSize(1);
        assertThat(declinedHistory.get(0)).containsEntry("previous_status", null)
                .containsEntry("new_status", "DECLINED");
    }
}
