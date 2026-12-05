package io.github.liperasz.acemotors.audit.state;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de máquina de estado: monta cada entidade no estado de partida pela própria API
// (os passos de montagem conferem o próprio resultado) e tira um retrato do banco para provar que
// uma transição recusada não deixou efeito colateral
abstract class StateTestSupport extends AuditTestBase {

    protected static final String PASSWORD = "senha-forte-123";

    // Válido pelo algoritmo de Luhn (aprovado) e inválido (recusado)
    protected static final String VALID_CARD = "4111111111111111";

    protected static final String INVALID_CARD = "4111111111111112";

    // Produto 1 do seed: ACTIVE
    protected static final long SEED_PRODUCT = 1L;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String ADDRESS = """
            {"street":"Rua A","number":"10","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-000"}""";

    // As mensagens da API são o contrato do erro: a chave esperada vira o texto do messages.properties
    private static final Properties MESSAGES = loadMessages();

    protected record Response(int status, String body, HttpHeaders headers) {

        JsonNode json() {
            return JSON.readTree(body == null || body.isBlank() ? "null" : body);
        }

        long id() {
            return json().get("id").asLong();
        }
    }

    // Cliente de teste com a sessão e o endereço já criados
    protected record Buyer(String email, long id, String token, long addressId) {

    }

    // Pedido montado no estado de partida: cupom próprio (para acompanhar o contador) e o último pagamento
    protected record OrderFixture(Buyer buyer, long orderId, long couponId, Long paymentId) {

    }

