package io.github.liperasz.acemotors.audit.money;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Fronteiras dos valores: preço máximo, preço máximo × quantidade máxima, estouro da coluna DECIMAL(12,2),
// percentuais 0,01 e 100, desconto fixo acima do subtotal e arredondamento de centavos ímpares
class MoneyBoundaryTest extends MoneyTestSupport {

    // Maior preço aceito: 8 dígitos inteiros e 2 casas
    private static final BigDecimal MAX_PRICE = money("99999999.99");

    private static final int MAX_QUANTITY = 99;

    // Preço

    @Test
    @DisplayName("I-07: o maior preço (99.999.999,99) é aceito e gravado sem perder centavos")
    void maxPriceIsAcceptedExactly() {
        long productId = newProduct(adminToken(), MAX_PRICE);

        assertThat(productPrice(productId)).isEqualByComparingTo(MAX_PRICE);
    }

    @ParameterizedTest(name = "preço {0}")
    @ValueSource(strings = {"100000000.00", "10.005", "0.00", "-0.01"})
    @DisplayName("I-07: preço acima de 8 dígitos, com 3 casas, zero ou negativo é recusado e não grava nada")
    void invalidPriceIsRejected(String price) {
        String name = "Preço inválido " + uniqueCode();

        Response response = createProduct(adminToken(), name, money(price));

        assertError(response, 400);
        assertThat(count("SELECT COUNT(*) FROM product WHERE name = ?", name)).as("nada gravado").isZero();
    }

    // Preço máximo × quantidade máxima

    @Test
    @DisplayName("I-02/I-07: preço máximo × 99 unidades cabe no pedido e é cobrado ao centavo")
    void maxPriceTimesMaxQuantityIsChargedExactly() {
        Buyer buyer = newBuyer("money-max");
        long productId = newProduct(adminToken(), MAX_PRICE);
        addToCart(buyer, productId, MAX_QUANTITY);

        long orderId = checkoutOk(buyer, null);

        BigDecimal expected = money("9899999999.01");
        OrderValues values = orderValues(orderId);
        assertThat(values.subtotal()).isEqualByComparingTo(expected);
        assertThat(values.total()).isEqualByComparingTo(expected);
        expectStatus(payByCard(buyer, orderId), 201, "pagamento");
        assertThat((BigDecimal) payments(orderId).get(0).get("amount")).isEqualByComparingTo(expected);
    }

    @Test
    @DisplayName("R-09: subtotal que não cabe em DECIMAL(12,2) é recusado com mensagem própria e nada é gravado")
    void subtotalAboveColumnLimitIsRejectedWithOwnMessage() {
        Buyer buyer = newBuyer("money-overflow");
        String admin = adminToken();
        // 2 × 9.899.999.999,01 = 19.799.999.998,02: passa do teto de 9.999.999.999,99
        addToCart(buyer, newProduct(admin, MAX_PRICE), MAX_QUANTITY);
        addToCart(buyer, newProduct(admin, MAX_PRICE), MAX_QUANTITY);

        Response response = checkout(buyer, null);

        // Primeiro o efeito: nenhum pedido e o carrinho intacto
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", buyer.id())).as("nenhum pedido").isZero();
        assertThat(count("""
                SELECT COUNT(*) FROM cart_item i JOIN cart c ON c.id = i.cart_id WHERE c.client_id = ?""", buyer.id()))
                .as("carrinho intacto").isEqualTo(2);
        // Depois o motivo: 400 com uma mensagem que explique o teto, não a genérica
        assertError(response, 400);
        assertThat(response.json().get(0).get("userMessage").asString())
                .as("mensagem própria do teto do pedido")
                .isNotIn(message("resource.operation-not-allowed"), message("message.invalid"));
    }

    // Percentual

    @Test
    @DisplayName("I-01: percentual mínimo (0,01%) sobre o preço máximo desconta 10.000,00")
    void minimumPercentageOnMaxPrice() {
        Buyer buyer = newBuyer("money-pct-min");
        String admin = adminToken();
        addToCart(buyer, newProduct(admin, MAX_PRICE), 1);

        long orderId = checkoutOk(buyer, newCoupon(admin, "PERCENTAGE", money("0.01")));

        // 99.999.999,99 × 0,0001 = 9.999,999999 → 10.000,00
        OrderValues values = orderValues(orderId);
        assertThat(values.discount()).isEqualByComparingTo(money("10000.00"));
        assertThat(values.total()).isEqualByComparingTo(money("99989999.99"));
    }

