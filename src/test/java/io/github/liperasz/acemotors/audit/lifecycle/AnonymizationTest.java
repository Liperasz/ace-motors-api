package io.github.liperasz.acemotors.audit.lifecycle;

import io.github.liperasz.acemotors.job.AccountAnonymizationJob;
import io.github.liperasz.acemotors.service.AccountService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Anonimização (I-14, R-16, R-12): roda a tarefa agendada de verdade (a da base é um mock, para não rodar
// sozinha) e confere no banco o que sobra de dado pessoal, as sessões e se o e-mail volta a ficar livre.
// O endereço em texto do pedido (order_snapshot) fica por obrigação fiscal e não é conferido aqui
class AnonymizationTest extends LifecycleTestSupport {

    private static final String PHONE = "45999887766";

    @Autowired
    private AccountService accountService;

    // Dados pessoais únicos do cliente, para procurar o que sobrou depois da anonimização
    private record Original(Buyer buyer, String name, String street, String cardNickname, long orderId,
                            long reviewId, String reviewComment, String secondSession) {

    }

    private void runAnonymizationJob() {
        new AccountAnonymizationJob(accountService).run();
    }

    private Object anonymizedAt(long clientId) {
        return jdbc.queryForObject("SELECT anonymized_at FROM client WHERE id = ?", Object.class, clientId);
    }

    // Cliente com todos os tipos de dado pessoal, um pedido entregue e avaliado, um pedido de recuperação de
    // senha e duas sessões; desativado há 30 dias e 1 minuto e anonimizado pela tarefa
    private Original anonymizedClient() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String name = "Zuleica Quaresma " + tag;
        String street = "Rua Sigilosa " + tag;
        Buyer buyer = newBuyer("anon", name, street);
        String token = buyer.token();
        String admin = adminToken();

        expectStatus(call(HttpMethod.POST, "/me/phones", token, "{\"number\":\"" + PHONE + "\"}"), 201, "telefone");
        String nickname = "Cartao da " + tag;
        expectStatus(call(HttpMethod.POST, "/me/payment-methods", token, "{\"type\":\"CREDIT_CARD\",\"nickname\":\""
                + nickname + "\",\"data\":\"" + VALID_CARD + "\"}"), 201, "cartão salvo");
        expectStatus(call(HttpMethod.POST, "/me/favorites", token, "{\"productId\":" + SEED_PRODUCT + "}"), 201,
                "favorito");

        addToCart(buyer, SEED_PRODUCT, 1);
        long orderId = expectStatus(checkout(buyer, buyer.addressId(), null), 201, "checkout").id();
        expectStatus(payByCard(buyer, orderId), 201, "pagamento");
        expectStatus(changeOrderStatus(orderId, "SHIPPED"), 200, "envio");
        expectStatus(changeOrderStatus(orderId, "DELIVERED"), 200, "entrega");
        long itemId = jdbc.queryForObject("SELECT id FROM order_item WHERE order_id = ?", Long.class, orderId);
        String comment = "Comprei para a minha fazenda em Toledo " + tag;
        long reviewId = expectStatus(call(HttpMethod.POST, "/me/order-items/" + itemId + "/review", token,
                "{\"rating\":4,\"comment\":\"" + comment + "\"}"), 201, "avaliação").id();

        expectStatus(call(HttpMethod.POST, "/auth/password-recovery", null, "{\"email\":\"" + buyer.email() + "\"}"),
                204, "recuperação de senha");
        assertThat(count("SELECT COUNT(*) FROM password_recovery WHERE person_id = ?", buyer.id()))
                .as("montagem: link de recuperação gerado").isPositive();
        assertThat(count("SELECT COUNT(*) FROM email_confirmation WHERE person_id = ?", buyer.id()))
                .as("montagem: código de confirmação do cadastro").isPositive();
        String second = refreshCookie(expectStatus(passwordLogin(buyer.email(), PASSWORD), 200, "segundo login"));

        // Só agora o cliente desativa a conta: o segundo login renovou as sessões
        expectStatus(deactivate(buyer), 204, "desativação");
        deactivatedDaysAgo(buyer.id(), 30, 1);
        runAnonymizationJob();
        assertThat(anonymizedAt(buyer.id())).as("montagem: anonimizado pela tarefa").isNotNull();
        return new Original(buyer, name, street, nickname, orderId, reviewId, comment, second);
    }

    @Test
    @DisplayName("I-14: a tarefa só anonimiza a conta desativada depois dos 30 dias (fronteira de 1 minuto)")
    void jobSelectsOnlyAccountsPastTheGracePeriod() {
        Buyer inside = newBuyer("anon-inside");
        Buyer outside = newBuyer("anon-outside");
        Buyer active = newBuyer("anon-active");
        Buyer blocked = newBuyer("anon-blocked");
        expectStatus(deactivate(inside), 204, "desativação");
        expectStatus(deactivate(outside), 204, "desativação");
        deactivatedDaysAgo(inside.id(), 30, -1);
        deactivatedDaysAgo(outside.id(), 30, 1);
        expectStatus(changeClientStatus(blocked.id(), "BLOCKED"), 200, "bloqueio");

        runAnonymizationJob();

        assertThat(anonymizedAt(outside.id())).as("desativada há 30 dias e 1 minuto").isNotNull();
        assertThat(anonymizedAt(inside.id())).as("desativada há 30 dias menos 1 minuto").isNull();
        assertThat(anonymizedAt(active.id())).as("ativa").isNull();
        assertThat(anonymizedAt(blocked.id())).as("bloqueada agora").isNull();
        assertThat(jdbc.queryForObject("SELECT email FROM person WHERE id = ?", String.class, inside.id()))
                .as("conta no prazo intacta").isEqualTo(inside.email());
    }

    @Test
    @DisplayName("I-14: nome, e-mail e senha da pessoa não sobram depois da anonimização")
    void identityIsErased() {
        Original original = anonymizedClient();
        long id = original.buyer().id();

        String name = jdbc.queryForObject("SELECT name FROM person WHERE id = ?", String.class, id);
        String email = jdbc.queryForObject("SELECT email FROM person WHERE id = ?", String.class, id);
        String localPart = original.buyer().email().substring(0, original.buyer().email().indexOf('@'));

        assertThat(name).doesNotContain("Zuleica").doesNotContain("Quaresma");
        assertThat(email).isNotEqualToIgnoringCase(original.buyer().email()).doesNotContain(localPart);
        assertThat(passwordLogin(original.buyer().email(), PASSWORD).status()).as("login antigo").isNotEqualTo(200);
    }

    @Test
    @DisplayName("I-14: telefones, endereços e apelidos de cartão do cliente não sobram")
    void contactDataIsErased() {
        Original original = anonymizedClient();
        long id = original.buyer().id();

        assertThat(count("SELECT COUNT(*) FROM phone WHERE person_id = ? AND number = ?", id, PHONE))
                .as("telefone").isZero();
        assertThat(count("SELECT COUNT(*) FROM address WHERE person_id = ? AND street = ?", id, original.street()))
                .as("endereço do cadastro (o texto do pedido fica no order_snapshot)").isZero();
        assertThat(count("SELECT COUNT(*) FROM saved_payment_method WHERE client_id = ? AND nickname = ?", id,
                original.cardNickname())).as("apelido do cartão salvo").isZero();
    }

    @Test
    @DisplayName("R-16: o comentário das avaliações do cliente é apagado e a nota fica")
    void reviewCommentIsErasedAndRatingKept() {
        Original original = anonymizedClient();

        List<Object> row = jdbc.queryForObject("SELECT rating, comment FROM review WHERE id = ?",
                (rs, n) -> Arrays.asList(rs.getInt(1), rs.getString(2)), original.reviewId());

        assertThat(row.get(0)).as("nota").isEqualTo(4);
        assertThat(row.get(1)).as("comentário").isNull();
    }

    @Test
    @DisplayName("I-14: nenhuma sessão, link de recuperação de senha nem código de confirmação continua valendo")
    void sessionsAndRecoveryLinksAreRevoked() {
        Original original = anonymizedClient();
        long id = original.buyer().id();

        assertThat(liveSessions(id)).as("sessões vivas").isZero();
        assertThat(refresh(original.secondSession()).status()).as("refresh antigo").isNotEqualTo(200);
        assertThat(count("""
                SELECT COUNT(*) FROM password_recovery WHERE person_id = ? AND used = 0 AND expires_at > NOW(6)""",
                id)).as("links de recuperação ainda válidos").isZero();
        assertThat(count("SELECT COUNT(*) FROM email_confirmation WHERE person_id = ?", id))
                .as("códigos de confirmação").isZero();
    }

    @Test
    @DisplayName("I-14: o e-mail anonimizado fica livre para um cadastro novo, sem herdar nada da conta antiga")
    void emailBecomesReusable() {
        Original original = anonymizedClient();
        String email = original.buyer().email();

        Response response = register("Pessoa Nova", email.toUpperCase());

        expectStatus(response, 201, "novo cadastro com o mesmo e-mail");
        long newId = personId(email);
        assertThat(newId).isNotEqualTo(original.buyer().id());
        expectStatus(passwordLogin(email, PASSWORD), 200, "login da conta nova");
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", newId)).as("pedidos herdados").isZero();
        assertThat(count("SELECT COUNT(*) FROM address WHERE person_id = ?", newId)).as("endereços herdados").isZero();
    }

    @Test
    @DisplayName("I-14: o pedido e o endereço em texto ficam guardados (obrigação fiscal) com o valor intacto")
    void ordersAreKeptForFiscalRecords() {
        Original original = anonymizedClient();

        assertThat(orderStatus(original.orderId())).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("SELECT address_snapshot FROM order_snapshot WHERE order_id = ?", String.class,
                original.orderId())).contains(original.street());
    }

    // A recuperação de senha (assíncrona) fica de fora: esperar que um log não apareça exigiria Thread.sleep
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("R-16: cadastro, desativação e anonimização não gravam o e-mail no log")
    void lifecycleLogsNoEmail(CapturedOutput output) {
        Buyer buyer = newBuyer("anon-log");
        expectStatus(deactivate(buyer), 204, "desativação");
        deactivatedDaysAgo(buyer.id(), 30, 1);

        runAnonymizationJob();

        assertThat(anonymizedAt(buyer.id())).as("montagem: anonimizado").isNotNull();
        assertThat(output.getAll()).doesNotContainIgnoringCase(buyer.email());
    }

    // R-12: conta bloqueada é anonimizada depois de 180 dias de bloqueio, salvo pedido pago ou enviado
    @ParameterizedTest(name = "bloqueada há {0} dias, pedido pago = {1} → anonimizada = {2}")
    @CsvSource({"181, false, true", "179, false, false", "181, true, false"})
    @DisplayName("R-12: a tarefa anonimiza a conta bloqueada há mais de 180 dias, salvo pedido pago em andamento")
    void blockedAccountRetention(int blockedDaysAgo, boolean paidOrder, boolean expectedAnonymized) {
        Buyer buyer = newBuyer("anon-retention");
        if (paidOrder) {
            addToCart(buyer, SEED_PRODUCT, 1);
            long orderId = expectStatus(checkout(buyer, buyer.addressId(), null), 201, "checkout").id();
            expectStatus(payByCard(buyer, orderId), 201, "pagamento");
        }
        expectStatus(changeClientStatus(buyer.id(), "BLOCKED"), 200, "bloqueio");
        // A data do bloqueio é a do registro de histórico
        jdbc.update("""
                UPDATE client_status_history SET update_time = NOW(6) - INTERVAL ? DAY
                WHERE client_id = ? AND new_status = 'BLOCKED'""", blockedDaysAgo, buyer.id());

        runAnonymizationJob();

        if (expectedAnonymized) {
            assertThat(anonymizedAt(buyer.id())).as("anonimizada").isNotNull();
            assertThat(jdbc.queryForObject("SELECT email FROM person WHERE id = ?", String.class, buyer.id()))
                    .isNotEqualTo(buyer.email());
        } else {
            assertThat(anonymizedAt(buyer.id())).as("não anonimizada").isNull();
        }
    }
}