    protected Response call(HttpMethod method, String uri, String bearer, String jsonBody) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(uri);
        if (bearer != null) {
            spec.headers(headers -> headers.setBearerAuth(bearer));
        }
        if (jsonBody != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(jsonBody);
        }
        EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);
        return new Response(result.getStatus().value(), result.getResponseBody(), result.getResponseHeaders());
    }

    protected Response expectStatus(Response response, int status, String step) {
        assertThat(response.status()).as("%s: %s", step, response.body()).isEqualTo(status);
        return response;
    }

    protected String adminToken() {
        return login(ADMIN_EMAIL, SEED_PASSWORD);
    }

    protected long adminId() {
        return personId(ADMIN_EMAIL);
    }

    protected long personId(String email) {
        return jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
    }

    protected Buyer newBuyer(String prefix) {
        String email = uniqueEmail(prefix);
        expectStatus(call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente " + prefix + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"),
                201, "cadastro");
        confirmEmail(email);
        String token = login(email, PASSWORD);
        long addressId = expectStatus(call(HttpMethod.POST, "/me/addresses", token, ADDRESS), 201, "endereço").id();
        return new Buyer(email, personId(email), token, addressId);
    }

    // Cupom novo, válido hoje, com folga de usos
    protected long newCoupon(String type, String value) {
        String code = "B" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String body = "{\"code\":\"" + code + "\",\"type\":\"" + type + "\",\"value\":" + value
                + ",\"startDate\":\"" + LocalDate.now().minusDays(1) + "\",\"expirationDate\":\""
                + LocalDate.now().plusYears(1) + "\",\"maxUsage\":100}";
        return expectStatus(call(HttpMethod.POST, "/coupons", adminToken(), body), 201, "cupom").id();
    }

    protected String couponCode(long couponId) {
        return jdbc.queryForObject("SELECT code FROM coupon WHERE id = ?", String.class, couponId);
    }

    protected long checkout(Buyer buyer, long couponId) {
        expectStatus(call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + SEED_PRODUCT + ",\"quantity\":1}"), 201, "carrinho");
        Response order = expectStatus(call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + ",\"couponCode\":\"" + couponCode(couponId) + "\"}"),
                201, "checkout");
        return order.id();
    }

    protected Response payByCard(Buyer buyer, long orderId, String card) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(),
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + card + "\"}");
    }

    protected Response payByPix(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(), "{\"method\":\"PIX\"}");
    }

    protected Response changeOrderStatus(String token, long orderId, String status) {
        return call(HttpMethod.PUT, "/orders/" + orderId + "/status", token,
                "{\"status\":\"" + status + "\",\"notes\":\"teste de transição\"}");
    }

    // Pedido no estado pedido, pelo caminho normal: checkout → cartão aprovado → envio → entrega.
    // CANCELLED sai de um pedido pago (o pagamento fica REFUNDED: a transição proibida não pode "desestornar")
    protected OrderFixture orderIn(String state) {
        Buyer buyer = newBuyer("order-" + state.toLowerCase());
        long couponId = newCoupon("PERCENTAGE", "10");
        long orderId = checkout(buyer, couponId);
        Long paymentId = null;
        if (!state.equals("AWAITING_PAYMENT")) {
            Response payment = expectStatus(payByCard(buyer, orderId, VALID_CARD), 201, "pagamento");
            paymentId = payment.id();
            String admin = adminToken();
            switch (state) {
                case "PAID" -> {
                }
                case "SHIPPED" -> expectStatus(changeOrderStatus(admin, orderId, "SHIPPED"), 200, "envio");
                case "DELIVERED" -> {
                    expectStatus(changeOrderStatus(admin, orderId, "SHIPPED"), 200, "envio");
                    expectStatus(changeOrderStatus(admin, orderId, "DELIVERED"), 200, "entrega");
                }
                case "CANCELLED" -> expectStatus(changeOrderStatus(admin, orderId, "CANCELLED"), 200, "cancelamento");
                default -> throw new IllegalArgumentException(state);
            }
        }
        assertThat(orderStatus(orderId)).as("montagem do pedido").isEqualTo(state);
        return new OrderFixture(buyer, orderId, couponId, paymentId);
    }

    // Leituras direto no banco (o efeito é conferido sem passar pela API)

    protected String orderStatus(long orderId) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId);
    }

    protected int couponUsage(long couponId) {
        return jdbc.queryForObject("SELECT current_usage FROM coupon WHERE id = ?", Integer.class, couponId);
    }

    protected String paymentStatus(long paymentId) {
        return jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, paymentId);
    }

    protected List<String> paymentStatuses(long orderId) {
        return jdbc.queryForList("SELECT status FROM payment WHERE order_id = ? ORDER BY id", String.class, orderId);
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    protected List<Map<String, Object>> orderHistory(long orderId) {
        return jdbc.queryForList("""
                SELECT previous_status, new_status, changed_by_id FROM order_status_history
                WHERE order_id = ? ORDER BY id""", orderId);
    }

    protected List<Map<String, Object>> paymentHistory(long paymentId) {
        return jdbc.queryForList("""
                SELECT previous_status, new_status, changed_by_id FROM payment_status_history
                WHERE payment_id = ? ORDER BY id""", paymentId);
    }

    protected int paymentHistoryOfOrder(long orderId) {
        return count("""
                SELECT COUNT(*) FROM payment_status_history h JOIN payment p ON p.id = h.payment_id
                WHERE p.order_id = ?""", orderId);
    }

    // Tudo o que uma transição de pedido pode mexer: status, histórico, cupom e pagamentos
    protected record OrderSnapshot(String status, int history, int couponUsage, List<String> payments,
                                   int paymentHistory) {

    }

    protected OrderSnapshot snapshot(OrderFixture order) {
        return new OrderSnapshot(orderStatus(order.orderId()), orderHistory(order.orderId()).size(),
                couponUsage(order.couponId()), paymentStatuses(order.orderId()),
                paymentHistoryOfOrder(order.orderId()));
    }

    // Erro no formato da API com a mensagem de uma das chaves aceitas
    protected static void assertError(Response response, int status, String... keys) {
        assertThat(response.status()).as("status HTTP; corpo: %s", response.body()).isEqualTo(status);
        if (keys.length == 0) {
            return;
        }
        List<String> expected = Arrays.stream(keys).map(StateTestSupport::message).toList();
        JsonNode json = response.json();
        assertThat(json.isArray() && !json.isEmpty())
                .as("corpo do erro deveria ser a lista padrão, veio: %s", response.body()).isTrue();
        assertThat(json.get(0).get("userMessage").asString())
                .as("mensagem do erro (chaves aceitas: %s)", Arrays.toString(keys))
                .isIn(expected);
    }

    protected static String message(String key) {
        String text = MESSAGES.getProperty(key);
        assertThat(text).as("chave %s no messages.properties", key).isNotNull();
        return text;
    }

    private static Properties loadMessages() {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                StateTestSupport.class.getResourceAsStream("/messages.properties"), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return properties;
    }
}
