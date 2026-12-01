package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// O que entra e o que fica de fora dos relatórios de vendas. Cada teste usa um produto próprio,
// então a linha dele no relatório por produto só traz as vendas criadas aqui
class SalesReportInclusionTest extends DerivedReadTestSupport {

    @Test
    @DisplayName("Relatórios: pedido aguardando pagamento não é venda")
    void shouldLeaveOutOrder_whenAwaitingPayment() {
        String admin = adminToken();
        long productId = newProduct(admin, "1000.00");
        order(newBuyer("aguardando"), productId, 2);

        LocalDate today = LocalDate.now();
        assertThat(productRows(admin, today, today, productId)).as("linhas do produto no relatório").isEmpty();
    }

    @Test
    @DisplayName("Relatórios: pedido cancelado antes do pagamento não é venda")
    void shouldLeaveOutOrder_whenCancelledBeforePayment() {
        String admin = adminToken();
        long productId = newProduct(admin, "1000.00");
        Buyer buyer = newBuyer("cancelado");
        long orderId = order(buyer, productId, 2);
        expectStatus(call(HttpMethod.POST, "/me/orders/" + orderId + "/cancel", buyer.token(), null), 200, "cancelamento");

        LocalDate today = LocalDate.now();
        assertThat(productRows(admin, today, today, productId)).as("linhas do produto no relatório").isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PAID", "SHIPPED", "DELIVERED"})
    @DisplayName("Relatórios: pedido pago, enviado ou entregue é venda, com a quantidade e o valor dos itens")
    void shouldCountOrder_whenPaidShippedOrDelivered(String status) {
        String admin = adminToken();
        long productId = newProduct(admin, "1500.50");
        long orderId = paidOrder(newBuyer("vendido"), productId, 3);
        if (!status.equals("PAID")) {
            adminStatus(admin, orderId, "SHIPPED");
        }
        if (status.equals("DELIVERED")) {
            adminStatus(admin, orderId, "DELIVERED");
        }

        LocalDate today = LocalDate.now();
        List<JsonNode> rows = productRows(admin, today, today, productId);
        assertThat(sum(rows, "quantity")).as("unidades vendidas").isEqualByComparingTo("3");
        assertThat(sum(rows, "total")).as("valor vendido").isEqualByComparingTo("4501.50");
    }

    @Test
    @DisplayName("R-21: pedido pago e estornado no mesmo dia não soma nada ao dia")
    void shouldNetToZero_whenPaidAndRefundedOnSameDay() {
        String admin = adminToken();
        long productId = newProduct(admin, "2000.00");
        long orderId = paidOrder(newBuyer("estorno"), productId, 1);
        adminStatus(admin, orderId, "CANCELLED");

        LocalDate today = LocalDate.now();
        List<JsonNode> rows = productRows(admin, today, today, productId);
        assertThat(sum(rows, "quantity")).as("unidades líquidas").isEqualByComparingTo("0");
        assertThat(sum(rows, "total")).as("valor líquido").isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Relatórios: pedido de total zero (cupom de 100%) é venda; por produto vale o preço sem desconto")
    void shouldCountOrder_whenTotalIsZero() {
        String admin = adminToken();
        long productId = newProduct(admin, "800.00");
        String coupon = newCoupon(admin, "PERCENTAGE", "100");
        Buyer buyer = newBuyer("gratis");
        addToCart(buyer, productId, 2);
        checkout(buyer, coupon);

        LocalDate today = LocalDate.now();
        List<JsonNode> rows = productRows(admin, today, today, productId);
        assertThat(sum(rows, "quantity")).as("unidades vendidas").isEqualByComparingTo("2");
        assertThat(sum(rows, "total")).as("valor dos itens, sem desconto").isEqualByComparingTo("1600.00");
    }

    @Test
    @DisplayName("Relatórios: por dia vale o total com desconto; por produto, os itens sem desconto")
    void shouldUseDiscountedTotalByDay_andItemValueByProduct() {
        String admin = adminToken();
        long productId = newProduct(admin, "1000.00");
        String coupon = newCoupon(admin, "PERCENTAGE", "10");
        Buyer buyer = newBuyer("desconto");
        addToCart(buyer, productId, 3);
        long orderId = checkout(buyer, coupon);
        pay(buyer, orderId);
        // Dia exclusivo deste teste, para o relatório por dia (que soma todos os pedidos) trazer só este
        LocalDate day = LocalDate.of(2011, 4, 12);
        setSoldAt(orderId, noonUtc(day));

        List<JsonNode> days = dayRows(admin, day, day, day);
        assertThat(sum(days, "orders")).as("pedidos no dia").isEqualByComparingTo("1");
        assertThat(sum(days, "total")).as("total do dia (com desconto)").isEqualByComparingTo("2700.00");

        List<JsonNode> products = productRows(admin, day, day, productId);
        assertThat(sum(products, "total")).as("valor do produto (sem desconto)").isEqualByComparingTo("3000.00");
    }
}
