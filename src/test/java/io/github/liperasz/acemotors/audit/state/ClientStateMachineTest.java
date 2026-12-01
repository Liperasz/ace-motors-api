package io.github.liperasz.acemotors.audit.state;

import io.github.liperasz.acemotors.service.AccountService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Máquina de estado do cliente. Tabela esperada (regras do projeto + R-12):
//   ACTIVE → INACTIVE (só o próprio cliente, DELETE /me) | BLOCKED (admin)
//   INACTIVE → ACTIVE (o próprio cliente, dentro do prazo) | anonimizado (tarefa, depois do prazo)
//   BLOCKED → ACTIVE (admin)
//   O administrador só aplica ACTIVE/BLOCKED e não mexe em conta INACTIVE (R-12) nem anonimizada
class ClientStateMachineTest extends StateTestSupport {

    private static final List<String> STATES = List.of("ACTIVE", "INACTIVE", "BLOCKED", "ANONYMIZED");

    private static final List<String> ADMIN_TARGETS = List.of("ACTIVE", "INACTIVE", "BLOCKED");

    @Autowired
    private AccountService accountService;

    // Status, datas do ciclo de vida e quantidade de registros de histórico
    private record ClientSnapshot(String status, Object deactivatedAt, Object anonymizedAt, int history) {

    }

    private ClientSnapshot snapshot(long clientId) {
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, deactivated_at, anonymized_at FROM client WHERE id = ?", clientId);
        return new ClientSnapshot((String) row.get("status"), row.get("deactivated_at"), row.get("anonymized_at"),
                history(clientId).size());
    }

    private List<Map<String, Object>> history(long clientId) {
        return jdbc.queryForList("""
                SELECT previous_status, new_status, changed_by_id FROM client_status_history
                WHERE client_id = ? ORDER BY id""", clientId);
    }

    private Response adminSets(long clientId, String status) {
        return call(HttpMethod.PUT, "/clients/" + clientId + "/status", adminToken(),
                "{\"status\":\"" + status + "\",\"notes\":\"teste de transição\"}");
    }

    // A sessão do cliente é aberta antes da mudança de estado (o access token vale até expirar)
    private Buyer clientIn(String state) {
        Buyer buyer = newBuyer("client-" + state.toLowerCase());
        switch (state) {
            case "ACTIVE" -> {
            }
            case "INACTIVE" -> expectStatus(call(HttpMethod.DELETE, "/me", buyer.token(), null), 204, "desativação");
            case "INACTIVE_EXPIRED" -> {
                expectStatus(call(HttpMethod.DELETE, "/me", buyer.token(), null), 204, "desativação");
                expireGracePeriod(buyer.id());
            }
            case "BLOCKED" -> expectStatus(adminSets(buyer.id(), "BLOCKED"), 200, "bloqueio");
            case "ANONYMIZED" -> {
                expectStatus(call(HttpMethod.DELETE, "/me", buyer.token(), null), 204, "desativação");
                expireGracePeriod(buyer.id());
                accountService.anonymize(buyer.id());
                assertThat(snapshot(buyer.id()).anonymizedAt()).as("montagem: anonimizado").isNotNull();
            }
            default -> throw new IllegalArgumentException(state);
        }
        return buyer;
    }

    // Prazo padrão de 30 dias: a desativação passa para 31 dias atrás
    private void expireGracePeriod(long clientId) {
        jdbc.update("UPDATE client SET deactivated_at = DATE_SUB(deactivated_at, INTERVAL 31 DAY) WHERE id = ?",
                clientId);
    }

    static Stream<Arguments> adminMatrix() {
        List<Arguments> cells = new ArrayList<>();
        for (String from : STATES) {
            for (String to : ADMIN_TARGETS) {
                cells.add(Arguments.of(from, to));
            }
        }
        return cells.stream();
    }

    @ParameterizedTest(name = "{0} → {1}")
    @MethodSource("adminMatrix")
    @DisplayName("R-12 / Cliente: matriz do administrador (PUT /clients/{id}/status)")
    void adminTransitionMatrix(String from, String to) {
        Buyer buyer = clientIn(from);
        ClientSnapshot before = snapshot(buyer.id());

        Response response = adminSets(buyer.id(), to);

        boolean allowed = (from.equals("ACTIVE") && to.equals("BLOCKED"))
                || (from.equals("BLOCKED") && to.equals("ACTIVE"));
        if (allowed) {
            assertThat(response.status()).as("corpo: %s", response.body()).isEqualTo(200);
            assertThat(snapshot(buyer.id()).status()).isEqualTo(to);
            List<Map<String, Object>> rows = history(buyer.id());
            assertThat(rows).hasSize(before.history() + 1);
            assertThat(rows.get(rows.size() - 1)).containsEntry("previous_status", from)
                    .containsEntry("new_status", to);
            assertThat(((Number) rows.get(rows.size() - 1).get("changed_by_id")).longValue()).isEqualTo(adminId());
            return;
        }
        assertThat(snapshot(buyer.id())).as("recusa sem efeito colateral").isEqualTo(before);
        if (from.equals("ANONYMIZED")) {
            assertError(response, 400, to.equals("INACTIVE")
                    ? new String[] {"client.anonymized", "client.status-not-allowed"}
                    : new String[] {"client.anonymized"});
        } else if (to.equals("INACTIVE")) {
            assertError(response, 400, "client.status-not-allowed", "status.unchanged");
        } else if (from.equals(to)) {
            assertError(response, 400, "status.unchanged");
        } else {
            // INACTIVE → ACTIVE/BLOCKED (R-12): regra nova, ainda sem chave de mensagem definida
            assertError(response, 400);
        }
    }

