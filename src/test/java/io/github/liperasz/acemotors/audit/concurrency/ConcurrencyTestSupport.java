package io.github.liperasz.acemotors.audit.concurrency;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.junit.jupiter.api.Tag;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de concorrência: monta os dados pela API, larga N requisições HTTP ao mesmo tempo
// (todas as threads esperam num CountDownLatch e saem juntas) e confere as invariantes direto no banco.
// Cada teste roda em várias rodadas (@RepeatedTest): uma disputa pode aparecer em só algumas delas
@Tag("concurrency")
abstract class ConcurrencyTestSupport extends AuditTestBase {

    protected static final int THREADS = 10;

    protected static final int ROUNDS = 5;

    protected static final String PASSWORD = "senha-forte-123";

    // Válido pelo algoritmo de Luhn: o pagamento é aprovado
    protected static final String VALID_CARD = "4111111111111111";

    // Produto 1 do seed: ACTIVE
    protected static final long SEED_PRODUCT = 1L;

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Properties MESSAGES = loadMessages();

    @Value("${app.oauth.clients[0].secret}")
    private String angularSecret;

    private String adminToken;

    protected record Response(int status, String body, HttpHeaders headers) {

        JsonNode json() {
            return JSON.readTree(body == null || body.isBlank() ? "null" : body);
        }

        long id() {
            return json().get("id").asLong();
        }

        boolean success() {
            return status >= 200 && status < 300;
        }

        // Primeira mensagem de erro, para conferir o motivo da recusa
        String userMessage() {
            JsonNode json = json();
            return json != null && json.isArray() && !json.isEmpty() ? json.get(0).get("userMessage").asString() : null;
        }
    }

    // Cliente de teste com a sessão (access + refresh) e o endereço já criados
    protected record Buyer(String email, long id, String token, String refreshToken, long addressId) {

    }

    // Disputa

