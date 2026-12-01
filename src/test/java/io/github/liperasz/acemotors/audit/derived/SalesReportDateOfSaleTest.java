package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// R-21: a venda conta na data em que o pagamento foi aprovado; o estorno entra como valor negativo
// na data do estorno, sem mudar o período original (um mês fechado não muda depois)
class SalesReportDateOfSaleTest extends DerivedReadTestSupport {

    @Test
    @DisplayName("R-21: a venda conta no dia da aprovação do pagamento, não no dia do checkout")
    void shouldCountSaleOnPaymentDay_notOnCheckoutDay() {
        String admin = adminToken();
        long productId = newProduct(admin, "5000.00");
        long orderId = paidOrder(newBuyer("data-venda"), productId, 1);
        LocalDate checkoutDay = LocalDate.of(2016, 5, 20);
        LocalDate paymentDay = LocalDate.of(2016, 6, 3);
        setCreatedAt(orderId, noonUtc(checkoutDay));
        setPaidAt(orderId, noonUtc(paymentDay));

        assertThat(sum(productRows(admin, paymentDay, paymentDay, productId), "total"))
                .as("venda no dia do pagamento").isEqualByComparingTo("5000.00");
        assertThat(sum(productRows(admin, checkoutDay, checkoutDay, productId), "total"))
                .as("venda no dia do checkout").isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("R-21: o estorno posterior não muda o relatório do período da venda")
    void shouldKeepOriginalPeriod_whenSaleIsRefundedLater() {
        String admin = adminToken();
        long productId = newProduct(admin, "7000.00");
        long orderId = paidOrder(newBuyer("periodo-fechado"), productId, 1);
        LocalDate saleDay = LocalDate.of(2015, 3, 10);
        setSoldAt(orderId, noonUtc(saleDay));

        // Estorno hoje, num pedido vendido em 2015
        adminStatus(admin, orderId, "CANCELLED");

        List<JsonNode> rows = productRows(admin, saleDay.withDayOfMonth(1), saleDay.withDayOfMonth(31), productId);
        assertThat(sum(rows, "quantity")).as("unidades vendidas em março de 2015").isEqualByComparingTo("1");
        assertThat(sum(rows, "total")).as("valor vendido em março de 2015").isEqualByComparingTo("7000.00");
    }

    @Test
    @DisplayName("R-21: o estorno aparece como valor negativo no dia do estorno")
    void shouldShowRefundAsNegative_onRefundDay() {
        String admin = adminToken();
        long productId = newProduct(admin, "9000.00");
        long orderId = paidOrder(newBuyer("estorno-negativo"), productId, 1);
        setSoldAt(orderId, noonUtc(LocalDate.of(2015, 3, 11)));

        adminStatus(admin, orderId, "CANCELLED");

        LocalDate today = LocalDate.now();
        assertThat(sum(productRows(admin, today, today, productId), "total"))
                .as("valor do produto no dia do estorno").isEqualByComparingTo("-9000.00");
    }
}
