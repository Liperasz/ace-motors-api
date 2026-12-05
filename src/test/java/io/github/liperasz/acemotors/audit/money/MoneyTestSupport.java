package io.github.liperasz.acemotors.audit.money;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de dinheiro: produtos com o preço pedido, cupons, carrinho, checkout e pagamento
// pela própria API; os valores gravados são lidos direto no banco (DECIMAL(12,2) → BigDecimal com 2 casas)
abstract class MoneyTestSupport extends AuditTestBase {

    protected static final String PASSWORD = "senha-forte-123";

    // Válido pelo algoritmo de Luhn: o pagamento é aprovado
    protected static final String VALID_CARD = "4111111111111111";

    // Categoria 1 do seed
    private static final long SEED_CATEGORY = 1L;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Properties MESSAGES = loadMessages();

    protected record Response(int status, String body) {

        JsonNode json() {
            return JSON.readTree(body == null || body.isBlank() ? "null" : body);
        }

        long id() {
            return json().get("id").asLong();
        }
    }

    protected record Buyer(String email, long id, String token, long addressId) {

    }

    // Linha do carrinho: produto criado com o preço pedido e a quantidade comprada
    protected record Line(long productId, BigDecimal price, int quantity) {

    }

    // Valores gravados do pedido
    protected record OrderValues(String status, BigDecimal subtotal, BigDecimal discount, BigDecimal total) {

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
        return new Response(result.getStatus().value(), result.getResponseBody());
    }

    protected Response expectStatus(Response response, int status, String step) {
        assertThat(response.status()).as("%s: %s", step, response.body()).isEqualTo(status);
        return response;
    }

    protected String adminToken() {
        return login(ADMIN_EMAIL, SEED_PASSWORD);
    }

    protected Buyer newBuyer(String prefix) {
        return newBuyer(prefix, "Rua A");
    }

    protected Buyer newBuyer(String prefix, String street) {
        String email = uniqueEmail(prefix);
        expectStatus(call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente " + prefix + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"),
                201, "cadastro");
        confirmEmail(email);
        String token = login(email, PASSWORD);
        long addressId = expectStatus(call(HttpMethod.POST, "/me/addresses", token, addressJson(street)),
                201, "endereço").id();
        long id = jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
        return new Buyer(email, id, token, addressId);
    }

    protected static String addressJson(String street) {
        return "{\"street\":\"" + street + "\",\"number\":\"10\",\"neighborhood\":\"Centro\",\"city\":\"Cascavel\","
                + "\"state\":\"PR\",\"zipCode\":\"85800-000\"}";
    }

    protected static String productJson(String name, BigDecimal price) {
        return "{\"name\":\"" + name + "\",\"price\":" + price.toPlainString()
                + ",\"categoryIds\":[" + SEED_CATEGORY + "]}";
    }

    protected Response createProduct(String admin, String name, BigDecimal price) {
        return call(HttpMethod.POST, "/products", admin, productJson(name, price));
    }

    protected long newProduct(String admin, BigDecimal price) {
        return expectStatus(createProduct(admin, "Produto " + price.toPlainString(), price), 201, "produto").id();
    }

    protected Response changeProductPrice(String admin, long productId, BigDecimal price) {
        return call(HttpMethod.PUT, "/products/" + productId, admin, productJson("Produto " + productId, price));
    }

    protected static String uniqueCode() {
        return "C" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    protected static String couponJson(String code, String type, BigDecimal value) {
        return "{\"code\":\"" + code + "\",\"type\":\"" + type + "\",\"value\":" + value.toPlainString()
                + ",\"startDate\":\"" + LocalDate.now().minusDays(1) + "\",\"expirationDate\":\""
                + LocalDate.now().plusYears(1) + "\",\"maxUsage\":100}";
    }

    protected Response createCoupon(String admin, String code, String type, BigDecimal value) {
        return call(HttpMethod.POST, "/coupons", admin, couponJson(code, type, value));
    }

    // Cupom novo, válido hoje; devolve o código
    protected String newCoupon(String admin, String type, BigDecimal value) {
        String code = uniqueCode();
        expectStatus(createCoupon(admin, code, type, value), 201, "cupom");
        return code;
    }

    protected void addToCart(Buyer buyer, long productId, int quantity) {
        expectStatus(call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + productId + ",\"quantity\":" + quantity + "}"), 201, "carrinho");
    }

    protected Response checkout(Buyer buyer, String couponCode) {
        String coupon = couponCode == null ? "" : ",\"couponCode\":\"" + couponCode + "\"";
        return call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + coupon + "}");
    }

    protected long checkoutOk(Buyer buyer, String couponCode) {
        return expectStatus(checkout(buyer, couponCode), 201, "checkout").id();
    }

    protected Response payByCard(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(),
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + VALID_CARD + "\"}");
    }

    protected Response payByPix(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(), "{\"method\":\"PIX\"}");
    }

    protected Response readOrder(Buyer buyer, long orderId) {
        return expectStatus(call(HttpMethod.GET, "/me/orders/" + orderId, buyer.token(), null), 200, "leitura do pedido");
    }

    // Leituras direto no banco

    protected OrderValues orderValues(long orderId) {
        return jdbc.queryForObject("SELECT status, subtotal, discount, total FROM orders WHERE id = ?",
                (rs, n) -> new OrderValues(rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4)), orderId);
    }

    protected List<Map<String, Object>> orderItems(long orderId) {
        return jdbc.queryForList(
                "SELECT product_id, quantity, unit_price, subtotal FROM order_item WHERE order_id = ? ORDER BY id",
                orderId);
    }

    protected BigDecimal snapshotTotal(long orderId) {
        return jdbc.queryForObject("SELECT total_snapshot FROM order_snapshot WHERE order_id = ?",
                BigDecimal.class, orderId);
    }

    protected String snapshotAddress(long orderId) {
        return jdbc.queryForObject("SELECT address_snapshot FROM order_snapshot WHERE order_id = ?",
                String.class, orderId);
    }

    protected List<Map<String, Object>> payments(long orderId) {
        return jdbc.queryForList("SELECT status, amount FROM payment WHERE order_id = ? ORDER BY id", orderId);
    }

    protected BigDecimal productPrice(long productId) {
        return jdbc.queryForObject("SELECT price FROM product WHERE id = ?", BigDecimal.class, productId);
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    protected static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    // Erro no formato da API com a mensagem de uma das chaves aceitas
    protected static void assertError(Response response, int status, String... keys) {
        assertThat(response.status()).as("status HTTP; corpo: %s", response.body()).isEqualTo(status);
        if (keys.length == 0) {
            return;
        }
        JsonNode json = response.json();
        assertThat(json.isArray() && !json.isEmpty())
                .as("corpo do erro deveria ser a lista padrão, veio: %s", response.body()).isTrue();
        assertThat(json.get(0).get("userMessage").asString())
                .as("mensagem do erro (chaves aceitas: %s)", List.of(keys))
                .isIn(List.of(keys).stream().map(MoneyTestSupport::message).toList());
    }

    protected static String message(String key) {
        String text = MESSAGES.getProperty(key);
        assertThat(text).as("chave %s no messages.properties", key).isNotNull();
        return text;
    }

    private static Properties loadMessages() {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                MoneyTestSupport.class.getResourceAsStream("/messages.properties"), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return properties;
    }
}
