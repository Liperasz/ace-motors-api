package io.github.liperasz.acemotors.audit.lifecycle;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de ciclo de vida: monta clientes, cupons e pedidos pela própria API e lê o efeito
// direto no banco. O tempo nunca é esperado: as datas são movidas no banco (ex.: desativação há 30 dias)
abstract class LifecycleTestSupport extends AuditTestBase {

    protected static final String PASSWORD = "senha-forte-123";

    // Válido pelo algoritmo de Luhn: o pagamento é aprovado
    protected static final String VALID_CARD = "4111111111111111";

    // Produto 1 do seed: ACTIVE
    protected static final long SEED_PRODUCT = 1L;

    // O "dia" de negócio segue o fuso configurado do projeto (R-24), não o do sistema
    protected static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Properties MESSAGES = loadMessages();

    @Value("${app.oauth.clients[0].secret}")
    private String angularSecret;

    protected record Response(int status, String body, HttpHeaders headers) {

        JsonNode json() {
            return JSON.readTree(body == null || body.isBlank() ? "null" : body);
        }

        long id() {
            return json().get("id").asLong();
        }
    }

    // Cliente de teste com a sessão (access + refresh) e o endereço já criados
    protected record Buyer(String name, String email, long id, String token, String refreshToken, long addressId) {

    }

    protected Response call(HttpMethod method, String uri, String bearer, String jsonBody) {
        return call(method, uri, bearer, jsonBody, headers -> { });
    }

