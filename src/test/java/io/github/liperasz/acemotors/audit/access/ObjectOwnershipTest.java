package io.github.liperasz.acemotors.audit.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Autorização por objeto: o cliente B usa ids do cliente A. Na URL → 404 (como id inexistente);
// no corpo → 400. Em todos os casos o banco não muda. O dono faz a mesma leitura no fim (controle)
class ObjectOwnershipTest extends AccessTestSupport {

    private static final String ADDRESS = """
            {"street":"Rua A","number":"10","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-000"}""";

    private Session owner;

    private Session intruder;

    private long ownerId;

    private long intruderId;

    private long address;

    private long phone;

    private long paymentMethod;

    private long favorite;

    private long cartItem;

    private long pendingOrder;

    private long pixPayment;

    private long deliveredItem;

    private long review;

    private long intruderAddress;

    private long intruderOrder;

    @TestFactory
    @DisplayName("Objeto: o cliente B não lê nem altera recursos do cliente A")
    Stream<DynamicTest> otherClientsResources() {
        createResources();
        List<DynamicTest> tests = new ArrayList<>();

        // Na URL: 404 e nada muda
        url(tests, HttpMethod.GET, "/me/addresses/" + address, null);
        url(tests, HttpMethod.PUT, "/me/addresses/" + address, ADDRESS.replace("Rua A", "Rua do Invasor"));
        url(tests, HttpMethod.DELETE, "/me/addresses/" + address, null);
        url(tests, HttpMethod.GET, "/me/phones/" + phone, null);
        url(tests, HttpMethod.PUT, "/me/phones/" + phone, "{\"number\":\"45900000000\"}");
        url(tests, HttpMethod.DELETE, "/me/phones/" + phone, null);
        url(tests, HttpMethod.GET, "/me/payment-methods/" + paymentMethod, null);
        url(tests, HttpMethod.PUT, "/me/payment-methods/" + paymentMethod, "{\"nickname\":\"Invasor\"}");
        url(tests, HttpMethod.DELETE, "/me/payment-methods/" + paymentMethod, null);
        url(tests, HttpMethod.GET, "/me/favorites/" + favorite, null);
        url(tests, HttpMethod.DELETE, "/me/favorites/" + favorite, null);
        url(tests, HttpMethod.PUT, "/me/cart/items/" + cartItem, "{\"quantity\":7}");
        url(tests, HttpMethod.DELETE, "/me/cart/items/" + cartItem, null);
        url(tests, HttpMethod.GET, "/me/orders/" + pendingOrder, null);
        url(tests, HttpMethod.GET, "/me/orders/" + pendingOrder + "/status-history", null);
        url(tests, HttpMethod.POST, "/me/orders/" + pendingOrder + "/cancel", null);
        url(tests, HttpMethod.GET, "/me/orders/" + pendingOrder + "/payments", null);
        url(tests, HttpMethod.POST, "/me/orders/" + pendingOrder + "/payments",
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"4111111111111111\"}");
        url(tests, HttpMethod.GET, "/me/payments/" + pixPayment, null);
        url(tests, HttpMethod.POST, "/me/payments/" + pixPayment + "/cancel", null);
        url(tests, HttpMethod.POST, "/me/order-items/" + deliveredItem + "/review", "{\"rating\":1,\"comment\":\"ruim\"}");
        url(tests, HttpMethod.PUT, "/me/reviews/" + review, "{\"rating\":1,\"comment\":\"ruim\"}");
        url(tests, HttpMethod.DELETE, "/me/reviews/" + review, null);

        // No corpo: 400 e nada muda
        body(tests, "checkout com o endereço de A", HttpMethod.POST, "/me/orders",
                "{\"addressId\":" + address + "}");
        body(tests, "checkout com um item do carrinho de A", HttpMethod.POST, "/me/orders",
                "{\"addressId\":" + intruderAddress + ",\"cartItemIds\":[" + cartItem + "]}");
        body(tests, "pagamento com o cartão salvo de A", HttpMethod.POST, "/me/orders/" + intruderOrder + "/payments",
                "{\"method\":\"CREDIT_CARD\",\"savedPaymentMethodId\":" + paymentMethod + "}");

        // Controles: as mesmas leituras pelo dono respondem 200 (os ids são de recursos que existem)
        for (String uri : List.of("/me/addresses/" + address, "/me/phones/" + phone,
                "/me/payment-methods/" + paymentMethod, "/me/favorites/" + favorite, "/me/orders/" + pendingOrder,
                "/me/orders/" + pendingOrder + "/status-history",
                "/me/orders/" + pendingOrder + "/payments", "/me/payments/" + pixPayment)) {
            tests.add(DynamicTest.dynamicTest("controle: o dono lê GET " + uri, () ->
                    assertThat(call(HttpMethod.GET, uri, owner.accessToken(), null).status()).isEqualTo(200)));
        }
        tests.add(DynamicTest.dynamicTest("controle: o item do carrinho e a avaliação de A continuam no banco", () -> {
            assertThat(count("SELECT COUNT(*) FROM cart_item WHERE id = ?", cartItem)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM review WHERE id = ?", review)).isEqualTo(1);
        }));
        return tests.stream();
    }

    private void url(List<DynamicTest> tests, HttpMethod method, String uri, String body) {
        tests.add(DynamicTest.dynamicTest("URL: " + method + " " + uri + " → 404", () -> {
            String before = snapshot();
            Response response = call(method, uri, intruder.accessToken(), body);
            assertThat(response.status()).as("%s %s: %s", method, uri, response.body()).isEqualTo(404);
            assertApiError(response);
            assertThat(snapshot()).as("estado dos recursos de A e de B").isEqualTo(before);
        }));
    }

    private void body(List<DynamicTest> tests, String name, HttpMethod method, String uri, String body) {
        tests.add(DynamicTest.dynamicTest("corpo: " + name + " → 400", () -> {
            String before = snapshot();
            Response response = call(method, uri, intruder.accessToken(), body);
            assertThat(response.status()).as("%s: %s", name, response.body()).isEqualTo(400);
            assertApiError(response);
            assertThat(snapshot()).as("estado dos recursos de A e de B").isEqualTo(before);
        }));
    }

    // Retrato do que A e B têm no banco: qualquer gravação indevida muda o texto
    private String snapshot() {
        return jdbc.queryForObject("""
                SELECT CONCAT_WS(' | ',
                  (SELECT GROUP_CONCAT(CONCAT(id, ':', street, ':', active) ORDER BY id) FROM address WHERE person_id IN (?, ?)),
                  (SELECT GROUP_CONCAT(CONCAT(id, ':', number) ORDER BY id) FROM phone WHERE person_id IN (?, ?)),
                  (SELECT GROUP_CONCAT(CONCAT(id, ':', nickname) ORDER BY id) FROM saved_payment_method WHERE client_id IN (?, ?)),
                  (SELECT GROUP_CONCAT(id ORDER BY id) FROM favorite WHERE client_id IN (?, ?)),
                  (SELECT GROUP_CONCAT(CONCAT(ci.id, ':', ci.quantity) ORDER BY ci.id) FROM cart_item ci
                      JOIN cart c ON c.id = ci.cart_id WHERE c.client_id IN (?, ?)),
                  (SELECT GROUP_CONCAT(CONCAT(id, ':', status) ORDER BY id) FROM orders WHERE client_id IN (?, ?)),
                  (SELECT GROUP_CONCAT(CONCAT(p.id, ':', p.status) ORDER BY p.id) FROM payment p
                      JOIN orders o ON o.id = p.order_id WHERE o.client_id IN (?, ?)),
                  (SELECT GROUP_CONCAT(CONCAT(r.id, ':', r.rating, ':', IFNULL(r.comment, '')) ORDER BY r.id) FROM review r
                      JOIN order_item oi ON oi.id = r.order_item_id JOIN orders o ON o.id = oi.order_id
                      WHERE o.client_id IN (?, ?)),
                  (SELECT COUNT(*) FROM order_status_history h JOIN orders o ON o.id = h.order_id
                      WHERE o.client_id IN (?, ?)))""", String.class,
                ownerId, intruderId, ownerId, intruderId, ownerId, intruderId, ownerId, intruderId,
                ownerId, intruderId, ownerId, intruderId, ownerId, intruderId, ownerId, intruderId,
                ownerId, intruderId);
    }

    private long count(String sql, long id) {
        return jdbc.queryForObject(sql, Long.class, id);
    }

    private long created(Response response, String what) {
        assertThat(response.status()).as("%s: %s", what, response.body()).isIn(200, 201);
        return response.json().get("id").asLong();
    }

    // A: endereço, telefone, cartão salvo, favorito, pedido aguardando PIX, pedido entregue com avaliação
    // e um item no carrinho. B: endereço, um pedido próprio aguardando pagamento
    private void createResources() {
        String ownerEmail = registerClient("bola.owner");
        String intruderEmail = registerClient("bola.intruder");
        owner = session(ownerEmail);
        intruder = session(intruderEmail);
        ownerId = personId(ownerEmail);
        intruderId = personId(intruderEmail);
        String admin = login(ADMIN_EMAIL, SEED_PASSWORD);
        String a = owner.accessToken();

        address = created(call(HttpMethod.POST, "/me/addresses", a, ADDRESS), "endereço de A");
        phone = created(call(HttpMethod.POST, "/me/phones", a, "{\"number\":\"45999990001\"}"), "telefone de A");
        paymentMethod = created(call(HttpMethod.POST, "/me/payment-methods", a,
                "{\"type\":\"CREDIT_CARD\",\"nickname\":\"Cartão de A\",\"data\":\"4111111111111111\"}"), "cartão de A");
        favorite = created(call(HttpMethod.POST, "/me/favorites", a, "{\"productId\":1}"), "favorito de A");

        // Pedido entregue → avaliação
        addToCart(a, 1);
        long deliveredOrder = checkout(a, address, "pedido entregue de A");
        assertThat(call(HttpMethod.POST, "/me/orders/" + deliveredOrder + "/payments", a,
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"4111111111111111\"}").status()).isEqualTo(201);
        for (String status : List.of("SHIPPED", "DELIVERED")) {
            Response response = call(HttpMethod.PUT, "/orders/" + deliveredOrder + "/status", admin,
                    "{\"status\":\"" + status + "\",\"notes\":\"auditoria\"}");
            assertThat(response.status()).as("pedido → %s: %s", status, response.body()).isEqualTo(200);
        }
        deliveredItem = jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, deliveredOrder);
        review = created(call(HttpMethod.POST, "/me/order-items/" + deliveredItem + "/review", a,
                "{\"rating\":5,\"comment\":\"ótimo\"}"), "avaliação de A");
        // Um segundo item precisa existir para B tentar avaliar sem colidir com a regra de uma avaliação por item
        addToCart(a, 3);
        long secondDelivered = checkout(a, address, "segundo pedido entregue de A");
        call(HttpMethod.POST, "/me/orders/" + secondDelivered + "/payments", a,
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"4111111111111111\"}");
        for (String status : List.of("SHIPPED", "DELIVERED")) {
            call(HttpMethod.PUT, "/orders/" + secondDelivered + "/status", admin,
                    "{\"status\":\"" + status + "\",\"notes\":\"auditoria\"}");
        }
        deliveredItem = jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, secondDelivered);

