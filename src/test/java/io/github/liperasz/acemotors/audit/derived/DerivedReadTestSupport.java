package io.github.liperasz.acemotors.audit.derived;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de leituras derivadas (relatórios e médias de avaliação). Pedidos, pagamentos e
// avaliações são criados pela API; só as datas são reescritas no banco, para pôr uma venda num dia escolhido.
// Convenção de datas (R-24): o banco guarda instantes em UTC e o "dia" de negócio é o de America/Sao_Paulo
// (com o horário de verão dos anos em que ele existia). Os testes que não tratam da fronteira do dia usam
// 12:00 UTC, que cai no mesmo dia em qualquer das duas leituras
abstract class DerivedReadTestSupport extends AuditTestBase {

    protected static final String PASSWORD = "senha-forte-123";

    // Válido pelo algoritmo de Luhn: o pagamento é aprovado
    private static final String VALID_CARD = "4111111111111111";

    protected static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    protected record Response(int status, String body) {

        JsonNode json() {
            return JSON.readTree(body == null || body.isBlank() ? "null" : body);
        }

        long id() {
            return json().get("id").asLong();
        }
    }

    protected record Buyer(String email, String token, long addressId) {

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

    protected static String unique(String prefix) {
        return prefix + " " + UUID.randomUUID().toString().substring(0, 8);
    }

    // Cadastro e dados

    protected Buyer newBuyer(String prefix) {
        String email = uniqueEmail(prefix);
        expectStatus(call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente " + prefix + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"),
                201, "cadastro");
        confirmEmail(email);
        String token = login(email, PASSWORD);
        long addressId = expectStatus(call(HttpMethod.POST, "/me/addresses", token,
                "{\"street\":\"Rua A\",\"number\":\"10\",\"neighborhood\":\"Centro\",\"city\":\"Cascavel\","
                        + "\"state\":\"PR\",\"zipCode\":\"85800-000\"}"), 201, "endereço").id();
        return new Buyer(email, token, addressId);
    }

    protected long newCategory(String admin) {
        return expectStatus(call(HttpMethod.POST, "/categories", admin,
                "{\"name\":\"" + unique("Categoria") + "\",\"group\":\"TECHNOLOGY\"}"), 201, "categoria").id();
    }

    // Produto novo com nome único; sem categoria informada, usa a categoria 1 do seed
    protected long newProduct(String admin, String price, long... categoryIds) {
        long[] categories = categoryIds.length == 0 ? new long[]{1L} : categoryIds;
        String ids = Arrays.stream(categories).mapToObj(Long::toString).collect(Collectors.joining(","));
        return expectStatus(call(HttpMethod.POST, "/products", admin,
                "{\"name\":\"" + unique("Produto") + "\",\"price\":" + price + ",\"categoryIds\":[" + ids + "]}"),
                201, "produto").id();
    }

    protected String productName(long productId) {
        return jdbc.queryForObject("SELECT name FROM product WHERE id = ?", String.class, productId);
    }

