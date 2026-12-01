package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Pedidos de valor zero em série. Regras: total zero já nasce PAID; o cupom só vale com usos sobrando
// (I-08: 0 ≤ currentUsage ≤ maxUsage); sem limite por cliente (R-03, decisão do dono), então o único freio
// para pedidos grátis é o maxUsage do cupom. Checkout de carrinho vazio → 400 order.cart-empty, sem pedido
class ZeroValueOrderAbuseTest extends AbuseTestSupport {

    // Produto 1 do seed: ACTIVE
    private static final long SEED_PRODUCT = 1L;

    private record Buyer(String email, long id, String token, long addressId) {

    }

    @Test
    @DisplayName("I-08: cupom de 100% com 3 usos gera só 3 pedidos grátis; o quarto é recusado sem efeito")
    void shouldStopFreeOrders_whenCouponUsageIsExhausted() {
        String admin = adminToken();
        String code = newCoupon(admin, 3);
        Buyer buyer = newBuyer("free");

        for (int i = 0; i < 3; i++) {
            addToCart(buyer);
            Response order = checkout(buyer, code);
            assertThat(order.status()).as("pedido grátis %d: %s", i + 1, order.body()).isEqualTo(201);
            assertThat(order.json().get("status").asString()).as("total zero nasce pago").isEqualTo("PAID");
        }
        addToCart(buyer);

        Response fourth = checkout(buyer, code);

        assertError(fourth, 400, "coupon.usage-exhausted");
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", buyer.id())).as("pedidos do cliente").isEqualTo(3);
        assertThat(count("SELECT current_usage FROM coupon WHERE code = ?", code)).as("usos do cupom").isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM cart_item ci JOIN cart c ON c.id = ci.cart_id WHERE c.client_id = ?",
                buyer.id())).as("o item recusado continua no carrinho").isEqualTo(1);
    }

    @Test
    @DisplayName("I-08: vários clientes juntos também não passam do limite de usos do cupom de 100%")
    void shouldStopFreeOrders_acrossClients_whenCouponUsageIsExhausted() {
        String admin = adminToken();
        String code = newCoupon(admin, 2);
        int created = 0;
        for (int i = 0; i < 4; i++) {
            Buyer buyer = newBuyer("many" + i);
            addToCart(buyer);
            if (checkout(buyer, code).status() == 201) {
                created++;
            }
        }

        assertThat(created).as("pedidos grátis criados").isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM orders o JOIN coupon c ON c.id = o.coupon_id WHERE c.code = ?", code))
                .as("pedidos com o cupom no banco").isEqualTo(2);
        assertThat(count("SELECT current_usage FROM coupon WHERE code = ?", code)).as("usos do cupom").isEqualTo(2);
    }

    @Test
    @DisplayName("Checkout repetido (retry) do mesmo carrinho grátis: o segundo dá 400 order.cart-empty e não cria pedido vazio")
    void shouldNotCreateEmptyFreeOrder_whenCheckoutIsRepeated() {
        String admin = adminToken();
        String code = newCoupon(admin, 10);
        Buyer buyer = newBuyer("retry");
        addToCart(buyer);
        assertThat(checkout(buyer, code).status()).isEqualTo(201);

        Response repeated = checkout(buyer, code);

        assertError(repeated, 400, "order.cart-empty");
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", buyer.id())).as("pedidos").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM orders o WHERE client_id = ? AND NOT EXISTS "
                + "(SELECT 1 FROM order_item i WHERE i.order_id = o.id)", buyer.id())).as("pedidos sem itens").isZero();
        assertThat(count("SELECT current_usage FROM coupon WHERE code = ?", code)).as("usos do cupom").isEqualTo(1);
    }

    // Apoio

    private Buyer newBuyer(String prefix) {
        String email = newClient(prefix);
        String token = login(email, PASSWORD);
        Response address = call(HttpMethod.POST, "/me/addresses", token,
                "{\"street\":\"Rua A\",\"number\":\"10\",\"neighborhood\":\"Centro\",\"city\":\"Cascavel\","
                        + "\"state\":\"PR\",\"zipCode\":\"85800-000\"}");
        assertThat(address.status()).as("endereço: %s", address.body()).isEqualTo(201);
        return new Buyer(email, personId(email), token, address.id());
    }

    // Cupom de 100% válido hoje, com o limite de usos pedido; devolve o código
    private String newCoupon(String admin, int maxUsage) {
        String code = "Z" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        Response response = call(HttpMethod.POST, "/coupons", admin,
                "{\"code\":\"" + code + "\",\"type\":\"PERCENTAGE\",\"value\":100,\"startDate\":\""
                        + LocalDate.now().minusDays(1) + "\",\"expirationDate\":\"" + LocalDate.now().plusYears(1)
                        + "\",\"maxUsage\":" + maxUsage + "}");
        assertThat(response.status()).as("cupom: %s", response.body()).isEqualTo(201);
        return code;
    }

    private void addToCart(Buyer buyer) {
        Response response = call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + SEED_PRODUCT + ",\"quantity\":1}");
        assertThat(response.status()).as("carrinho: %s", response.body()).isEqualTo(201);
    }

    private Response checkout(Buyer buyer, String code) {
        return call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + ",\"couponCode\":\"" + code + "\"}");
    }
}
