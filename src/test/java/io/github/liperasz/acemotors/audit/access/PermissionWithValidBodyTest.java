package io.github.liperasz.acemotors.audit.access;

import io.github.liperasz.acemotors.audit.access.AccessMatrix.Audience;
import io.github.liperasz.acemotors.audit.access.AccessMatrix.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.HttpMethod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Complementa a matriz: nas rotas com corpo, a conta com o perfil certo e sem a permissão da rota manda um
// corpo VÁLIDO. Separa "a validação roda antes da permissão" (matriz) de "a permissão não é conferida" (aqui)
class PermissionWithValidBodyTest extends AccessTestSupport {

    private static final String MISSING_ID = "999999";

    private final Map<String, String> tokens = new HashMap<>();

    private final Map<String, String> emails = new HashMap<>();

    @TestFactory
    @DisplayName("Permissão: sem a permissão da rota, um corpo válido também é recusado com 403 e nada é gravado")
    Stream<DynamicTest> validBodyWithoutPermission() {
        return AccessMatrix.load().stream()
                .filter(row -> row.audience() == Audience.CLIENT || row.audience() == Audience.ADMIN)
                // A validação de cupom não tem corpo, mas tem parâmetros obrigatórios (mesmo problema de ordem)
                .filter(row -> validBody(row) != null || row.key().equals("GET /me/coupons/validate"))
                .map(row -> DynamicTest.dynamicTest("[" + row.permission() + "] " + row.key(), () -> check(row)));
    }

    private void check(Row row) {
        String token = withoutPermission(row);
        long personId = personId(emails.get(row.permission()));
        String before = footprint(personId);

        String uri = row.path().replaceAll("\\{[^}]+}", MISSING_ID)
                + (row.key().equals("GET /me/coupons/validate") ? "?code=ACE10&subtotal=1000" : "");
        Response response = call(HttpMethod.valueOf(row.method()), uri, token, validBody(row));

        assertThat(response.status()).as("%s: %s", row.key(), response.body()).isEqualTo(403);
        assertApiError(response);
        assertThat(footprint(personId)).as("nada gravado por %s", row.key()).isEqualTo(before);
    }

    // Contagens das tabelas que as rotas com corpo criam; a conta que chama é nova, então
    // qualquer gravação aparece aqui
    private String footprint(long personId) {
        return jdbc.queryForObject("""
                SELECT CONCAT_WS('/',
                    (SELECT COUNT(*) FROM product), (SELECT COUNT(*) FROM category), (SELECT COUNT(*) FROM coupon),
                    (SELECT COUNT(*) FROM person), (SELECT COUNT(*) FROM address WHERE person_id = ?),
                    (SELECT COUNT(*) FROM phone WHERE person_id = ?),
                    (SELECT COUNT(*) FROM saved_payment_method WHERE client_id = ?),
                    (SELECT COUNT(*) FROM favorite WHERE client_id = ?),
                    (SELECT COUNT(*) FROM cart_item ci JOIN cart c ON c.id = ci.cart_id WHERE c.client_id = ?),
                    (SELECT COUNT(*) FROM orders WHERE client_id = ?), (SELECT COUNT(*) FROM payment),
                    (SELECT COUNT(*) FROM review), (SELECT COUNT(*) FROM product_status_history),
                    (SELECT COUNT(*) FROM order_status_history), (SELECT COUNT(*) FROM client_status_history))""",
                String.class, personId, personId, personId, personId, personId, personId);
    }

    private String withoutPermission(Row row) {
        return tokens.computeIfAbsent(row.permission(), permission -> {
            String email = row.audience() == Audience.CLIENT
                    ? registerClient("valid.body.client")
                    : createAdministrator("valid.body.admin");
            removePermission(email, permission);
            emails.put(permission, email);
            return session(email).accessToken();
        });
    }

    // Corpo que passa no Bean Validation de cada rota (null = rota sem corpo)
    private static String validBody(Row row) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String address = """
                {"street":"Rua A","number":"10","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-000"}""";
        String coupon = "{\"code\":\"AUD" + unique.toUpperCase() + "\",\"type\":\"PERCENTAGE\",\"value\":10,"
                + "\"startDate\":\"2026-01-01\",\"expirationDate\":\"2027-12-31\",\"maxUsage\":5}";
        return switch (row.key()) {
            case "POST /products", "PUT /products/{id}" ->
                    "{\"name\":\"Produto " + unique + "\",\"description\":\"d\",\"price\":1000.00,\"categoryIds\":[1]}";
            case "PUT /products/{id}/status" -> "{\"status\":\"INACTIVE\",\"notes\":\"auditoria\"}";
            case "POST /categories", "PUT /categories/{id}" ->
                    "{\"name\":\"Categoria " + unique + "\",\"description\":\"d\",\"group\":\"TECHNOLOGY\"}";
            case "POST /me/addresses", "PUT /me/addresses/{id}" -> address;
            case "POST /me/phones", "PUT /me/phones/{id}" -> "{\"number\":\"45999990000\"}";
            case "POST /me/payment-methods" ->
                    "{\"type\":\"CREDIT_CARD\",\"nickname\":\"Cartão\",\"data\":\"4111111111111111\"}";
            case "PUT /me/payment-methods/{id}" -> "{\"nickname\":\"Outro\"}";
            case "POST /me/favorites" -> "{\"productId\":1}";
            case "POST /me/cart/items" -> "{\"productId\":1,\"quantity\":1}";
            case "PUT /me/cart/items/{itemId}" -> "{\"quantity\":2}";
            case "POST /me/orders" -> "{\"addressId\":" + MISSING_ID + "}";
            case "POST /me/orders/{orderId}/payments" -> "{\"method\":\"PIX\"}";
            case "POST /me/order-items/{orderItemId}/review", "PUT /me/reviews/{id}" ->
                    "{\"rating\":5,\"comment\":\"ótimo\"}";
            case "PUT /clients/{id}/status" -> "{\"status\":\"BLOCKED\",\"notes\":\"auditoria\"}";
            case "PUT /orders/{id}/status" -> "{\"status\":\"SHIPPED\",\"notes\":\"auditoria\"}";
            case "POST /coupons", "PUT /coupons/{id}" -> coupon;
            case "PUT /coupons/{id}/active" -> "true";
            case "POST /administrators" ->
                    "{\"name\":\"Admin\",\"email\":\"adm." + unique + "@test.com\",\"password\":\"" + PASSWORD + "\"}";
            case "PUT /administrators/{id}" -> "{\"name\":\"Admin\",\"email\":\"adm." + unique + "@test.com\"}";
            default -> null;
        };
    }
}
