package io.github.liperasz.acemotors.audit.leak;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

// Família F, vazamento nas respostas. Um cliente "dono" monta um cenário completo (endereço, telefone,
// cartão e PIX salvos, favorito, carrinho, pedido pago, pedido entregue e avaliado, PIX pendente, sessão e
// pedido de recuperação de senha). Depois cada papel (visitante, dono, outro cliente, administrador) lê
// todas as rotas GET que alcança, e as respostas são varridas atrás de segredos e de dados de terceiros.
// Regras: I-15 e "nunca devolva senha, passwordHash ou token de recuperação" (CLAUDE.md), refresh token
// só no cookie HttpOnly, formas de pagamento só mascaradas, R-13 (avaliação pública) e I-11
class DataExposureTest extends LeakTestSupport {

    @Value("${app.oauth.clients[0].secret}")
    private String angularSecret;

    // Mastercard de teste, válido pelo algoritmo de Luhn (cartão salvo)
    private static final String SAVED_CARD = "5555555555554444";

    // Chaves cujo nome já denuncia segredo (comparadas sem "_" e sem diferenciar maiúsculas)
    private static final Set<String> SECRET_KEYS = Set.of("password", "passwordhash", "hash", "token", "accesstoken",
            "refreshtoken", "jti", "secret", "cardnumber", "pixkey", "recoverytoken");

    private static final Pattern BCRYPT = Pattern.compile("\\$2[abxy]?\\$\\d{2}\\$");

    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.");

    private record Seen(String role, String request, Response response) {

    }

    private record Scenario(Buyer owner, String street, String phone, String pixKey, long productId,
                            long paidOrder, long reviewId, List<String> ownerGets, List<Seen> ownerWrites) {

    }

    @Test
    @DisplayName("I-15: nenhuma resposta ao visitante traz senha, hash, token ou número completo de cartão")
    void shouldNotExposeSecrets_toAnonymous() {
        Scenario scenario = scenario();

        List<String> violations = secretViolations(read("visitante", null, publicGets(scenario)));

        assertThat(violations).as("vazamentos").isEmpty();
    }

    @Test
    @DisplayName("I-15: nenhuma resposta ao próprio cliente (leituras e escritas) traz senha, hash ou token")
    void shouldNotExposeSecrets_toOwner() {
        Scenario scenario = scenario();
        List<Seen> seen = new ArrayList<>(scenario.ownerWrites());
        seen.addAll(read("dono", scenario.owner().token(), scenario.ownerGets()));

        List<String> violations = secretViolations(seen);

        assertThat(violations).as("vazamentos").isEmpty();
    }

    @Test
    @DisplayName("I-15: nenhuma resposta a outro cliente traz senha, hash ou token")
    void shouldNotExposeSecrets_toOtherClient() {
        Scenario scenario = scenario();
        Buyer other = newBuyer("leak.other");

        List<String> violations = secretViolations(read("outro cliente", other.token(), otherClientGets(scenario)));

        assertThat(violations).as("vazamentos").isEmpty();
    }

    @Test
    @DisplayName("I-15: nenhuma resposta ao administrador traz senha, hash ou token")
    void shouldNotExposeSecrets_toAdministrator() {
        Scenario scenario = scenario();

        List<String> violations = secretViolations(read("administrador", adminToken(), adminGets(scenario)));

        assertThat(violations).as("vazamentos").isEmpty();
    }

