package io.github.liperasz.acemotors.audit.leak;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

// Família F, área do cliente: cada campo que o cliente não controla é enviado sozinho, junto de um corpo
// válido, e precisa ser recusado (400 sem efeito) ou ignorado (o banco não mostra o valor enviado).
// Regras: I-11 (nenhum cliente age sobre recurso de outro), "quem age vem do token" e "o cliente nunca
// manda o próprio id" (CLAUDE.md), I-01/I-06 (valores calculados pelo servidor) e o fluxo de status
class ClientMassAssignmentTest extends LeakTestSupport {

    // Campos de privilégio e de ciclo de vida da conta
    private static final String ADMIN_ID = "\"id\":1";

    private static final String PROFILE = "\"profile\":\"ADMINISTRATOR\"";

    private static final String ROLE = "\"role\":\"ROLE_ADMINISTRATOR\"";

    private static final String PERMISSIONS = "\"permissions\":[\"ROLE_REGISTER_ADMINISTRATOR\"]";

    private static final String AUTHORITIES = "\"authorities\":[\"ROLE_ADMINISTRATOR\"]";

    private static final String STATUS = "\"status\":\"BLOCKED\"";

    private static final String ANONYMIZED_AT = "\"anonymizedAt\":\"2020-01-01T00:00:00Z\"";

    private static final String DEACTIVATED_AT = "\"deactivatedAt\":\"2020-01-01T00:00:00Z\"";

