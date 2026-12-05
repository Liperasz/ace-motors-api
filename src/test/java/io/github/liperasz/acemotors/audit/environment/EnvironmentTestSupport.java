package io.github.liperasz.acemotors.audit.environment;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.junit.jupiter.api.Tag;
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
import java.time.ZoneId;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de portabilidade (família H). Os mesmos testes rodam em qualquer combinação de
// motor e fuso escolhida na linha de comando (ver TestcontainersConfiguration):
//   ./mvnw test -Dgroups=environment                                   MySQL 8.4, fuso da máquina
//   ./mvnw test -Dgroups=environment -Daudit.db=postgres               PostgreSQL 17
//   ./mvnw test -Dgroups=environment -DargLine=-Duser.timezone=UTC     fuso da JVM
//   ./mvnw test -Dgroups=environment -Daudit.db.timezone=UTC           fuso do servidor do banco
@Tag("environment")
abstract class EnvironmentTestSupport extends AuditTestBase {

    // R-24: o "dia" de negócio é o de Brasília, qualquer que seja o fuso do servidor
    protected static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    protected static final String PASSWORD = "senha-forte-123";

    // Válido pelo algoritmo de Luhn: o pagamento é aprovado
    private static final String VALID_CARD = "4111111111111111";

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

    // Motor do banco em uso nesta execução ("MySQL" ou "PostgreSQL"), para as mensagens dos testes
    protected String engine() {
        return jdbc.execute((java.sql.Connection connection) -> connection.getMetaData().getDatabaseProductName());
    }

    protected static LocalDate businessToday() {
        return LocalDate.now(BUSINESS_ZONE);
    }

    protected static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    // Cadastro e pessoas

    protected Response register(String email) {
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente Portabilidade\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        if (response.status() == 201) {
            confirmEmail(email);
        }
        return response;
    }

    protected Buyer newBuyer(String prefix) {
        String email = uniqueEmail(prefix);
        expectStatus(register(email), 201, "cadastro");
        String token = login(email, PASSWORD);
        long addressId = expectStatus(call(HttpMethod.POST, "/me/addresses", token,
                "{\"street\":\"Rua A\",\"number\":\"10\",\"neighborhood\":\"Centro\",\"city\":\"Cascavel\","
                        + "\"state\":\"PR\",\"zipCode\":\"85800-000\"}"), 201, "endereço").id();
        long id = jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
        return new Buyer(email, id, token, addressId);
    }

    protected int peopleWithEmail(String email) {
        return count("SELECT COUNT(*) FROM person WHERE email = ?", email);
    }

    // Catálogo, cupom e compra

    protected Response createCategory(String admin, String name) {
        return call(HttpMethod.POST, "/categories", admin, "{\"name\":\"" + name + "\",\"group\":\"TECHNOLOGY\"}");
    }

    protected long newProduct(String admin, BigDecimal price) {
        return expectStatus(call(HttpMethod.POST, "/products", admin,
                "{\"name\":\"Produto H " + unique() + "\",\"price\":" + price.toPlainString()
                        + ",\"categoryIds\":[" + SEED_CATEGORY + "]}"), 201, "produto").id();
    }

    protected Response createCoupon(String admin, String code, LocalDate start, LocalDate expiration) {
        return call(HttpMethod.POST, "/coupons", admin,
                "{\"code\":\"" + code + "\",\"type\":\"PERCENTAGE\",\"value\":10,\"startDate\":\"" + start
                        + "\",\"expirationDate\":\"" + expiration + "\",\"maxUsage\":100}");
    }

    protected Response validateCoupon(Buyer buyer, String code) {
        return call(HttpMethod.GET, "/me/coupons/validate?code=" + code + "&subtotal=1000", buyer.token(), null);
    }

    // Compra paga com cartão aprovado; devolve o id do pedido
    protected long paidOrder(Buyer buyer, long productId) {
        expectStatus(call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + productId + ",\"quantity\":1}"), 201, "carrinho");
        long orderId = expectStatus(call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + "}"), 201, "checkout").id();
        expectStatus(call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(),
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + VALID_CARD + "\"}"), 201, "pagamento");
        return orderId;
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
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
                .isIn(List.of(keys).stream().map(EnvironmentTestSupport::message).toList());
    }

    protected static String message(String key) {
        String text = MESSAGES.getProperty(key);
        assertThat(text).as("chave %s no messages.properties", key).isNotNull();
        return text;
    }

    private static Properties loadMessages() {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                EnvironmentTestSupport.class.getResourceAsStream("/messages.properties"), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return properties;
    }
}