    @Test
    @DisplayName("I-11: visitante e outro cliente não recebem e-mail, endereço, telefone ou chave PIX do dono")
    void shouldNotExposeOwnerPersonalData_toOthers() {
        Scenario scenario = scenario();
        Buyer other = newBuyer("leak.pii");
        List<Seen> seen = new ArrayList<>(read("visitante", null, publicGets(scenario)));
        seen.addAll(read("outro cliente", other.token(), otherClientGets(scenario)));
        List<String> personal = List.of(scenario.owner().email(), scenario.street(), scenario.phone(),
                scenario.pixKey());

        List<String> violations = new ArrayList<>();
        for (Seen s : seen) {
            for (String value : personal) {
                if (s.response().body() != null && s.response().body().contains(value)) {
                    violations.add(s.role() + " " + s.request() + " → contém \"" + value + "\"");
                }
            }
        }

        assertThat(violations).as("dados pessoais do dono").isEmpty();
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("R-13: a avaliação pública não traz o id do cliente")
    void shouldHideClientId_inPublicReviews() {
        Scenario scenario = scenario();

        JsonNode single = expectStatus(call(HttpMethod.GET, "/reviews/" + scenario.reviewId(), null, null),
                200, "avaliação").json();
        JsonNode page = expectStatus(call(HttpMethod.GET, "/products/" + scenario.productId() + "/reviews", null,
                null), 200, "avaliações do produto").json();

        assertThat(single.has("clientId")).as("GET /reviews/{id} tem clientId: %s", single).isFalse();
        assertThat(page.toString()).as("GET /products/{id}/reviews").doesNotContain("\"clientId\"");
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("R-13: a avaliação pública mostra só o primeiro nome e a inicial do sobrenome")
    void shouldAbbreviateAuthorName_inPublicReviews() {
        Scenario scenario = scenario();
        String[] parts = scenario.owner().name().split(" ");
        String expected = parts[0] + " " + parts[parts.length - 1].charAt(0) + ".";

        JsonNode single = expectStatus(call(HttpMethod.GET, "/reviews/" + scenario.reviewId(), null, null),
                200, "avaliação").json();
        String page = expectStatus(call(HttpMethod.GET, "/products/" + scenario.productId() + "/reviews", null,
                null), 200, "avaliações do produto").body();

        assertThat(single.path("clientName").asString()).as("nome do autor").isEqualTo(expected);
        assertThat(page).as("a listagem não traz o nome completo").doesNotContain(scenario.owner().name());
    }

    @Test
    @DisplayName("I-11: GET /me/orders?clientId=<outro> continua listando só os pedidos de quem está logado")
    void shouldListOnlyOwnOrders_whenQueryHasClientId() {
        Scenario scenario = scenario();
        Buyer other = newBuyer("leak.query");

        JsonNode page = expectStatus(call(HttpMethod.GET, "/me/orders?clientId=" + scenario.owner().id(),
                other.token(), null), 200, "pedidos").json();

        List<Long> ids = new ArrayList<>();
        page.path("content").forEach(order -> ids.add(order.path("id").asLong()));
        assertThat(ids).as("pedidos devolvidos ao outro cliente").doesNotContain(scenario.paidOrder());
        assertThat(ids).as("o outro cliente não tem pedidos").isEmpty();
    }

    @Test
    @DisplayName("Histórico do pedido para o cliente: linha do tempo em ordem, sem o administrador que mudou o status")
    void shouldHideAdministrator_inClientOrderHistory() {
        String admin = adminToken();
        Buyer buyer = newBuyer("leak.history");
        long product = newProduct(admin, new BigDecimal("1000.00"));
        long order = newOrder(buyer, product);
        payWithCard(buyer, order);
        changeOrderStatus(admin, order, "SHIPPED");

        JsonNode history = expectStatus(call(HttpMethod.GET, "/me/orders/" + order + "/status-history",
                buyer.token(), null), 200, "histórico do cliente").json();

        List<String> statuses = new ArrayList<>();
        history.forEach(entry -> {
            statuses.add(entry.path("newStatus").asString());
            assertThat(entry.has("changedById")).as("id do administrador").isFalse();
            assertThat(entry.has("changedByName")).as("nome do administrador").isFalse();
            assertThat(entry.has("updateTime")).as("data da etapa").isTrue();
        });
        assertThat(statuses).containsExactly("AWAITING_PAYMENT", "PAID", "SHIPPED");
    }

    @Test
    @DisplayName("Refresh token só no cookie HttpOnly: nem o login nem a renovação o devolvem no corpo")
    void shouldKeepRefreshTokenOutOfBody_onLoginAndRefresh() {
        Buyer buyer = newBuyer("leak.token");

        EntityExchangeResult<String> loginResult = tokenRequest("password", buyer.email(), null);
        String cookie = refreshCookie(loginResult);
        EntityExchangeResult<String> refreshResult = tokenRequest("refresh_token", null, cookie);

        for (EntityExchangeResult<String> result : List.of(loginResult, refreshResult)) {
            assertThat(result.getStatus().value()).isEqualTo(200);
            assertThat(result.getResponseBody()).as("corpo da resposta do token")
                    .doesNotContain("refresh_token").doesNotContain("refreshToken")
                    .doesNotContain(cookieValue(refreshCookie(result)).split("=", 2)[1]);
            assertThat(refreshCookie(result)).as("cookie do refresh token").containsIgnoringCase("HttpOnly");
        }
    }

    @Test
    @DisplayName("Forma de pagamento salva: o número do cartão e a chave PIX não são gravados por inteiro")
    void shouldNotStoreFullCardOrPixKey_inAnyTable() {
        Scenario scenario = scenario();
        List<String> found = new ArrayList<>();
        List<Map<String, Object>> columns = jdbc.queryForList("SELECT table_name AS t, column_name AS c "
                + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND data_type IN ('varchar', 'char', 'text', 'longtext', 'mediumtext')");

        for (Map<String, Object> column : columns) {
            String sql = "SELECT COUNT(*) FROM `" + column.get("t") + "` WHERE `" + column.get("c") + "` LIKE ?";
            for (String value : List.of(SAVED_CARD, VALID_CARD, scenario.pixKey())) {
                if (count(sql, "%" + value + "%") > 0) {
                    found.add(column.get("t") + "." + column.get("c") + " contém " + value);
                }
            }
        }

        assertThat(found).as("dados de pagamento gravados por inteiro").isEmpty();
    }

    // Cenário completo do dono; as respostas das escritas também entram na varredura
    private Scenario scenario() {
        String admin = adminToken();
        Buyer owner = newBuyer("leak.owner");
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String street = "Rua Sigilo " + suffix;
        String phone = "4598" + String.format("%07d", Math.abs(suffix.hashCode()) % 10_000_000);
        String pixKey = "pix." + suffix + "@chave.com";
        List<Seen> writes = new ArrayList<>();

        long addressId = write(writes, owner, HttpMethod.POST, "/me/addresses", addressJson(street), 201).id();
        write(writes, owner, HttpMethod.PUT, "/me/addresses/" + addressId, addressJson(street), 200);
        long phoneId = write(writes, owner, HttpMethod.POST, "/me/phones", "{\"number\":\"" + phone + "\"}", 201).id();
        long cardId = write(writes, owner, HttpMethod.POST, "/me/payment-methods",
                "{\"type\":\"CREDIT_CARD\",\"nickname\":\"Cartão\",\"data\":\"" + SAVED_CARD + "\"}", 201).id();
        long pixId = write(writes, owner, HttpMethod.POST, "/me/payment-methods",
                "{\"type\":\"PIX\",\"nickname\":\"Pix\",\"data\":\"" + pixKey + "\"}", 201).id();
        write(writes, owner, HttpMethod.PUT, "/me", "{\"name\":\"" + owner.name() + "\",\"email\":\""
                + owner.email() + "\"}", 200);

        long product = newProduct(admin, new BigDecimal("150.00"));
        long favoriteId = write(writes, owner, HttpMethod.POST, "/me/favorites",
                "{\"productId\":" + product + "}", 201).id();

        // Pedido pago com cartão digitado
        write(writes, owner, HttpMethod.POST, "/me/cart/items", "{\"productId\":" + product + ",\"quantity\":1}", 201);
        long paidOrder = write(writes, owner, HttpMethod.POST, "/me/orders",
                "{\"addressId\":" + addressId + "}", 201).id();
        long cardPayment = write(writes, owner, HttpMethod.POST, "/me/orders/" + paidOrder + "/payments",
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + VALID_CARD + "\"}", 201).id();

        // Pedido entregue e avaliado (pago com o cartão salvo)
        write(writes, owner, HttpMethod.POST, "/me/cart/items", "{\"productId\":" + product + ",\"quantity\":1}", 201);
        long deliveredOrder = write(writes, owner, HttpMethod.POST, "/me/orders",
                "{\"addressId\":" + addressId + "}", 201).id();
        write(writes, owner, HttpMethod.POST, "/me/orders/" + deliveredOrder + "/payments",
                "{\"method\":\"CREDIT_CARD\",\"savedPaymentMethodId\":" + cardId + "}", 201);
        changeOrderStatus(admin, deliveredOrder, "SHIPPED");
        changeOrderStatus(admin, deliveredOrder, "DELIVERED");
        long itemId = jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, deliveredOrder);
        long reviewId = write(writes, owner, HttpMethod.POST, "/me/order-items/" + itemId + "/review",
                "{\"rating\":5,\"comment\":\"Excelente\"}", 201).id();

        // Pedido com PIX pendente e um item no carrinho
        write(writes, owner, HttpMethod.POST, "/me/cart/items", "{\"productId\":" + product + ",\"quantity\":1}", 201);
        long pixOrder = write(writes, owner, HttpMethod.POST, "/me/orders",
                "{\"addressId\":" + addressId + "}", 201).id();
        long pixPayment = write(writes, owner, HttpMethod.POST, "/me/orders/" + pixOrder + "/payments",
                "{\"method\":\"PIX\"}", 201).id();
        write(writes, owner, HttpMethod.POST, "/me/cart/items", "{\"productId\":" + product + ",\"quantity\":2}", 201);

        // Sessão extra e pedido de recuperação de senha: geram linhas em refresh_token e password_recovery
        login(owner.email(), PASSWORD);
        Response recovery = call(HttpMethod.POST, "/auth/password-recovery", null,
                "{\"email\":\"" + owner.email() + "\"}");
        writes.add(new Seen("visitante", "POST /auth/password-recovery", recovery));

        List<String> ownerGets = List.of("/me", "/me/addresses", "/me/addresses/" + addressId, "/me/phones",
                "/me/phones/" + phoneId, "/me/payment-methods", "/me/payment-methods/" + cardId,
                "/me/payment-methods/" + pixId, "/me/favorites", "/me/favorites/" + favoriteId, "/me/cart",
                "/me/orders", "/me/orders/" + paidOrder, "/me/orders/" + deliveredOrder,
                "/me/orders/" + paidOrder + "/payments", "/me/orders/" + pixOrder + "/payments",
                "/me/payments/" + cardPayment, "/me/payments/" + pixPayment,
                "/me/coupons/validate?code=ACE10&subtotal=100",
                "/products/" + product, "/products/" + product + "/reviews", "/reviews/" + reviewId);
        return new Scenario(owner, street, phone, pixKey, product, paidOrder, reviewId, ownerGets, writes);
    }

    private List<String> publicGets(Scenario scenario) {
        return List.of("/products", "/products?summary", "/products/" + scenario.productId(), "/categories",
                "/categories/1", "/products/" + scenario.productId() + "/reviews", "/reviews/" + scenario.reviewId());
    }

    // O outro cliente lê as próprias rotas e as públicas; as do dono por id ficam para a família A (404)
    private List<String> otherClientGets(Scenario scenario) {
        List<String> gets = new ArrayList<>(publicGets(scenario));
        gets.addAll(List.of("/me", "/me/addresses", "/me/phones", "/me/payment-methods", "/me/favorites",
                "/me/cart", "/me/orders", "/me/orders?clientId=" + scenario.owner().id()));
        return gets;
    }

    private List<String> adminGets(Scenario scenario) {
        long id = scenario.owner().id();
        long order = scenario.paidOrder();
        long payment = jdbc.queryForObject("SELECT id FROM payment WHERE order_id = ?", Long.class, order);
        List<String> gets = new ArrayList<>(publicGets(scenario));
        gets.addAll(List.of("/me", "/clients", "/clients?email=" + scenario.owner().email(), "/clients/" + id,
                "/clients/" + id + "/addresses", "/clients/" + id + "/phones", "/clients/" + id + "/status-history",
                "/orders", "/orders?clientId=" + id, "/orders/" + order, "/orders/" + order + "/status-history",
                "/orders/" + order + "/payments", "/payments/" + payment, "/payments/" + payment + "/status-history",
                "/administrators", "/administrators/1", "/coupons", "/coupons/1",
                "/products/" + scenario.productId() + "/status-history", "/reports/sales/by-day",
                "/reports/sales/by-product", "/reports/sales/by-category"));
        return gets;
    }

    private Response write(List<Seen> writes, Buyer owner, HttpMethod method, String uri, String body, int status) {
        Response response = expectStatus(call(method, uri, owner.token(), body), status, method + " " + uri);
        writes.add(new Seen("dono", method + " " + uri, response));
        return response;
    }

    private List<Seen> read(String role, String token, List<String> uris) {
        List<Seen> seen = new ArrayList<>();
        for (String uri : uris) {
            Response response = expectStatus(call(HttpMethod.GET, uri, token, null), 200, role + " GET " + uri);
            seen.add(new Seen(role, "GET " + uri, response));
        }
        return seen;
    }

    // Procura segredos: chaves com nome de segredo, hash BCrypt, JWT, número completo de cartão, chave PIX
    // inteira e qualquer valor de hash, jti ou token de recuperação gravado no banco
    private List<String> secretViolations(List<Seen> seen) {
        List<String> storedSecrets = new ArrayList<>();
        storedSecrets.addAll(jdbc.queryForList("SELECT password_hash FROM person", String.class));
        storedSecrets.addAll(jdbc.queryForList("SELECT jti FROM refresh_token", String.class));
        storedSecrets.addAll(jdbc.queryForList("SELECT token FROM password_recovery", String.class));

        List<String> violations = new ArrayList<>();
        for (Seen s : seen) {
            String body = s.response().body();
            if (body == null || body.isBlank()) {
                continue;
            }
            String where = s.role() + " " + s.request();
            collectSecretKeys(s.response().json(), "$", where, violations);
            if (BCRYPT.matcher(body).find()) {
                violations.add(where + " → hash BCrypt");
            }
            if (JWT.matcher(body).find()) {
                violations.add(where + " → JWT");
            }
            for (String card : List.of(SAVED_CARD, VALID_CARD)) {
                if (body.contains(card)) {
                    violations.add(where + " → número completo do cartão");
                }
            }
            if (body.matches("(?s).*pix\\.[0-9a-f]{8}@chave\\.com.*")) {
                violations.add(where + " → chave PIX inteira");
            }
            for (String secret : storedSecrets) {
                if (body.contains(secret)) {
                    violations.add(where + " → valor secreto do banco");
                }
            }
        }
        return violations;
    }

    private void collectSecretKeys(JsonNode node, String path, String where, List<String> violations) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                String key = field.getKey().replace("_", "").toLowerCase(Locale.ROOT);
                if (SECRET_KEYS.contains(key)) {
                    violations.add(where + " → chave " + path + "." + field.getKey());
                }
                collectSecretKeys(field.getValue(), path + "." + field.getKey(), where, violations);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collectSecretKeys(node.get(i), path + "[" + i + "]", where, violations);
            }
        }
    }

    private EntityExchangeResult<String> tokenRequest(String grantType, String email, String cookie) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", grantType);
        if (email != null) {
            form.add("username", email);
            form.add("password", PASSWORD);
        }
        return client.post().uri("/oauth/token")
                .headers(headers -> {
                    headers.setBasicAuth("angular", angularSecret);
                    if (cookie != null) {
                        headers.add(HttpHeaders.COOKIE, cookieValue(cookie));
                    }
                })
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .returnResult(String.class);
    }

    private static String refreshCookie(EntityExchangeResult<String> result) {
        return result.getResponseHeaders().getOrEmpty(HttpHeaders.SET_COOKIE).stream()
                .filter(header -> header.startsWith("refreshToken="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("sem cookie refreshToken"));
    }

    // "refreshToken=abc; Path=/oauth; HttpOnly" → "refreshToken=abc"
    private static String cookieValue(String setCookie) {
        return setCookie.split(";", 2)[0];
    }
}