    protected String newCoupon(String admin, String type, String value) {
        String code = "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        expectStatus(call(HttpMethod.POST, "/coupons", admin,
                "{\"code\":\"" + code + "\",\"type\":\"" + type + "\",\"value\":" + value
                        + ",\"startDate\":\"" + LocalDate.now().minusDays(1) + "\",\"expirationDate\":\""
                        + LocalDate.now().plusYears(1) + "\",\"maxUsage\":100}"), 201, "cupom");
        return code;
    }

    // Pedido

    protected void addToCart(Buyer buyer, long productId, int quantity) {
        expectStatus(call(HttpMethod.POST, "/me/cart/items", buyer.token(),
                "{\"productId\":" + productId + ",\"quantity\":" + quantity + "}"), 201, "carrinho");
    }

    protected long checkout(Buyer buyer, String couponCode) {
        String coupon = couponCode == null ? "" : ",\"couponCode\":\"" + couponCode + "\"";
        return expectStatus(call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + coupon + "}"), 201, "checkout").id();
    }

    // Um produto, uma quantidade, pedido aguardando pagamento
    protected long order(Buyer buyer, long productId, int quantity) {
        addToCart(buyer, productId, quantity);
        return checkout(buyer, null);
    }

    protected void pay(Buyer buyer, long orderId) {
        expectStatus(call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", buyer.token(),
                "{\"method\":\"CREDIT_CARD\",\"cardNumber\":\"" + VALID_CARD + "\"}"), 201, "pagamento");
    }

    protected long paidOrder(Buyer buyer, long productId, int quantity) {
        long orderId = order(buyer, productId, quantity);
        pay(buyer, orderId);
        return orderId;
    }

    protected void adminStatus(String admin, long orderId, String status) {
        expectStatus(call(HttpMethod.PUT, "/orders/" + orderId + "/status", admin,
                "{\"status\":\"" + status + "\",\"notes\":\"Teste de auditoria\"}"), 200, "status " + status);
    }

    protected long deliveredOrder(String admin, Buyer buyer, long productId) {
        long orderId = paidOrder(buyer, productId, 1);
        adminStatus(admin, orderId, "SHIPPED");
        adminStatus(admin, orderId, "DELIVERED");
        return orderId;
    }

    protected long orderItemId(long orderId) {
        return jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, orderId);
    }

    protected BigDecimal orderTotal(long orderId) {
        return jdbc.queryForObject("SELECT total FROM orders WHERE id = ?", BigDecimal.class, orderId);
    }

    // Datas: reescrevem no banco os instantes de um pedido (valores em UTC, ver R-24)

    // Criação do pedido: o próprio pedido, o snapshot e o histórico "Pedido criado"
    protected void setCreatedAt(long orderId, LocalDateTime utc) {
        Timestamp at = Timestamp.valueOf(utc);
        jdbc.update("UPDATE orders SET created_at = ?, updated_at = ? WHERE id = ?", at, at, orderId);
        jdbc.update("UPDATE order_snapshot SET snapshot_date = ? WHERE order_id = ?", at, orderId);
        jdbc.update("UPDATE order_status_history SET update_time = ? WHERE order_id = ? "
                + "AND new_status = 'AWAITING_PAYMENT'", at, orderId);
    }

    // Aprovação do pagamento: o pagamento, o seu histórico e a mudança do pedido para PAID
    protected void setPaidAt(long orderId, LocalDateTime utc) {
        Timestamp at = Timestamp.valueOf(utc);
        jdbc.update("UPDATE payment SET created_at = ?, updated_at = ? WHERE order_id = ?", at, at, orderId);
        jdbc.update("UPDATE payment_status_history h JOIN payment p ON p.id = h.payment_id "
                + "SET h.update_time = ? WHERE p.order_id = ?", at, orderId);
        jdbc.update("UPDATE order_status_history SET update_time = ? WHERE order_id = ? AND new_status = 'PAID'",
                at, orderId);
        jdbc.update("UPDATE orders SET updated_at = ? WHERE id = ?", at, orderId);
    }

    // Pedido criado e pago no mesmo instante
    protected void setSoldAt(long orderId, LocalDateTime utc) {
        setCreatedAt(orderId, utc);
        setPaidAt(orderId, utc);
    }

    // Início do dia de negócio, em UTC
    protected static LocalDateTime businessDayStartUtc(LocalDate day) {
        return day.atStartOfDay(BUSINESS_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    // Meio-dia UTC: o mesmo dia lido em UTC ou em America/Sao_Paulo
    protected static LocalDateTime noonUtc(LocalDate day) {
        return day.atTime(12, 0);
    }

    // Relatórios

    protected Response report(String admin, String kind, LocalDate from, LocalDate to) {
        StringBuilder uri = new StringBuilder("/reports/sales/" + kind);
        if (from != null || to != null) {
            uri.append("?");
            if (from != null) {
                uri.append("from=").append(from);
            }
            if (to != null) {
                uri.append(from != null ? "&" : "").append("to=").append(to);
            }
        }
        return call(HttpMethod.GET, uri.toString(), admin, null);
    }

    protected List<JsonNode> reportRows(String admin, String kind, LocalDate from, LocalDate to) {
        JsonNode json = expectStatus(report(admin, kind, from, to), 200, "relatório " + kind).json();
        return StreamSupport.stream(json.spliterator(), false).toList();
    }

    protected List<JsonNode> rowsOf(List<JsonNode> rows, String idField, long id) {
        return rows.stream().filter(row -> row.get(idField).asLong() == id).toList();
    }

    protected List<JsonNode> productRows(String admin, LocalDate from, LocalDate to, long productId) {
        return rowsOf(reportRows(admin, "by-product", from, to), "productId", productId);
    }

    protected List<JsonNode> categoryRows(String admin, LocalDate from, LocalDate to, long categoryId) {
        return rowsOf(reportRows(admin, "by-category", from, to), "categoryId", categoryId);
    }

    protected List<JsonNode> dayRows(String admin, LocalDate from, LocalDate to, LocalDate day) {
        return reportRows(admin, "by-day", from, to).stream()
                .filter(row -> LocalDate.parse(row.get("day").asString()).equals(day)).toList();
    }

    // Soma de um campo numérico em várias linhas (uma venda e um estorno podem vir em linhas separadas)
    protected static BigDecimal sum(List<JsonNode> rows, String field) {
        return rows.stream().map(row -> row.get(field).decimalValue())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    protected static BigDecimal money(String value) {
        return new BigDecimal(value);
    }
}