    // extraHeaders permite simular o IP enviado pelo proxy (X-Forwarded-For)
    protected Response call(HttpMethod method, String uri, String bearer, String jsonBody,
                            Consumer<HttpHeaders> extraHeaders) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(uri).headers(extraHeaders);
        if (bearer != null) {
            spec.headers(headers -> headers.setBearerAuth(bearer));
        }
        if (jsonBody != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(jsonBody);
        }
        return toResponse(spec.exchange().returnResult(String.class));
    }

    private static Response toResponse(EntityExchangeResult<String> result) {
        return new Response(result.getStatus().value(), result.getResponseBody(), result.getResponseHeaders());
    }

    protected Response expectStatus(Response response, int status, String step) {
        assertThat(response.status()).as("%s: %s", step, response.body()).isEqualTo(status);
        return response;
    }

    // Autenticação com o cookie do refresh token

    protected Response passwordLogin(String email, String password) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("username", email);
        form.add("password", password);
        return tokenRequest(form, null);
    }

    protected Response refresh(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        return tokenRequest(form, refreshToken);
    }

    private Response tokenRequest(MultiValueMap<String, String> form, String cookie) {
        RestTestClient.RequestBodySpec spec = client.post().uri("/oauth/token")
                .headers(headers -> {
                    headers.setBasicAuth("angular", angularSecret);
                    if (cookie != null) {
                        headers.add(HttpHeaders.COOKIE, "refreshToken=" + cookie);
                    }
                })
                .contentType(MediaType.APPLICATION_FORM_URLENCODED);
        return toResponse(spec.body(form).exchange().returnResult(String.class));
    }

    protected static String refreshCookie(Response response) {
        return response.headers().getOrEmpty(HttpHeaders.SET_COOKIE).stream()
                .filter(cookie -> cookie.startsWith("refreshToken=") && !cookie.startsWith("refreshToken=;"))
                .map(cookie -> cookie.substring("refreshToken=".length(), cookie.indexOf(';')))
                .findFirst().orElse(null);
    }

    protected String adminToken() {
        return login(ADMIN_EMAIL, SEED_PASSWORD);
    }

    protected long personId(String email) {
        return jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
    }

    protected Buyer newBuyer(String prefix) {
        return newBuyer(prefix, "Cliente " + prefix, "Rua A");
    }

    protected Buyer newBuyer(String prefix, String name, String street) {
        String email = uniqueEmail(prefix);
        expectStatus(register(name, email), 201, "cadastro");
        Response login = expectStatus(passwordLogin(email, PASSWORD), 200, "login");
        String token = login.json().get("access_token").asString();
        long addressId = expectStatus(call(HttpMethod.POST, "/me/addresses", token, addressJson(street)),
                201, "endereço").id();
        return new Buyer(name, email, personId(email), token, refreshCookie(login), addressId);
    }

    protected Response register(String name, String email) {
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        if (response.status() == 201) {
            confirmEmail(email);
        }
        return response;
    }

    protected static String addressJson(String street) {
        return "{\"street\":\"" + street + "\",\"number\":\"10\",\"neighborhood\":\"Centro\",\"city\":\"Cascavel\","
                + "\"state\":\"PR\",\"zipCode\":\"85800-000\"}";
    }

    // Cupons

    protected static LocalDate today() {
        return LocalDate.now(BUSINESS_ZONE);
    }

    protected static String uniqueCode() {
        return "D" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    protected static String couponJson(String code, String type, String value, LocalDate start,
                                       LocalDate expiration, int maxUsage) {
        return "{\"code\":\"" + code + "\",\"type\":\"" + type + "\",\"value\":" + value
                + ",\"startDate\":\"" + start + "\",\"expirationDate\":\"" + expiration
                + "\",\"maxUsage\":" + maxUsage + "}";
    }

    protected Response createCoupon(String code, LocalDate start, LocalDate expiration, int maxUsage) {
        return call(HttpMethod.POST, "/coupons", adminToken(),
                couponJson(code, "PERCENTAGE", "10", start, expiration, maxUsage));
    }

    // Cupom de 10%, válido de ontem a daqui a um ano; devolve o id
    protected long newCoupon(int maxUsage) {
        return expectStatus(createCoupon(uniqueCode(), today().minusDays(1), today().plusYears(1), maxUsage),
                201, "cupom").id();
    }

    protected long newCoupon(String type, String value, int maxUsage) {
        return expectStatus(call(HttpMethod.POST, "/coupons", adminToken(), couponJson(uniqueCode(), type, value,
                today().minusDays(1), today().plusYears(1), maxUsage)), 201, "cupom").id();
    }

    protected String couponCode(long couponId) {
        return jdbc.queryForObject("SELECT code FROM coupon WHERE id = ?", String.class, couponId);
    }

    protected int couponUsage(long couponId) {
        return jdbc.queryForObject("SELECT current_usage FROM coupon WHERE id = ?", Integer.class, couponId);
    }

    protected int couponMaxUsage(long couponId) {
        return jdbc.queryForObject("SELECT max_usage FROM coupon WHERE id = ?", Integer.class, couponId);
    }

    // I-09: pedidos que ainda "seguram" um uso do cupom
    protected int openOrdersWithCoupon(long couponId) {
        return count("SELECT COUNT(*) FROM orders WHERE coupon_id = ? AND status <> 'CANCELLED'", couponId);
    }

    // Carrinho, checkout e pagamento

    protected void addToCart(Buyer buyer, long productId, int quantity) {
        expectStatus(call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + productId + ",\"quantity\":" + quantity + "}"), 201, "carrinho");
    }

    protected Response checkout(Buyer buyer, long addressId, String couponCode) {
        String coupon = couponCode == null ? "" : ",\"couponCode\":\"" + couponCode + "\"";
        return call(HttpMethod.POST, "/me/orders", buyer.token(), "{\"addressId\":" + addressId + coupon + "}");
    }

    // Produto 1 no carrinho e checkout com o cupom; devolve o id do pedido
    protected long checkoutWithCoupon(Buyer buyer, long couponId) {
        addToCart(buyer, SEED_PRODUCT, 1);
        return expectStatus(checkout(buyer, buyer.addressId(), couponCode(couponId)), 201, "checkout").id();
    }

    protected Response payByCard(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(),
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + VALID_CARD + "\"}");
    }

    protected Response payByPix(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(), "{\"method\":\"PIX\"}");
    }

    protected Response changeOrderStatus(long orderId, String status) {
        return call(HttpMethod.PUT, "/orders/" + orderId + "/status", adminToken(),
                "{\"status\":\"" + status + "\",\"notes\":\"teste de ciclo de vida\"}");
    }

    protected Response clientCancel(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/cancel", buyer.token(), null);
    }

    protected Response changeClientStatus(long clientId, String status) {
        return call(HttpMethod.PUT, "/clients/" + clientId + "/status", adminToken(),
                "{\"status\":\"" + status + "\",\"notes\":\"teste de ciclo de vida\"}");
    }

    protected Response deactivate(Buyer buyer) {
        return call(HttpMethod.DELETE, "/me", buyer.token(), null);
    }

    // Leituras direto no banco

    protected String orderStatus(long orderId) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId);
    }

    protected String clientStatus(long clientId) {
        return jdbc.queryForObject("SELECT status FROM client WHERE id = ?", String.class, clientId);
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    protected int cartItems(long clientId) {
        return count("SELECT COUNT(*) FROM cart_item i JOIN cart c ON c.id = i.cart_id WHERE c.client_id = ?",
                clientId);
    }

    // Sessões (refresh tokens) que ainda renovariam o acesso
    protected int liveSessions(long personId) {
        return count("""
                SELECT COUNT(*) FROM refresh_token
                WHERE person_id = ? AND revoked_at IS NULL AND expires_at > NOW(6)""", personId);
    }

    // Move a desativação para "agora − (30 dias + minutos)"; minutos negativos ficam dentro do prazo
    protected void deactivatedDaysAgo(long clientId, int days, int extraMinutes) {
        jdbc.update("""
                UPDATE client SET deactivated_at = NOW(6) - INTERVAL ? DAY - INTERVAL ? MINUTE WHERE id = ?""",
                days, extraMinutes, clientId);
    }

    // Erro no formato da API com a mensagem de uma das chaves aceitas
    protected static void assertError(Response response, int status, String... keys) {
        assertThat(response.status()).as("status HTTP; corpo: %s", response.body()).isEqualTo(status);
        if (keys.length == 0) {
            return;
        }
        List<String> expected = Arrays.stream(keys).map(LifecycleTestSupport::message).toList();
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
                LifecycleTestSupport.class.getResourceAsStream("/messages.properties"), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return properties;
    }
}