    @Test
    @DisplayName("I-01: percentual de 100% zera o total, o pedido nasce pago e nada é cobrado")
    void fullPercentageMakesOrderFree() {
        Buyer buyer = newBuyer("money-pct-max");
        String admin = adminToken();
        addToCart(buyer, newProduct(admin, money("1234.57")), 3);

        long orderId = checkoutOk(buyer, newCoupon(admin, "PERCENTAGE", money("100")));

        OrderValues values = orderValues(orderId);
        assertThat(values.discount()).isEqualByComparingTo(money("3703.71"));
        assertThat(values.total()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(values.status()).isEqualTo("PAID");
        assertThat(snapshotTotal(orderId)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(payments(orderId)).isEmpty();
    }

    @Test
    @DisplayName("Cupom: percentual acima de 100% (100,01) é recusado e não grava nada")
    void percentageAboveHundredIsRejected() {
        String code = uniqueCode();

        Response response = createCoupon(adminToken(), code, "PERCENTAGE", money("100.01"));

        assertError(response, 400, "coupon.invalid-percentage");
        assertThat(count("SELECT COUNT(*) FROM coupon WHERE code = ?", code)).isZero();
    }

    // Desconto fixo

    @Test
    @DisplayName("I-01: desconto fixo maior que o subtotal desconta só o subtotal (total zero, pedido pago)")
    void fixedDiscountAboveSubtotalIsCapped() {
        Buyer buyer = newBuyer("money-fixed");
        String admin = adminToken();
        addToCart(buyer, newProduct(admin, money("10.01")), 1);

        long orderId = checkoutOk(buyer, newCoupon(admin, "FIXED_VALUE", money("10.02")));

        OrderValues values = orderValues(orderId);
        assertThat(values.discount()).isEqualByComparingTo(money("10.01"));
        assertThat(values.total()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(values.status()).isEqualTo("PAID");
    }

    // Arredondamento de centavos ímpares: os casos com meio centavo exato separam HALF_UP de HALF_EVEN

    @ParameterizedTest(name = "{0} × {1} com {2}% → desconto {3}")
    @CsvSource({
            "0.05, 1, 10, 0.01",     // 0,005 → 0,01 (HALF_EVEN daria 0,00)
            "0.25, 1, 10, 0.03",     // 0,025 → 0,03 (HALF_EVEN daria 0,02)
            "0.15, 1, 50, 0.08",     // 0,075 → 0,08
            "33.33, 3, 33.33, 33.33", // 99,99 × 33,33% = 33,326667 → 33,33
            "0.01, 1, 49.99, 0.00",  // 0,004999 → 0,00
            "0.01, 1, 50, 0.01"      // 0,005 → 0,01
    })
    @DisplayName("R-26: desconto percentual arredondado em centavos com HALF_UP; total = subtotal − desconto")
    void percentageDiscountRoundsHalfUp(String price, int quantity, String percentage, String expectedDiscount) {
        Buyer buyer = newBuyer("money-round");
        String admin = adminToken();
        addToCart(buyer, newProduct(admin, money(price)), quantity);

        long orderId = checkoutOk(buyer, newCoupon(admin, "PERCENTAGE", money(percentage)));

        OrderValues values = orderValues(orderId);
        assertThat(values.discount()).isEqualByComparingTo(money(expectedDiscount));
        assertThat(values.total()).isEqualByComparingTo(values.subtotal().subtract(money(expectedDiscount)));
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("Cupom: a simulação recusa subtotal com mais de 2 casas (não é um valor em reais)")
    void couponSimulationRejectsSubCentSubtotal() {
        Buyer buyer = newBuyer("money-sim");
        String code = newCoupon(adminToken(), "PERCENTAGE", money("50"));

        Response response = call(HttpMethod.GET, "/me/coupons/validate?code=" + code + "&subtotal=0.015",
                buyer.token(), null);

        assertError(response, 400);
    }

    // Valor cobrado no PIX

    @Test
    @DisplayName("I-06: o PIX pendente e o confirmado valem exatamente o total do pedido")
    void pixAmountEqualsOrderTotal() {
        Buyer buyer = newBuyer("money-pix");
        String admin = adminToken();
        addToCart(buyer, newProduct(admin, money("777.77")), 7);
        long orderId = checkoutOk(buyer, newCoupon(admin, "PERCENTAGE", money("12.5")));
        BigDecimal total = orderValues(orderId).total();

        long paymentId = expectStatus(payByPix(buyer, orderId), 201, "PIX").id();
        assertThat((BigDecimal) payments(orderId).get(0).get("amount")).as("PIX pendente").isEqualByComparingTo(total);
        expectStatus(call(HttpMethod.POST, "/me/payments/" + paymentId + "/confirm", buyer.token(), null),
                200, "confirmação");

        List<Map<String, Object>> stored = payments(orderId);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).get("status")).isEqualTo("APPROVED");
        assertThat((BigDecimal) stored.get(0).get("amount")).as("PIX confirmado").isEqualByComparingTo(total);
    }
}
