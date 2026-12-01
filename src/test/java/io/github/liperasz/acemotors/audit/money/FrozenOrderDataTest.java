package io.github.liperasz.acemotors.audit.money;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// O pedido guarda o que valia no checkout: preço de cada item, desconto do cupom, total e endereço.
// Nada disso muda quando o produto, o cupom ou o endereço mudam depois
class FrozenOrderDataTest extends MoneyTestSupport {

    private static final BigDecimal PRICE = money("1500000.33");

    private static final BigDecimal NEW_PRICE = money("1900000.77");

    private record Frozen(Buyer buyer, long productId, long orderId, OrderValues values,
                          List<Map<String, Object>> items) {

    }

    private Frozen orderWith(String prefix, String street, String couponCode) {
        Buyer buyer = newBuyer(prefix, street);
        long productId = newProduct(adminToken(), PRICE);
        addToCart(buyer, productId, 2);
        long orderId = checkoutOk(buyer, couponCode);
        return new Frozen(buyer, productId, orderId, orderValues(orderId), orderItems(orderId));
    }

    @Test
    @DisplayName("Preço congelado: mudar o preço do produto não altera itens, subtotal nem total do pedido")
    void productPriceChangeDoesNotTouchOrder() {
        Frozen order = orderWith("frozen-price", "Rua A", null);

        expectStatus(changeProductPrice(adminToken(), order.productId(), NEW_PRICE), 200, "novo preço");

        assertThat(productPrice(order.productId())).as("o produto mudou").isEqualByComparingTo(NEW_PRICE);
        assertThat(orderItems(order.orderId())).as("itens no banco").isEqualTo(order.items());
        assertThat(orderValues(order.orderId())).as("valores no banco").isEqualTo(order.values());
        Response read = readOrder(order.buyer(), order.orderId());
        assertThat(read.json().get("items").get(0).get("unitPrice").decimalValue()).as("preço do item na API")
                .isEqualByComparingTo(PRICE);
        assertThat(read.json().get("total").decimalValue()).as("total na API")
                .isEqualByComparingTo(order.values().total());
    }

    @Test
    @DisplayName("I-06 + preço congelado: depois de o preço mudar, o pagamento cobra o total do checkout")
    void paymentAfterPriceChangeChargesFrozenTotal() {
        Frozen order = orderWith("frozen-pay", "Rua A", null);
        expectStatus(changeProductPrice(adminToken(), order.productId(), NEW_PRICE), 200, "novo preço");

        expectStatus(payByCard(order.buyer(), order.orderId()), 201, "pagamento");

        assertThat((BigDecimal) payments(order.orderId()).get(0).get("amount"))
                .isEqualByComparingTo(PRICE.multiply(BigDecimal.valueOf(2)));
    }

    @Test
    @DisplayName("Desconto congelado: mudar o valor do cupom depois do checkout não altera o pedido")
    void couponValueChangeDoesNotTouchOrder() {
        String admin = adminToken();
        String code = newCoupon(admin, "PERCENTAGE", money("10"));
        long couponId = jdbc.queryForObject("SELECT id FROM coupon WHERE code = ?", Long.class, code);
        Frozen order = orderWith("frozen-coupon", "Rua A", code);

        expectStatus(call(HttpMethod.PUT, "/coupons/" + couponId, admin,
                couponJson(code, "PERCENTAGE", money("90"))), 200, "novo valor do cupom");

        assertThat(jdbc.queryForObject("SELECT value FROM coupon WHERE id = ?", BigDecimal.class, couponId))
                .as("o cupom mudou").isEqualByComparingTo(money("90"));
        assertThat(orderValues(order.orderId())).isEqualTo(order.values());
        assertThat(snapshotTotal(order.orderId())).isEqualByComparingTo(order.values().total());
    }

    @Test
    @DisplayName("Endereço imutável: editar o endereço depois do checkout não altera o endereço do pedido")
    void addressEditDoesNotTouchOrder() {
        Frozen order = orderWith("frozen-address", "Rua Original", null);
        String before = snapshotAddress(order.orderId());
        assertThat(before).as("o retrato tem o endereço do checkout").contains("Rua Original");

        expectStatus(call(HttpMethod.PUT, "/me/addresses/" + order.buyer().addressId(), order.buyer().token(),
                addressJson("Rua Nova")), 200, "edição do endereço");

        assertThat(jdbc.queryForObject("SELECT street FROM address WHERE id = ?", String.class,
                order.buyer().addressId())).as("o endereço mudou").isEqualTo("Rua Nova");
        assertThat(snapshotAddress(order.orderId())).as("retrato no banco").isEqualTo(before);
        assertThat(readOrder(order.buyer(), order.orderId()).json().get("deliveryAddress").asString())
                .as("endereço na API").isEqualTo(before);
    }

    @Test
    @DisplayName("Endereço imutável: excluir o endereço usado só o desativa e o pedido mantém o endereço")
    void addressDeleteDoesNotTouchOrder() {
        Frozen order = orderWith("frozen-address-del", "Rua Usada", null);
        String before = snapshotAddress(order.orderId());

        expectStatus(call(HttpMethod.DELETE, "/me/addresses/" + order.buyer().addressId(), order.buyer().token(),
                null), 204, "exclusão do endereço");

        assertThat(count("SELECT COUNT(*) FROM address WHERE id = ? AND active = FALSE", order.buyer().addressId()))
                .as("endereço usado em pedido só fica inativo").isEqualTo(1);
        assertThat(snapshotAddress(order.orderId())).isEqualTo(before);
        assertThat(readOrder(order.buyer(), order.orderId()).json().get("deliveryAddress").asString())
                .isEqualTo(before);
    }
}