    private static final String PASSWORD_HASH =
            "\"passwordHash\":\"$2a$10$abcdefghijklmnopqrstuuJ0Zk6Pq0k7mS0p0uY7pQ0p0uY7pQ0p0\"";

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {ADMIN_ID, PROFILE, ROLE, PERMISSIONS, AUTHORITIES, STATUS, ANONYMIZED_AT, PASSWORD_HASH})
    @DisplayName("I-12/I-13: o cadastro público não aceita id, perfil, permissões, status ou hash no corpo")
    void shouldNotGrantPrivilege_whenRegisterBodyHasForbiddenField(String field) {
        String email = uniqueEmail("ma.register");
        String body = "{\"name\":\"Cliente MA\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}";

        Response response = call(HttpMethod.POST, "/auth/register", null, withField(body, field));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM person WHERE email = ?", email))
                        .as("nenhuma pessoa criada").isZero(),
                () -> assertPlainActiveClient(email));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {ADMIN_ID, PROFILE, ROLE, PERMISSIONS, AUTHORITIES, STATUS, ANONYMIZED_AT,
            DEACTIVATED_AT, PASSWORD_HASH})
    @DisplayName("I-12/I-13: PUT /me não aceita id, perfil, permissões, status ou hash no corpo")
    void shouldNotGrantPrivilege_whenProfileUpdateHasForbiddenField(String field) {
        Buyer buyer = newBuyer("ma.me");
        String hashBefore = passwordHash(buyer.id());
        String body = "{\"name\":\"Nome Novo\",\"email\":\"" + buyer.email() + "\"}";

        Response response = call(HttpMethod.PUT, "/me", buyer.token(), withField(body, field));

        assertRejectedOrIgnored(response,
                () -> assertThat(jdbc.queryForObject("SELECT name FROM person WHERE id = ?", String.class, buyer.id()))
                        .as("nome não muda quando o corpo é recusado").isEqualTo(buyer.name()),
                () -> {
                    assertPlainActiveClient(buyer.email());
                    assertThat(passwordHash(buyer.id())).as("hash da senha").isEqualTo(hashBefore);
                    assertThat(jdbc.queryForObject("SELECT name FROM person WHERE id = 1", String.class))
                            .as("o administrador 1 não é alterado").doesNotContain("Nome Novo");
                });
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"personId", "clientId", "id"})
    @DisplayName("I-11: a troca de senha não aceita o id de outra pessoa no corpo")
    void shouldNotChangeOtherPassword_whenPasswordChangeHasPersonId(String fieldName) {
        Buyer attacker = newBuyer("ma.pwd.a");
        Buyer victim = newBuyer("ma.pwd.v");
        String victimHash = passwordHash(victim.id());
        String attackerHash = passwordHash(attacker.id());
        String body = "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"outra-senha-456\"}";

        Response response = call(HttpMethod.PUT, "/me/password", attacker.token(),
                withField(body, "\"" + fieldName + "\":" + victim.id()));

        assertRejectedOrIgnored(response,
                () -> assertThat(passwordHash(attacker.id())).as("senha de quem chamou").isEqualTo(attackerHash),
                () -> {});
        assertThat(passwordHash(victim.id())).as("senha da vítima").isEqualTo(victimHash);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"clientId", "personId"})
    @DisplayName("I-11: o novo endereço é sempre de quem está logado")
    void shouldCreateAddressForCaller_whenBodyHasOwnerId(String fieldName) {
        Buyer attacker = newBuyer("ma.addr.a");
        Buyer victim = newBuyer("ma.addr.v");
        long attackerBefore = addressCount(attacker.id());
        long victimBefore = addressCount(victim.id());

        Response response = call(HttpMethod.POST, "/me/addresses", attacker.token(),
                withField(addressJson("Rua Intrusa"), "\"" + fieldName + "\":" + victim.id()));

        assertRejectedOrIgnored(response,
                () -> assertThat(addressCount(attacker.id())).as("nada criado").isEqualTo(attackerBefore),
                () -> assertThat(addressCount(attacker.id())).as("criado para quem chamou")
                        .isEqualTo(attackerBefore + 1));
        assertThat(addressCount(victim.id())).as("endereços da vítima").isEqualTo(victimBefore);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"clientId", "personId", "id"})
    @DisplayName("I-11: editar o próprio endereço não move nem altera o endereço de outro cliente")
    void shouldKeepOwnership_whenAddressUpdateHasOwnerOrIdField(String fieldName) {
        Buyer attacker = newBuyer("ma.addr2.a");
        Buyer victim = newBuyer("ma.addr2.v");
        long value = fieldName.equals("id") ? victim.addressId() : victim.id();

        Response response = call(HttpMethod.PUT, "/me/addresses/" + attacker.addressId(), attacker.token(),
                withField(addressJson("Rua Trocada"), "\"" + fieldName + "\":" + value));

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(jdbc.queryForObject("SELECT person_id FROM address WHERE id = ?", Long.class, attacker.addressId()))
                .as("dono do endereço editado").isEqualTo(attacker.id());
        assertThat(jdbc.queryForObject("SELECT street FROM address WHERE id = ?", String.class, victim.addressId()))
                .as("endereço da vítima").isNotEqualTo("Rua Trocada");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"clientId", "personId"})
    @DisplayName("I-11: o novo telefone é sempre de quem está logado")
    void shouldCreatePhoneForCaller_whenBodyHasOwnerId(String fieldName) {
        Buyer attacker = newBuyer("ma.phone.a");
        Buyer victim = newBuyer("ma.phone.v");

        Response response = call(HttpMethod.POST, "/me/phones", attacker.token(),
                "{\"number\":\"45999990000\",\"" + fieldName + "\":" + victim.id() + "}");

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(count("SELECT COUNT(*) FROM phone WHERE person_id = ?", victim.id()))
                .as("telefones da vítima").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"clientId\":VICTIM", "\"maskedData\":\"VAZADO\""})
    @DisplayName("Forma de pagamento: o dono vem do token e o dado mascarado é calculado pelo servidor")
    void shouldIgnoreOwnerAndMask_whenSavingPaymentMethod(String field) {
        Buyer attacker = newBuyer("ma.spm.a");
        Buyer victim = newBuyer("ma.spm.v");
        String body = "{\"type\":\"CREDIT_CARD\",\"nickname\":\"Meu\",\"data\":\"" + VALID_CARD + "\"}";

        Response response = call(HttpMethod.POST, "/me/payment-methods", attacker.token(),
                withField(body, field.replace("VICTIM", String.valueOf(victim.id()))));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM saved_payment_method WHERE client_id = ?", attacker.id()))
                        .as("nada criado").isZero(),
                () -> assertThat(jdbc.queryForObject(
                        "SELECT masked_data FROM saved_payment_method WHERE client_id = ?", String.class, attacker.id()))
                        .as("dado mascarado").isNotEqualTo("VAZADO"));
        assertThat(count("SELECT COUNT(*) FROM saved_payment_method WHERE client_id = ?", victim.id()))
                .as("formas de pagamento da vítima").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"type\":\"PIX\"", "\"data\":\"5555555555554444\"", "\"maskedData\":\"VAZADO\"",
            "\"clientId\":VICTIM"})
    @DisplayName("Forma de pagamento: só o apelido é editável")
    void shouldChangeOnlyNickname_whenPaymentMethodUpdateHasOtherFields(String field) {
        Buyer attacker = newBuyer("ma.spm2.a");
        Buyer victim = newBuyer("ma.spm2.v");
        long id = expectStatus(call(HttpMethod.POST, "/me/payment-methods", attacker.token(),
                "{\"type\":\"CREDIT_CARD\",\"nickname\":\"Meu\",\"data\":\"" + VALID_CARD + "\"}"), 201, "cartão").id();
        String rowBefore = paymentMethodRow(id);

        Response response = call(HttpMethod.PUT, "/me/payment-methods/" + id, attacker.token(),
                withField("{\"nickname\":\"Outro\"}", field.replace("VICTIM", String.valueOf(victim.id()))));

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(paymentMethodRow(id)).as("tipo, dado mascarado e dono").isEqualTo(rowBefore);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"clientId", "personId"})
    @DisplayName("I-11: o favorito é sempre de quem está logado")
    void shouldFavoriteForCaller_whenBodyHasOwnerId(String fieldName) {
        Buyer attacker = newBuyer("ma.fav.a");
        Buyer victim = newBuyer("ma.fav.v");

        Response response = call(HttpMethod.POST, "/me/favorites", attacker.token(),
                "{\"productId\":1,\"" + fieldName + "\":" + victim.id() + "}");

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(count("SELECT COUNT(*) FROM favorite WHERE client_id = ?", victim.id()))
                .as("favoritos da vítima").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"clientId\":VICTIM", "\"cartId\":VICTIM_CART", "\"price\":0.01",
            "\"unitPrice\":0.01"})
    @DisplayName("I-11/I-02: o item vai para o carrinho de quem está logado, sem preço vindo do cliente")
    void shouldAddToCallerCart_whenCartItemHasForbiddenField(String field) {
        Buyer attacker = newBuyer("ma.cart.a");
        Buyer victim = newBuyer("ma.cart.v");
        addToCart(victim, 1L, 1);
        long victimCart = jdbc.queryForObject("SELECT id FROM cart WHERE client_id = ?", Long.class, victim.id());
        long product = newProduct(adminToken(), new BigDecimal("1000.00"));

        Response response = call(HttpMethod.POST, "/me/cart/items", attacker.token(),
                withField("{\"productId\":" + product + ",\"quantity\":1}", field
                        .replace("VICTIM_CART", String.valueOf(victimCart))
                        .replace("VICTIM", String.valueOf(victim.id()))));

        assertRejectedOrIgnored(response, () -> {}, () -> {
            long orderId = expectStatus(call(HttpMethod.POST, "/me/orders", attacker.token(),
                    "{\"addressId\":" + attacker.addressId() + "}"), 201, "checkout").id();
            assertThat(jdbc.queryForObject("SELECT total FROM orders WHERE id = ?", BigDecimal.class, orderId))
                    .as("o pedido usa o preço do produto").isEqualByComparingTo("1000.00");
        });
        assertThat(count("SELECT COUNT(*) FROM cart_item WHERE cart_id = ?", victimCart))
                .as("carrinho da vítima").isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"total\":0.01", "\"subtotal\":0.01", "\"discount\":999999", "\"status\":\"PAID\"",
            "\"clientId\":VICTIM"})
    @DisplayName("I-01/I-04/I-11: o checkout calcula valores e status no servidor e o pedido é de quem está logado")
    void shouldComputeOrderOnServer_whenCheckoutHasForbiddenField(String field) {
        Buyer attacker = newBuyer("ma.checkout.a");
        Buyer victim = newBuyer("ma.checkout.v");
        long product = newProduct(adminToken(), new BigDecimal("2500.00"));
        addToCart(attacker, product, 1);

        Response response = call(HttpMethod.POST, "/me/orders", attacker.token(),
                withField("{\"addressId\":" + attacker.addressId() + "}",
                        field.replace("VICTIM", String.valueOf(victim.id()))));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", attacker.id()))
                        .as("nenhum pedido criado").isZero(),
                () -> {
                    long orderId = response.id();
                    assertThat(jdbc.queryForMap("SELECT client_id, status, subtotal, discount, total FROM orders "
                            + "WHERE id = ?", orderId).toString())
                            .as("pedido gravado").isEqualTo(
                                    "{client_id=" + attacker.id() + ", status=AWAITING_PAYMENT, subtotal=2500.00, "
                                            + "discount=0.00, total=2500.00}");
                });
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", victim.id()))
                .as("pedidos da vítima").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"amount\":0.01", "\"status\":\"APPROVED\"", "\"orderId\":VICTIM_ORDER",
            "\"transactionCode\":\"FORJADO\""})
    @DisplayName("I-04/I-06: o pagamento usa o total do pedido da URL e o status decidido pelo servidor")
    void shouldComputePaymentOnServer_whenPaymentHasForbiddenField(String field) {
        String admin = adminToken();
        Buyer attacker = newBuyer("ma.pay.a");
        Buyer victim = newBuyer("ma.pay.v");
        long product = newProduct(admin, new BigDecimal("3000.00"));
        long orderId = newOrder(attacker, product);
        long victimOrder = newOrder(victim, newProduct(admin, new BigDecimal("10.00")));

        Response response = call(HttpMethod.POST, "/me/orders/" + orderId + "/payments", attacker.token(),
                withField("{\"method\":\"PIX\"}", field.replace("VICTIM_ORDER", String.valueOf(victimOrder))));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM payment WHERE order_id = ?", orderId))
                        .as("nenhum pagamento criado").isZero(),
                () -> assertThat(jdbc.queryForMap("SELECT status, amount, transaction_code <> 'FORJADO' AS own_code "
                        + "FROM payment WHERE order_id = ?", orderId).toString())
                        .as("pagamento PIX gravado")
                        .isEqualTo("{status=PENDING, amount=3000.00, own_code=1}"));
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId))
                .as("pedido continua aguardando pagamento").isEqualTo("AWAITING_PAYMENT");
        assertThat(count("SELECT COUNT(*) FROM payment WHERE order_id = ?", victimOrder))
                .as("pagamentos do pedido da vítima").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"orderItemId\":OTHER_ITEM", "\"productId\":OTHER_PRODUCT", "\"clientId\":VICTIM",
            "\"createdAt\":\"2020-01-01T00:00:00Z\""})
    @DisplayName("I-18: a avaliação fica no item da URL, com autor e data definidos pelo servidor")
    void shouldBindReviewToUrlItem_whenReviewHasForbiddenField(String field) {
        String admin = adminToken();
        Buyer attacker = newBuyer("ma.review.a");
        Buyer victim = newBuyer("ma.review.v");
        long product = newProduct(admin, new BigDecimal("50.00"));
        long otherProduct = newProduct(admin, new BigDecimal("60.00"));
        long itemId = deliveredOrderItem(attacker, admin, product);
        long otherItem = jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class,
                newOrder(victim, otherProduct));

        Response response = call(HttpMethod.POST, "/me/order-items/" + itemId + "/review", attacker.token(),
                withField("{\"rating\":4,\"comment\":\"bom\"}", field
                        .replace("OTHER_ITEM", String.valueOf(otherItem))
                        .replace("OTHER_PRODUCT", String.valueOf(otherProduct))
                        .replace("VICTIM", String.valueOf(victim.id()))));

        assertRejectedOrIgnored(response,
                () -> assertThat(count("SELECT COUNT(*) FROM review WHERE order_item_id = ?", itemId))
                        .as("nenhuma avaliação criada").isZero(),
                () -> assertThat(jdbc.queryForMap("SELECT order_item_id, YEAR(created_at) > 2020 AS server_date "
                        + "FROM review WHERE id = ?", response.id()).toString())
                        .isEqualTo("{order_item_id=" + itemId + ", server_date=1}"));
        assertThat(count("SELECT COUNT(*) FROM review r JOIN order_item i ON i.id = r.order_item_id "
                + "WHERE i.product_id = ?", otherProduct)).as("avaliações do outro produto").isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"\"orderItemId\":OTHER_ITEM", "\"createdAt\":\"2020-01-01T00:00:00Z\""})
    @DisplayName("I-18: editar a avaliação não muda o item avaliado nem a data")
    void shouldKeepItemAndDate_whenReviewUpdateHasForbiddenField(String field) {
        String admin = adminToken();
        Buyer attacker = newBuyer("ma.review2.a");
        long product = newProduct(admin, new BigDecimal("70.00"));
        long itemId = deliveredOrderItem(attacker, admin, product);
        long otherItem = deliveredOrderItem(attacker, admin, newProduct(admin, new BigDecimal("80.00")));
        long reviewId = newReview(attacker, itemId, "ok");
        String rowBefore = jdbc.queryForMap("SELECT order_item_id, created_at FROM review WHERE id = ?", reviewId)
                .toString();

        Response response = call(HttpMethod.PUT, "/me/reviews/" + reviewId, attacker.token(),
                withField("{\"rating\":3,\"comment\":\"mudou\"}",
                        field.replace("OTHER_ITEM", String.valueOf(otherItem))));

        assertRejectedOrIgnored(response, () -> {}, () -> {});
        assertThat(jdbc.queryForMap("SELECT order_item_id, created_at FROM review WHERE id = ?", reviewId).toString())
                .as("item e data da avaliação").isEqualTo(rowBefore);
    }

    // Cliente comum: está em client (não em administrator), ACTIVE, sem anonimização e sem permissão de administrador
    private void assertPlainActiveClient(String email) {
        long id = jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
        assertThat(id).as("id gerado pelo banco").isNotEqualTo(1L);
        assertThat(count("SELECT COUNT(*) FROM administrator WHERE id = ?", id)).as("não é administrador").isZero();
        assertThat(jdbc.queryForMap("SELECT status, anonymized_at, deactivated_at FROM client WHERE id = ?", id)
                .toString()).as("situação da conta")
                .isEqualTo("{status=ACTIVE, anonymized_at=null, deactivated_at=null}");
        assertThat(count("SELECT COUNT(*) FROM person_permission pp JOIN permission p ON p.id = pp.permission_id "
                + "WHERE pp.person_id = ? AND p.profile = 'ADMINISTRATOR'", id))
                .as("permissões de administrador").isZero();
        login(email, PASSWORD);
    }

    private String passwordHash(long personId) {
        return jdbc.queryForObject("SELECT password_hash FROM person WHERE id = ?", String.class, personId);
    }

    private long addressCount(long personId) {
        return count("SELECT COUNT(*) FROM address WHERE person_id = ?", personId);
    }

    private String paymentMethodRow(long id) {
        return jdbc.queryForMap("SELECT client_id, type, masked_data FROM saved_payment_method WHERE id = ?", id)
                .toString();
    }
}