    static Stream<Arguments> clientActions() {
        List<Arguments> cells = new ArrayList<>();
        for (String state : List.of("ACTIVE", "INACTIVE", "INACTIVE_EXPIRED", "BLOCKED", "ANONYMIZED")) {
            cells.add(Arguments.of(state, "deactivate"));
            cells.add(Arguments.of(state, "reactivate"));
        }
        return cells.stream();
    }

    @ParameterizedTest(name = "{1} conta {0}")
    @MethodSource("clientActions")
    @DisplayName("Cliente: matriz das ações do próprio cliente (DELETE /me e POST /me/reactivate)")
    void clientActionMatrix(String from, String action) {
        Buyer buyer = clientIn(from);
        ClientSnapshot before = snapshot(buyer.id());

        Response response = action.equals("deactivate")
                ? call(HttpMethod.DELETE, "/me", buyer.token(), null)
                : call(HttpMethod.POST, "/me/reactivate", buyer.token(), null);

        String expected = action.equals("deactivate") && from.equals("ACTIVE") ? "INACTIVE"
                : action.equals("reactivate") && from.equals("INACTIVE") ? "ACTIVE" : null;
        if (expected != null) {
            assertThat(response.status()).as("corpo: %s", response.body()).isIn(200, 204);
            assertThat(snapshot(buyer.id()).status()).isEqualTo(expected);
            List<Map<String, Object>> rows = history(buyer.id());
            assertThat(rows).hasSize(before.history() + 1);
            assertThat(rows.get(rows.size() - 1)).containsEntry("previous_status", from)
                    .containsEntry("new_status", expected).containsEntry("changed_by_id", null);
            return;
        }
        assertThat(snapshot(buyer.id())).as("recusa sem efeito colateral").isEqualTo(before);
        // Conta bloqueada ou anonimizada pode já ser barrada na autenticação: 401/403 também é recusa correta
        if ((from.equals("BLOCKED") || from.equals("ANONYMIZED")) && response.status() != 400) {
            assertThat(response.status()).as("corpo: %s", response.body()).isIn(401, 403);
            return;
        }
        String[] keys = switch (from + ":" + action) {
            case "INACTIVE:deactivate", "INACTIVE_EXPIRED:deactivate" -> new String[] {"account.not-active"};
            case "ACTIVE:reactivate" -> new String[] {"account.not-deactivated"};
            case "INACTIVE_EXPIRED:reactivate" -> new String[] {"account.reactivation-expired"};
            case "BLOCKED:deactivate" -> new String[] {"account.not-active", "client.blocked"};
            case "BLOCKED:reactivate" -> new String[] {"account.not-deactivated", "client.blocked"};
            case "ANONYMIZED:deactivate" -> new String[] {"account.not-active", "client.anonymized"};
            case "ANONYMIZED:reactivate" -> new String[] {"account.reactivation-expired", "client.anonymized"};
            default -> throw new IllegalStateException(from + ":" + action);
        };
        assertError(response, 400, keys);
    }

    @Test
    @DisplayName("Cliente: o bloqueio não é contornável desativando e reativando a própria conta")
    void blockCannotBeEscapedByDeactivateAndReactivate() {
        Buyer buyer = clientIn("BLOCKED");

        call(HttpMethod.DELETE, "/me", buyer.token(), null);
        call(HttpMethod.POST, "/me/reactivate", buyer.token(), null);

        assertThat(snapshot(buyer.id()).status()).isEqualTo("BLOCKED");
    }

    @Test
    @DisplayName("Cliente: ator errado — o cliente não muda o próprio status pela rota do administrador (403)")
    void clientCannotUseAdminStatusRoute() {
        Buyer buyer = clientIn("BLOCKED");
        Buyer other = clientIn("ACTIVE");
        ClientSnapshot before = snapshot(buyer.id());

        Response response = call(HttpMethod.PUT, "/clients/" + buyer.id() + "/status", other.token(),
                "{\"status\":\"ACTIVE\",\"notes\":\"desbloqueio indevido\"}");

        assertThat(snapshot(buyer.id())).isEqualTo(before);
        assertError(response, 403, "auth.forbidden");
        // Controle: a mesma requisição pelo administrador desbloqueia
        expectStatus(adminSets(buyer.id(), "ACTIVE"), 200, "controle");
    }
}
