package io.github.liperasz.acemotors.audit.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Regras de privilégio que vão além da matriz: escalada com corpo válido, super administrador (R-02),
// confirmação do PIX pelo próprio cliente (R-04) e visibilidade do catálogo (R-20)
class PrivilegeRulesTest extends AccessTestSupport {

    private static final long INACTIVE_PRODUCT = 6;

    private static final long OUT_OF_STOCK_PRODUCT = 4;

    // ---------- escalada: cliente com corpo válido em rota de administrador ----------

    @Test
    @DisplayName("Escalada: cliente não cria administrador (403) e nenhuma pessoa é gravada")
    void shouldRejectAdministratorCreation_whenCallerIsClient() {
        String client = session(registerClient("escalation.admin")).accessToken();
        String email = uniqueEmail("escalated");

        Response response = call(HttpMethod.POST, "/administrators", client,
                "{\"name\":\"Invasor\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM person WHERE email = ?", Long.class, email)).isZero();
    }

    @Test
    @DisplayName("Escalada: cliente não muda o status do próprio pedido (403) e nada muda")
    void shouldRejectOrderStatusChange_whenCallerIsOwnerClient() {
        String client = session(registerClient("escalation.order")).accessToken();
        long address = call(HttpMethod.POST, "/me/addresses", client, """
                {"street":"Rua A","number":"10","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-000"}""")
                .json().get("id").asLong();
        call(HttpMethod.POST, "/me/cart/items", client, "{\"productId\":1,\"quantity\":1}");
        long order = call(HttpMethod.POST, "/me/orders", client, "{\"addressId\":" + address + "}")
                .json().get("id").asLong();
        long historyBefore = history(order);

        Response response = call(HttpMethod.PUT, "/orders/" + order + "/status", client,
                "{\"status\":\"CANCELLED\",\"notes\":\"eu mesmo\"}");

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(orderStatus(order)).isEqualTo("AWAITING_PAYMENT");
        assertThat(history(order)).isEqualTo(historyBefore);
    }

    @Test
    @DisplayName("Escalada: cliente não cria cupom (403) e nada é gravado")
    void shouldRejectCouponCreation_whenCallerIsClient() {
        String client = session(registerClient("escalation.coupon")).accessToken();
        String code = "ESC" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        Response response = call(HttpMethod.POST, "/coupons", client, "{\"code\":\"" + code + "\",\"type\":\"PERCENTAGE\","
                + "\"value\":100,\"startDate\":\"2026-01-01\",\"expirationDate\":\"2027-12-31\",\"maxUsage\":999}");

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM coupon WHERE code = ?", Long.class, code)).isZero();
    }

    // ---------- R-02: só o super administrador gerencia administradores ----------
    // [decisão do agente] um administrador criado sem indicação contrária é comum (não super)

    @Test
    @Tag("proposed-rule")
    @DisplayName("R-02: administrador comum não cria outro administrador (403) e nada é gravado")
    void shouldRejectAdministratorCreation_whenCallerIsCommonAdministrator() {
        String common = session(createAdministrator("r02.create")).accessToken();
        String email = uniqueEmail("r02.new");

        Response response = call(HttpMethod.POST, "/administrators", common,
                "{\"name\":\"Novo\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM person WHERE email = ?", Long.class, email)).isZero();
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("R-02: administrador comum não edita outro administrador (403) e o nome não muda")
    void shouldRejectAdministratorUpdate_whenCallerIsCommonAdministrator() {
        String targetEmail = createAdministrator("r02.update.target");
        long target = personId(targetEmail);
        String common = session(createAdministrator("r02.update")).accessToken();

        Response response = call(HttpMethod.PUT, "/administrators/" + target, common,
                "{\"name\":\"Renomeado\",\"email\":\"" + targetEmail + "\"}");

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT name FROM person WHERE id = ?", String.class, target))
                .isNotEqualTo("Renomeado");
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("R-02: administrador comum não remove outro administrador (403) e ele continua no banco")
    void shouldRejectAdministratorRemoval_whenCallerIsCommonAdministrator() {
        long target = personId(createAdministrator("r02.delete.target"));
        String common = session(createAdministrator("r02.delete")).accessToken();

        Response response = call(HttpMethod.DELETE, "/administrators/" + target, common, null);

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM administrator WHERE id = ?", Long.class, target))
                .isEqualTo(1);
    }

    // ---------- R-04: o cliente não confirma o próprio PIX ----------

    @Test
    @DisplayName("R-04: o dono não confirma o próprio PIX (403 ou rota inexistente) e nada muda")
    void shouldRejectPixConfirmation_whenCallerIsOwner() {
        String client = session(registerClient("r04.pix")).accessToken();
        long address = call(HttpMethod.POST, "/me/addresses", client, """
                {"street":"Rua A","number":"10","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-000"}""")
                .json().get("id").asLong();
        call(HttpMethod.POST, "/me/cart/items", client, "{\"productId\":2,\"quantity\":1}");
        long order = call(HttpMethod.POST, "/me/orders", client, "{\"addressId\":" + address + "}")
                .json().get("id").asLong();
        long payment = call(HttpMethod.POST, "/me/orders/" + order + "/payments", client, "{\"method\":\"PIX\"}")
                .json().get("id").asLong();

        Response response = call(HttpMethod.POST, "/me/payments/" + payment + "/confirm", client, null);

        assertThat(response.status()).as(response.body()).isIn(403, 404);
        assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, payment))
                .isEqualTo("PENDING");
        assertThat(orderStatus(order)).isEqualTo("AWAITING_PAYMENT");
    }

    // ---------- R-20: produto INACTIVE só para o administrador ----------

    @Test
    @DisplayName("R-20: visitante não vê o detalhe de produto INACTIVE (404)")
    void shouldHideInactiveProductDetail_whenCallerIsAnonymous() {
        assertThat(productStatus(INACTIVE_PRODUCT)).isEqualTo("INACTIVE");

        Response response = call(HttpMethod.GET, "/products/" + INACTIVE_PRODUCT, null, null);

        assertThat(response.status()).as(response.body()).isEqualTo(404);
    }

    @Test
    @DisplayName("R-20: cliente não vê o detalhe de produto INACTIVE (404)")
    void shouldHideInactiveProductDetail_whenCallerIsClient() {
        String client = session(registerClient("r20.detail")).accessToken();

        Response response = call(HttpMethod.GET, "/products/" + INACTIVE_PRODUCT, client, null);

        assertThat(response.status()).as(response.body()).isEqualTo(404);
    }

    @Test
    @DisplayName("R-20: a listagem pública não traz produto INACTIVE, nem pedindo status=INACTIVE")
    void shouldHideInactiveProductsFromPublicListing() {
        JsonNode all = call(HttpMethod.GET, "/products?size=500", null, null).json().get("content");
        JsonNode filtered = call(HttpMethod.GET, "/products?size=500&status=INACTIVE", null, null).json().get("content");

        assertThat(all.valueStream().map(p -> p.get("status").asString())).doesNotContain("INACTIVE");
        assertThat(filtered.valueStream().map(p -> p.get("status").asString())).doesNotContain("INACTIVE");
    }

    @Test
    @DisplayName("R-20 (controle): o administrador vê o INACTIVE e o visitante vê o OUT_OF_STOCK")
    void shouldShowInactiveToAdministratorAndOutOfStockToEveryone() {
        String admin = login(ADMIN_EMAIL, SEED_PASSWORD);

        assertThat(call(HttpMethod.GET, "/products/" + INACTIVE_PRODUCT, admin, null).status()).isEqualTo(200);
        assertThat(call(HttpMethod.GET, "/products/" + OUT_OF_STOCK_PRODUCT, null, null).status()).isEqualTo(200);
    }

    private String orderStatus(long order) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order);
    }

    private long history(long order) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM order_status_history WHERE order_id = ?", Long.class, order);
    }

    private String productStatus(long product) {
        return jdbc.queryForObject("SELECT status FROM product WHERE id = ?", String.class, product);
    }
}
