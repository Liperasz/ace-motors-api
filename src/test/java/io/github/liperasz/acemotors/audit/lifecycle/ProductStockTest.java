package io.github.liperasz.acemotors.audit.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Estoque opcional do produto: nulo = sem controle. O checkout confere a quantidade, a baixa acontece quando o
// pagamento é aprovado e o cancelamento ou a devolução de um pedido pago devolvem as unidades
class ProductStockTest extends LifecycleTestSupport {

    private long newProduct(Integer stock) {
        String stockJson = stock == null ? "" : ",\"stockQuantity\":" + stock;
        return expectStatus(call(HttpMethod.POST, "/products", adminToken(),
                "{\"name\":\"Peça " + UUID.randomUUID().toString().substring(0, 8)
                        + "\",\"price\":1000.00,\"categoryIds\":[1]" + stockJson + "}"), 201, "produto").id();
    }

    private Integer stock(long productId) {
        return jdbc.queryForObject("SELECT stock_quantity FROM product WHERE id = ?", Integer.class, productId);
    }

    private String productStatus(long productId) {
        return jdbc.queryForObject("SELECT status FROM product WHERE id = ?", String.class, productId);
    }

    private long order(Buyer buyer, long productId, int quantity) {
        addToCart(buyer, productId, quantity);
        return expectStatus(checkout(buyer, buyer.addressId(), null), 201, "checkout").id();
    }

    @Test
    @DisplayName("R-06: checkout com quantidade maior que o estoque é recusado (400) e o carrinho fica como estava")
    void shouldRejectCheckout_whenQuantityExceedsStock() {
        long product = newProduct(2);
        Buyer buyer = newBuyer("stock-exceed");
        addToCart(buyer, product, 3);

        Response response = checkout(buyer, buyer.addressId(), null);

        assertError(response, 400, "product.insufficient-stock");
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", buyer.id())).isZero();
        assertThat(count("""
                SELECT COUNT(*) FROM cart_item i JOIN cart c ON c.id = i.cart_id WHERE c.client_id = ?""",
                buyer.id())).isEqualTo(1);
        assertThat(stock(product)).isEqualTo(2);
    }

    @Test
    @DisplayName("R-06: o pagamento aprovado dá baixa; estoque zerado → OUT_OF_STOCK com histórico sem administrador")
    void shouldDecreaseStockAndMarkOutOfStock_whenPaid() {
        long product = newProduct(2);
        Buyer buyer = newBuyer("stock-paid");
        long orderId = order(buyer, product, 2);
        assertThat(stock(product)).as("o checkout não dá baixa").isEqualTo(2);

        expectStatus(payByCard(buyer, orderId), 201, "pagamento");

        assertThat(stock(product)).isZero();
        assertThat(productStatus(product)).isEqualTo("OUT_OF_STOCK");
        assertThat(count("""
                SELECT COUNT(*) FROM product_status_history
                WHERE product_id = ? AND new_status = 'OUT_OF_STOCK' AND changed_by_id IS NULL""", product))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("R-06: a última unidade em dois pedidos: o segundo pagamento → 409 product.out-of-stock, sem cobrança")
    void shouldRejectPayment_whenStockWasTakenByAnotherOrder() {
        long product = newProduct(1);
        Buyer first = newBuyer("stock-first");
        Buyer second = newBuyer("stock-second");
        long firstOrder = order(first, product, 1);
        long secondOrder = order(second, product, 1);
        expectStatus(payByCard(first, firstOrder), 201, "primeiro pagamento");

        Response response = payByCard(second, secondOrder);

        assertError(response, 409, "product.out-of-stock");
        assertThat(count("SELECT COUNT(*) FROM payment WHERE order_id = ?", secondOrder))
                .as("nenhuma cobrança registrada").isZero();
        assertThat(orderStatus(secondOrder)).isEqualTo("AWAITING_PAYMENT");
        assertThat(stock(product)).isZero();
    }

    @Test
    @DisplayName("R-06: cancelar um pedido pago devolve as unidades e o produto volta a ACTIVE")
    void shouldReturnStock_whenPaidOrderIsCancelled() {
        long product = newProduct(1);
        Buyer buyer = newBuyer("stock-cancel");
        long orderId = order(buyer, product, 1);
        expectStatus(payByCard(buyer, orderId), 201, "pagamento");

        expectStatus(changeOrderStatus(orderId, "CANCELLED"), 200, "cancelamento");

        assertThat(stock(product)).isEqualTo(1);
        assertThat(productStatus(product)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("R-06: cancelar um pedido que não foi pago não mexe no estoque")
    void shouldKeepStock_whenUnpaidOrderIsCancelled() {
        long product = newProduct(3);
        Buyer buyer = newBuyer("stock-unpaid");
        long orderId = order(buyer, product, 2);

        expectStatus(clientCancel(buyer, orderId), 200, "cancelamento");

        assertThat(stock(product)).isEqualTo(3);
    }

    @Test
    @DisplayName("R-06: a devolução aprovada devolve as unidades")
    void shouldReturnStock_whenReturnIsApproved() {
        long product = newProduct(5);
        Buyer buyer = newBuyer("stock-return");
        long orderId = order(buyer, product, 2);
        expectStatus(payByCard(buyer, orderId), 201, "pagamento");
        expectStatus(changeOrderStatus(orderId, "SHIPPED"), 200, "envio");
        expectStatus(changeOrderStatus(orderId, "DELIVERED"), 200, "entrega");
        expectStatus(call(HttpMethod.POST, "/me/orders/" + orderId + "/return", buyer.token(),
                "{\"reason\":\"Desisti\"}"), 200, "pedido de devolução");

        expectStatus(changeOrderStatus(orderId, "RETURNED"), 200, "aprovação");

        assertThat(stock(product)).isEqualTo(5);
    }

    @Test
    @DisplayName("R-06: produto sem estoque informado não tem controle (qualquer quantidade)")
    void shouldNotControlStock_whenStockIsNull() {
        long product = newProduct(null);
        Buyer buyer = newBuyer("stock-null");
        long orderId = order(buyer, product, 50);

        expectStatus(payByCard(buyer, orderId), 201, "pagamento");

        assertThat(stock(product)).isNull();
        assertThat(productStatus(product)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("R-06: estoque negativo no cadastro do produto → 400")
    void shouldRejectNegativeStock() {
        Response response = call(HttpMethod.POST, "/products", adminToken(),
                "{\"name\":\"Peça negativa\",\"price\":1000.00,\"categoryIds\":[1],\"stockQuantity\":-1}");

        assertThat(response.status()).isEqualTo(400);
    }
}