        // Pedido aguardando pagamento com PIX pendente
        addToCart(a, 2);
        pendingOrder = checkout(a, address, "pedido pendente de A");
        pixPayment = created(call(HttpMethod.POST, "/me/orders/" + pendingOrder + "/payments", a,
                "{\"method\":\"PIX\"}"), "PIX de A");

        // Item que fica no carrinho de A
        addToCart(a, 5);
        cartItem = jdbc.queryForObject("""
                SELECT ci.id FROM cart_item ci JOIN cart c ON c.id = ci.cart_id
                WHERE c.client_id = ? AND ci.product_id = 5""", Long.class, ownerId);

        // B tem endereço, um pedido próprio aguardando pagamento e um item no carrinho
        String b = intruder.accessToken();
        intruderAddress = created(call(HttpMethod.POST, "/me/addresses", b, ADDRESS), "endereço de B");
        addToCart(b, 2);
        intruderOrder = checkout(b, intruderAddress, "pedido de B");
        addToCart(b, 1);
    }

    private void addToCart(String token, long productId) {
        Response response = call(HttpMethod.POST, "/me/cart/items", token,
                "{\"productId\":" + productId + ",\"quantity\":1}");
        assertThat(response.status()).as("carrinho: %s", response.body()).isIn(200, 201);
    }

    private long checkout(String token, long addressId, String what) {
        return created(call(HttpMethod.POST, "/me/orders", token, "{\"addressId\":" + addressId + "}"), what);
    }
}
