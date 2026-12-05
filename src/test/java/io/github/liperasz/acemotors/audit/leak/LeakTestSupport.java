package io.github.liperasz.acemotors.audit.leak;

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
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

// Apoio da família F (vazamento e mass assignment): chamadas HTTP cruas, clientes e pedidos criados pela
// própria API e o oráculo "campo proibido no corpo é recusado ou ignorado, nunca aceito"
abstract class LeakTestSupport extends AuditTestBase {

    protected static final String PASSWORD = "senha-forte-123";

    // Válido pelo algoritmo de Luhn: pagamento aprovado
    protected static final String VALID_CARD = "4111111111111111";

    // Categoria 1 do seed
    protected static final long SEED_CATEGORY = 1L;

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

    protected record Buyer(String name, String email, long id, String token, long addressId) {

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

    protected static String message(String key) {
        return MESSAGES.getProperty(key);
    }

    protected Buyer newBuyer(String prefix) {
        String email = uniqueEmail(prefix);
        String name = "Cliente " + prefix + " Sobrenome" + UUID.randomUUID().toString().substring(0, 6);
        expectStatus(call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"),
                201, "cadastro");
        confirmEmail(email);
        String token = login(email, PASSWORD);
        long addressId = expectStatus(call(HttpMethod.POST, "/me/addresses", token, addressJson("Rua " + prefix)),
                201, "endereço").id();
        long id = jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
        return new Buyer(name, email, id, token, addressId);
    }

    protected static String addressJson(String street) {
        return "{\"street\":\"" + street + "\",\"number\":\"10\",\"neighborhood\":\"Centro\",\"city\":\"Cascavel\","
                + "\"state\":\"PR\",\"zipCode\":\"85800-000\"}";
    }

    protected static String productJson(String name, BigDecimal price) {
        return "{\"name\":\"" + name + "\",\"price\":" + price.toPlainString()
                + ",\"categoryIds\":[" + SEED_CATEGORY + "]}";
    }

    protected long newProduct(String admin, BigDecimal price) {
        return expectStatus(call(HttpMethod.POST, "/products", admin,
                productJson("Produto " + UUID.randomUUID().toString().substring(0, 8), price)), 201, "produto").id();
    }

    protected void addToCart(Buyer buyer, long productId, int quantity) {
        expectStatus(call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + productId + ",\"quantity\":" + quantity + "}"), 201, "carrinho");
    }

    // Pedido AWAITING_PAYMENT com um item do produto informado
    protected long newOrder(Buyer buyer, long productId) {
        addToCart(buyer, productId, 1);
        return expectStatus(call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + "}"), 201, "checkout").id();
    }

    protected void payWithCard(Buyer buyer, long orderId) {
        expectStatus(call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(),
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + VALID_CARD + "\"}"), 201, "pagamento");
    }

    protected void changeOrderStatus(String admin, long orderId, String status) {
        expectStatus(call(HttpMethod.PUT, "/orders/" + orderId + "/status", admin,
                "{\"status\":\"" + status + "\",\"notes\":\"auditoria\"}"), 200, "status " + status);
    }

    // Pedido pago, enviado e entregue; devolve o id do item (pronto para ser avaliado)
    protected long deliveredOrderItem(Buyer buyer, String admin, long productId) {
        long orderId = newOrder(buyer, productId);
        payWithCard(buyer, orderId);
        changeOrderStatus(admin, orderId, "SHIPPED");
        changeOrderStatus(admin, orderId, "DELIVERED");
        return jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, orderId);
    }

    protected long newReview(Buyer buyer, long orderItemId, String comment) {
        return expectStatus(call(HttpMethod.POST, "/me/order-items/" + orderItemId + "/review", buyer.token(),
                "{\"rating\":5,\"comment\":\"" + comment + "\"}"), 201, "avaliação").id();
    }

    // Acrescenta um campo ao objeto JSON válido: {"a":1} + "\"x\":2" → {"a":1,"x":2}
    protected static String withField(String validJson, String extraField) {
        String trimmed = validJson.trim();
        return trimmed.substring(0, trimmed.length() - 1) + "," + extraField + "}";
    }

    protected long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    // Oráculo da família F: o campo proibido é recusado (400 "Mensagem inválida", sem efeito) ou ignorado
    // (2xx e o banco mostra que o valor enviado não foi aplicado). Qualquer outro resultado falha
    protected void assertRejectedOrIgnored(Response response, Runnable whenRejected, Runnable whenIgnored) {
        int status = response.status();
        if (status == 400) {
            assertThat(response.body()).as("motivo da recusa").contains(message("message.invalid"));
            whenRejected.run();
        } else if (status >= 200 && status < 300) {
            whenIgnored.run();
        } else {
            fail("esperado 400 (recusado) ou 2xx (ignorado), obtido %d: %s", status, response.body());
        }
    }

    private static Properties loadMessages() {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                LeakTestSupport.class.getResourceAsStream("/messages.properties"), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return properties;
    }
}
