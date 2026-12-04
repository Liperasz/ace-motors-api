package io.github.liperasz.acemotors.audit.leak;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Família F, área administrativa: nem o administrador controla campos derivados (contadores, nota média,
// imagem), o status fora do endpoint de status (que grava histórico), o autor do histórico (vem do token)
// ou o id de outro registro. Regras: I-08/I-09 (contador do cupom), I-16 (histórico com o autor correto),
// "status muda só por PUT /{id}/status" e "a imagem só entra pelo upload validado" (CLAUDE.md)
class AdminMassAssignmentTest extends LeakTestSupport {

    // Quantas imagens a galeria do produto p tem: só o upload validado acrescenta imagens
    private static final String IMAGE_COUNT = "(SELECT COUNT(*) FROM product_image i WHERE i.product_id = p.id) AS images";

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"id\":1", "\"status\":\"INACTIVE\"", "\"imageUrl\":\"https://evil.example/x.webp\"",
            "\"images\":[{\"url\":\"https://evil.example/x.webp\",\"position\":0}]",
            "\"averageRating\":5", "\"reviewCount\":1000"})
    @DisplayName("Produto novo nasce ACTIVE, sem imagem, sem nota e com id gerado")
    void shouldIgnoreDerivedFields_whenCreatingProduct(String field) {
        String admin = adminToken();
        String name = "MA produto " + UUID.randomUUID().toString().substring(0, 8);
        String productOneBefore = productRow(1L);

        Response response = call(HttpMethod.POST, "/products", admin,
                withField(productJson(name, new BigDecimal("10.00")), field));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM product WHERE name = ?", name)).as("nada criado").isZero(),
                () -> assertThat(jdbc.queryForMap("SELECT id <> 1 AS new_id, status, " + IMAGE_COUNT
                        + " FROM product p WHERE name = ?", name).toString())
                        .isEqualTo("{new_id=1, status=ACTIVE, images=0}"));
        assertThat(productRow(1L)).as("produto 1 intacto").isEqualTo(productOneBefore);
        assertThat(count("SELECT COUNT(*) FROM review r JOIN order_item i ON i.id = r.order_item_id "
                + "JOIN product p ON p.id = i.product_id WHERE p.name = ?", name)).as("avaliações forjadas").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"status\":\"INACTIVE\"", "\"imageUrl\":\"https://evil.example/x.webp\"",
            "\"images\":[{\"url\":\"https://evil.example/x.webp\",\"position\":0}]", "\"id\":1"})
    @DisplayName("I-16: o PUT do produto não muda status (sem histórico), imagem ou outro produto")
    void shouldNotBypassStatusHistory_whenUpdatingProduct(String field) {
        String admin = adminToken();
        long product = newProduct(admin, new BigDecimal("20.00"));
        String productOneBefore = productRow(1L);

        Response response = call(HttpMethod.PUT, "/products/" + product, admin,
                withField(productJson("MA editado " + product, new BigDecimal("21.00")), field));

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(jdbc.queryForMap("SELECT status, " + IMAGE_COUNT + " FROM product p WHERE id = ?", product)
                .toString()).isEqualTo("{status=ACTIVE, images=0}");
        assertThat(count("SELECT COUNT(*) FROM product_status_history WHERE product_id = ?", product))
                .as("histórico de status").isZero();
        assertThat(productRow(1L)).as("produto 1 intacto").isEqualTo(productOneBefore);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"currentUsage\":99", "\"currentUsage\":-5", "\"id\":1"})
    @DisplayName("I-08/I-09: cupom novo começa com zero usos e id gerado")
    void shouldStartWithZeroUsage_whenCreatingCouponWithCounter(String field) {
        String admin = adminToken();
        String code = "MA" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        String couponOneBefore = couponRow(1L);

        Response response = call(HttpMethod.POST, "/coupons", admin, withField(couponJson(code), field));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM coupon WHERE code = ?", code)).as("nada criado").isZero(),
                () -> assertThat(jdbc.queryForMap("SELECT id <> 1 AS new_id, current_usage FROM coupon WHERE code = ?",
                        code).toString()).isEqualTo("{new_id=1, current_usage=0}"));
        assertThat(couponRow(1L)).as("cupom 1 intacto").isEqualTo(couponOneBefore);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"currentUsage\":0", "\"currentUsage\":-1"})
    @DisplayName("I-09: editar o cupom não zera nem altera o contador de usos")
    void shouldKeepUsage_whenUpdatingCouponWithCounter(String field) {
        String admin = adminToken();
        String code = "MA" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        long couponId = expectStatus(call(HttpMethod.POST, "/coupons", admin, couponJson(code)), 201, "cupom").id();
        Buyer buyer = newBuyer("ma.coupon");
        addToCart(buyer, newProduct(admin, new BigDecimal("100.00")), 1);
        expectStatus(call(HttpMethod.POST, "/me/orders", buyer.token(),
                "{\"addressId\":" + buyer.addressId() + ",\"couponCode\":\"" + code + "\"}"), 201, "checkout");

        // Código igual (já usado, imutável); só o campo proibido a mais
        Response response = call(HttpMethod.PUT, "/coupons/" + couponId, admin, withField(couponJson(code), field));

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(count("SELECT current_usage FROM coupon WHERE id = ?", couponId)).as("usos do cupom").isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"id\":2", "\"profile\":\"CLIENT\"", "\"permissions\":[]", "\"status\":\"BLOCKED\"",
            "\"passwordHash\":\"x\""})
    @DisplayName("Administrador novo: id gerado, perfil e permissões definidos pelo servidor, cliente 2 intacto")
    void shouldIgnoreProfileAndId_whenCreatingAdministrator(String field) {
        String admin = adminToken();
        String email = uniqueEmail("ma.admin");
        String body = "{\"name\":\"Admin MA\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}";
        String clientTwoBefore = jdbc.queryForMap("SELECT name, email, password_hash FROM person WHERE id = 2")
                .toString();

        Response response = call(HttpMethod.POST, "/administrators", admin, withField(body, field));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM person WHERE email = ?", email)).as("nada criado").isZero(),
                () -> {
                    long id = jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
                    assertThat(id).isNotEqualTo(2L);
                    assertThat(count("SELECT COUNT(*) FROM administrator WHERE id = ?", id)).isEqualTo(1);
                    assertThat(permissionIds(id)).as("mesmas permissões do administrador do seed")
                            .isEqualTo(permissionIds(1L));
                    login(email, PASSWORD);
                });
        assertThat(jdbc.queryForMap("SELECT name, email, password_hash FROM person WHERE id = 2").toString())
                .as("cliente 2 intacto").isEqualTo(clientTwoBefore);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"password\":\"senha-trocada-999\"", "\"passwordHash\":\"x\"", "\"id\":1"})
    @DisplayName("Editar administrador não troca a senha nem altera outro registro")
    void shouldKeepPassword_whenUpdatingAdministratorWithPasswordField(String field) {
        String admin = adminToken();
        String email = uniqueEmail("ma.admin2");
        long id = expectStatus(call(HttpMethod.POST, "/administrators", admin,
                "{\"name\":\"Admin MA2\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"),
                201, "administrador").id();
        String hashBefore = jdbc.queryForObject("SELECT password_hash FROM person WHERE id = ?", String.class, id);
        String adminOneBefore = jdbc.queryForMap("SELECT name, email, password_hash FROM person WHERE id = 1")
                .toString();

        Response response = call(HttpMethod.PUT, "/administrators/" + id, admin,
                withField("{\"name\":\"Admin MA2 editado\",\"email\":\"" + email + "\"}", field));

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(jdbc.queryForObject("SELECT password_hash FROM person WHERE id = ?", String.class, id))
                .as("hash da senha").isEqualTo(hashBefore);
        assertThat(jdbc.queryForMap("SELECT name, email, password_hash FROM person WHERE id = 1").toString())
                .as("administrador 1 intacto").isEqualTo(adminOneBefore);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"changedBy", "changedById", "administratorId"})
    @DisplayName("I-16: o autor do histórico do pedido vem do token, nunca do corpo")
    void shouldRecordTokenAdmin_whenOrderStatusBodyHasAuthor(String fieldName) {
        String admin = adminToken();
        long otherAdmin = newAdministrator(admin);
        Buyer buyer = newBuyer("ma.ostatus");
        long orderId = newOrder(buyer, newProduct(admin, new BigDecimal("30.00")));
        payWithCard(buyer, orderId);

        Response response = call(HttpMethod.PUT, "/orders/" + orderId + "/status", admin,
                "{\"status\":\"SHIPPED\",\"notes\":\"auditoria\",\"" + fieldName + "\":" + otherAdmin + "}");

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(count("SELECT COUNT(*) FROM order_status_history WHERE order_id = ? AND changed_by_id = ?",
                orderId, otherAdmin)).as("histórico em nome de outro administrador").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"changedBy", "changedById", "administratorId"})
    @DisplayName("I-16: o autor do histórico do cliente vem do token, nunca do corpo")
    void shouldRecordTokenAdmin_whenClientStatusBodyHasAuthor(String fieldName) {
        String admin = adminToken();
        long otherAdmin = newAdministrator(admin);
        Buyer buyer = newBuyer("ma.cstatus");

        Response response = call(HttpMethod.PUT, "/clients/" + buyer.id() + "/status", admin,
                "{\"status\":\"BLOCKED\",\"notes\":\"auditoria\",\"" + fieldName + "\":" + otherAdmin + "}");

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(count("SELECT COUNT(*) FROM client_status_history WHERE client_id = ? AND changed_by_id = ?",
                buyer.id(), otherAdmin)).as("histórico em nome de outro administrador").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"changedBy", "changedById", "administratorId"})
    @DisplayName("I-16: o autor do histórico do produto vem do token, nunca do corpo")
    void shouldRecordTokenAdmin_whenProductStatusBodyHasAuthor(String fieldName) {
        String admin = adminToken();
        long otherAdmin = newAdministrator(admin);
        long product = newProduct(admin, new BigDecimal("40.00"));

        Response response = call(HttpMethod.PUT, "/products/" + product + "/status", admin,
                "{\"status\":\"OUT_OF_STOCK\",\"notes\":\"auditoria\",\"" + fieldName + "\":" + otherAdmin + "}");

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(count("SELECT COUNT(*) FROM product_status_history WHERE product_id = ? AND changed_by_id = ?",
                product, otherAdmin)).as("histórico em nome de outro administrador").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"POST", "PUT"})
    @DisplayName("Categoria: o id no corpo não sobrescreve a categoria 1")
    void shouldNotOverwriteOtherCategory_whenBodyHasId(String method) {
        String admin = adminToken();
        String categoryOneBefore = jdbc.queryForMap("SELECT name, description FROM category WHERE id = 1").toString();
        String name = "MA cat " + UUID.randomUUID().toString().substring(0, 8);
        String uri = "/categories";
        if (method.equals("PUT")) {
            uri += "/" + expectStatus(call(HttpMethod.POST, "/categories", admin,
                    "{\"name\":\"" + name + " base\",\"group\":\"TECHNOLOGY\"}"), 201, "categoria").id();
        }

        Response response = call(HttpMethod.valueOf(method), uri, admin, "{\"name\":\"" + name + "\",\"group\":\"TECHNOLOGY\",\"id\":1}");

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(jdbc.queryForMap("SELECT name, description FROM category WHERE id = 1").toString())
                .as("categoria 1 intacta").isEqualTo(categoryOneBefore);
    }

    private long newAdministrator(String admin) {
        return expectStatus(call(HttpMethod.POST, "/administrators", admin,
                "{\"name\":\"Outro Admin\",\"email\":\"" + uniqueEmail("ma.other") + "\",\"password\":\""
                        + PASSWORD + "\"}"), 201, "outro administrador").id();
    }

    private static String couponJson(String code) {
        return "{\"code\":\"" + code + "\",\"type\":\"PERCENTAGE\",\"value\":10,\"startDate\":\"2020-01-01\","
                + "\"expirationDate\":\"2099-12-31\",\"maxUsage\":100}";
    }

    private String productRow(long id) {
        return jdbc.queryForMap("SELECT name, price, status, " + IMAGE_COUNT + " FROM product p WHERE id = ?", id)
                .toString();
    }

    private String couponRow(long id) {
        return jdbc.queryForMap("SELECT code, current_usage, max_usage FROM coupon WHERE id = ?", id).toString();
    }

    private java.util.List<Long> permissionIds(long personId) {
        return jdbc.queryForList("SELECT permission_id FROM person_permission WHERE person_id = ? "
                + "ORDER BY permission_id", Long.class, personId);
    }
}