    // Larga as ações juntas: cada thread avisa que está pronta e espera o sinal de largada
    protected <T> List<T> race(int threads, IntFunction<T> action) {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return action.apply(index);
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).as("todas as threads prontas").isTrue();
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } catch (Exception ex) {
            throw new IllegalStateException("falha ao disputar as requisições", ex);
        } finally {
            pool.shutdownNow();
        }
    }

    protected static long successes(List<Response> responses) {
        return responses.stream().filter(Response::success).count();
    }

    // Resumo "status → quantidade" para as mensagens dos asserts
    protected static Map<Integer, Long> statusCount(List<Response> responses) {
        return responses.stream().collect(Collectors.groupingBy(Response::status, Collectors.counting()));
    }

    // Quem perde a disputa recebe um erro no formato da API, nunca 500: a recusa da regra (400, como se tivesse
    // chegado depois do vencedor) ou o 409 resource.conflict da disputa (R-05)
    protected static void assertLosers(List<Response> responses, String... keys) {
        List<String> expected = new ArrayList<>(Arrays.stream(keys).map(ConcurrencyTestSupport::message).toList());
        expected.add(message("resource.conflict"));
        for (Response response : responses) {
            if (response.success()) {
                continue;
            }
            assertThat(response.status()).as("status de quem perdeu; corpo: %s", response.body()).isIn(400, 409);
            assertThat(response.userMessage()).as("motivo da recusa (chaves aceitas: %s)", Arrays.toString(keys))
                    .isIn(expected);
        }
    }

    protected static String message(String key) {
        String text = MESSAGES.getProperty(key);
        assertThat(text).as("chave %s no messages.properties", key).isNotNull();
        return text;
    }

    // Chamadas à API

    protected Response call(HttpMethod method, String uri, String bearer, String jsonBody) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(uri);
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

    // Um login de administrador por teste (cada classe de teste ganha uma instância nova por rodada)
    protected String adminToken() {
        if (adminToken == null) {
            adminToken = login(ADMIN_EMAIL, SEED_PASSWORD);
        }
        return adminToken;
    }

    protected Response register(String name, String email) {
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        if (response.status() == 201) {
            confirmEmail(email);
        }
        return response;
    }

    protected Buyer newBuyer(String prefix) {
        String email = uniqueEmail(prefix);
        expectStatus(register("Cliente " + prefix, email), 201, "cadastro");
        Response login = expectStatus(passwordLogin(email, PASSWORD), 200, "login");
        String token = login.json().get("access_token").asString();
        long addressId = expectStatus(call(HttpMethod.POST, "/me/addresses", token, """
                {"street":"Rua A","number":"10","neighborhood":"Centro","city":"Cascavel","state":"PR",\
                "zipCode":"85800-000"}"""), 201, "endereço").id();
        return new Buyer(email, personId(email), token, refreshCookie(login), addressId);
    }

    // Cupom de 10%, válido de ontem a daqui a um ano; devolve o id
    protected long newCoupon(int maxUsage) {
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        String code = "E" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String body = "{\"code\":\"" + code + "\",\"type\":\"PERCENTAGE\",\"value\":10,\"startDate\":\""
                + today.minusDays(1) + "\",\"expirationDate\":\"" + today.plusYears(1) + "\",\"maxUsage\":"
                + maxUsage + "}";
        return expectStatus(call(HttpMethod.POST, "/coupons", adminToken(), body), 201, "cupom").id();
    }

    protected void addToCart(Buyer buyer) {
        expectStatus(call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + SEED_PRODUCT + ",\"quantity\":1}"), 201, "carrinho");
    }

    protected Response checkout(Buyer buyer, long couponId) {
        return call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + ",\"couponCode\":\"" + couponCode(couponId) + "\"}");
    }

    // Pedido aguardando pagamento, com cupom próprio para acompanhar o contador
    protected record OrderFixture(Buyer buyer, long orderId, long couponId) {

    }

    protected OrderFixture awaitingOrder(String prefix) {
        Buyer buyer = newBuyer(prefix);
        long couponId = newCoupon(100);
        addToCart(buyer);
        long orderId = expectStatus(checkout(buyer, couponId), 201, "checkout").id();
        return new OrderFixture(buyer, orderId, couponId);
    }

    protected Response payByCard(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(),
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + VALID_CARD + "\"}");
    }

    protected Response payByPix(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(), "{\"method\":\"PIX\"}");
    }

    // R-04: quem confirma o PIX é o administrador (o comprador fica no parâmetro para mostrar de quem é o pedido)
    protected Response confirmPix(Buyer buyer, long paymentId) {
        return call(HttpMethod.POST, "/payments/" + paymentId + "/confirm", adminToken(), null);
    }

    protected Response clientCancel(Buyer buyer, long orderId) {
        return call(HttpMethod.POST, "/me/orders/" + orderId + "/cancel", buyer.token(), null);
    }

    protected Response deactivate(Buyer buyer) {
        return call(HttpMethod.DELETE, "/me", buyer.token(), null);
    }

    protected Response changeOrderStatus(long orderId, String status) {
        return call(HttpMethod.PUT, "/orders/" + orderId + "/status", adminToken(),
                "{\"status\":\"" + status + "\",\"notes\":\"teste de concorrência\"}");
    }

    // Leituras direto no banco

    protected long personId(String email) {
        return jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
    }

    protected String couponCode(long couponId) {
        return jdbc.queryForObject("SELECT code FROM coupon WHERE id = ?", String.class, couponId);
    }

    protected int couponUsage(long couponId) {
        return count("SELECT current_usage FROM coupon WHERE id = ?", couponId);
    }

    // I-09: pedidos que ainda "seguram" um uso do cupom
    protected int openOrdersWithCoupon(long couponId) {
        return count("SELECT COUNT(*) FROM orders WHERE coupon_id = ? AND status <> 'CANCELLED'", couponId);
    }

    protected String orderStatus(long orderId) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId);
    }

    protected String clientStatus(long clientId) {
        return jdbc.queryForObject("SELECT status FROM client WHERE id = ?", String.class, clientId);
    }

    protected int payments(long orderId, String status) {
        return count("SELECT COUNT(*) FROM payment WHERE order_id = ? AND status = ?", orderId, status);
    }

    protected int allPayments(long orderId) {
        return count("SELECT COUNT(*) FROM payment WHERE order_id = ?", orderId);
    }

    // Quantas vezes o pedido saiu de um status (cada saída é uma transição registrada no histórico)
    protected int orderTransitionsFrom(long orderId, String status) {
        return count("SELECT COUNT(*) FROM order_status_history WHERE order_id = ? AND previous_status = ?",
                orderId, status);
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private static Properties loadMessages() {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                ConcurrencyTestSupport.class.getResourceAsStream("/messages.properties"), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return properties;
    }
}
