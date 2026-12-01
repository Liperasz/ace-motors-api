package io.github.liperasz.acemotors.audit.money;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

// O cliente informa o total que viu na tela (expectedTotal, opcional): se o preço mudou entre o carrinho
// e o checkout, o pedido é recusado e nada é gravado
class CheckoutPriceGuardTest extends MoneyTestSupport {

    private Response checkoutExpecting(Buyer buyer, String couponCode, BigDecimal expectedTotal) {
        String coupon = couponCode == null ? "" : ",\"couponCode\":\"" + couponCode + "\"";
        return call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + coupon + ",\"expectedTotal\":" + expectedTotal + "}");
    }

    private int couponUsage(String code) {
        return count("SELECT current_usage FROM coupon WHERE code = ?", code);
    }

    @Test
    @DisplayName("R-07: total esperado diferente do calculado → 409 order.price-changed e nada é gravado")
    void shouldRejectCheckout_whenPriceChanged() {
        Buyer buyer = newBuyer("guard-changed");
        String admin = adminToken();
        long product = newProduct(admin, money("1000.00"));
        String code = newCoupon(admin, "PERCENTAGE", money("10"));
        addToCart(buyer, product, 2);
        // o cliente viu 1.800,00 (2 × 1.000,00 − 10%), mas o preço subiu antes do checkout
        expectStatus(changeProductPrice(admin, product, money("1100.00")), 200, "novo preço");

        Response response = checkoutExpecting(buyer, code, money("1800.00"));

        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", buyer.id())).as("nenhum pedido").isZero();
        assertThat(count("""
                SELECT COUNT(*) FROM cart_item i JOIN cart c ON c.id = i.cart_id WHERE c.client_id = ?""", buyer.id()))
                .as("carrinho intacto").isEqualTo(1);
        assertThat(couponUsage(code)).as("o cupom não conta uso").isZero();
        assertError(response, 409, "order.price-changed");
        assertThat(response.body()).as("o total novo vai na resposta").contains("1980.00");
    }

    @Test
    @DisplayName("R-07: total esperado igual ao calculado → checkout normal (201)")
    void shouldCheckout_whenExpectedTotalMatches() {
        Buyer buyer = newBuyer("guard-match");
        String admin = adminToken();
        long product = newProduct(admin, money("1000.00"));
        addToCart(buyer, product, 2);

        Response response = checkoutExpecting(buyer, null, money("2000.0"));

        assertThat(response.status()).as(response.body()).isEqualTo(201);
    }

    @Test
    @DisplayName("R-07: sem total esperado o checkout segue como antes")
    void shouldCheckout_whenExpectedTotalIsAbsent() {
        Buyer buyer = newBuyer("guard-absent");
        addToCart(buyer, newProduct(adminToken(), money("1000.00")), 1);

        assertThat(checkout(buyer, null).status()).isEqualTo(201);
    }
}
