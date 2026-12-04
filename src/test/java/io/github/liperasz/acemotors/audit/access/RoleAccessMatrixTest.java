package io.github.liperasz.acemotors.audit.access;

import io.github.liperasz.acemotors.audit.access.AccessMatrix.Audience;
import io.github.liperasz.acemotors.audit.access.AccessMatrix.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Cada linha da matriz contra cada tipo de chamador. O corpo é sempre "{}" (inválido para quase toda rota):
// quem não pode chamar tem de ser barrado com 401/403 antes de a validação devolver 400.
// Para quem pode, os ids da URL não existem: vale qualquer resposta que não seja 401/403
class RoleAccessMatrixTest extends AccessTestSupport {

    private static final String MISSING_ID = "999999";

    private enum Outcome { ALLOWED, UNAUTHORIZED, FORBIDDEN }

    private record Caller(String name, Function<Row, String> token, Function<Row, Outcome> expected) {

    }

    private Session client;

    private Session admin;

    private Session mobileClient;

    private Session mobileAdmin;

    private String clientNoPermissions;

    private String adminNoPermissions;

    private final Map<String, String> missingPermission = new HashMap<>();

    @TestFactory
    @DisplayName("Matriz de acesso: perfil, permissão, escopo e validade do token em cada endpoint")
    Stream<DynamicContainer> accessMatrix() {
        createCallers();
        List<Caller> callers = callers();
        return AccessMatrix.load().stream().map(row -> DynamicContainer.dynamicContainer(
                "[" + row.audience() + "] " + row.key(),
                callers.stream()
                        .filter(caller -> caller.expected().apply(row) != null)
                        .map(caller -> DynamicTest.dynamicTest(
                                caller.name() + " → " + caller.expected().apply(row),
                                () -> check(row, caller)))));
    }

    private void check(Row row, Caller caller) {
        Outcome expected = caller.expected().apply(row);
        Response response = send(row, caller.token().apply(row));
        String context = row.key() + " por " + caller.name() + ": " + response.status() + " " + response.body();
        switch (expected) {
            case ALLOWED -> {
                // /oauth/token e /oauth/revoke exigem o Basic da aplicação (não um usuário): 401 só por esse motivo
                assertThat(response.status()).as(context).isNotEqualTo(403);
                if (response.status() == 401) {
                    assertThat(response.body()).as(context).contains("Aplicação não autorizada");
                }
            }
            case UNAUTHORIZED -> {
                assertThat(response.status()).as(context).isEqualTo(401);
                assertApiError(response);
            }
            case FORBIDDEN -> {
                assertThat(response.status()).as(context).isEqualTo(403);
                assertApiError(response);
            }
        }
    }

    private Response send(Row row, String token) {
        String uri = row.path().replaceAll("\\{[^}]+}", MISSING_ID)
                + (row.params().isEmpty() ? "" : "?" + row.params() + "=true");
        HttpMethod method = HttpMethod.valueOf(row.method());
        if (uri.endsWith("/images") && method == HttpMethod.POST) {
            return upload(uri, token);
        }
        boolean hasBody = method == HttpMethod.POST || method == HttpMethod.PUT;
        return call(method, uri, token, hasBody ? "{}" : null);
    }

    private void createCallers() {
        client = session(registerClient("matrix.client"));
        // Super administrador: a única conta que pode tudo nas rotas de administrador (R-02)
        admin = session(createSuperAdministrator("matrix.admin"));

        String mobileClientEmail = registerClient("matrix.mobile.client");
        mobileClient = session(mobileClientEmail, true);
        mobileAdmin = session(createAdministrator("matrix.mobile.admin"), true);

        String email = registerClient("matrix.client.noperm");
        removeAllPermissions(email);
        clientNoPermissions = session(email).accessToken();

        email = createAdministrator("matrix.admin.noperm");
        removeAllPermissions(email);
        adminNoPermissions = session(email).accessToken();
    }

    // Conta com todas as permissões do perfil, menos a exigida pela rota (uma conta por permissão)
    private String withoutPermission(Row row) {
        return missingPermission.computeIfAbsent(row.permission(), permission -> {
            String email = row.audience() == Audience.CLIENT
                    ? registerClient("matrix.client.without")
                    : createAdministrator("matrix.admin.without");
            removePermission(email, permission);
            return session(email).accessToken();
        });
    }

    // DELETE /me desativa a conta de quem chama: o cliente que pode chamar usa uma conta descartável
    private String clientToken(Row row) {
        if (row.key().equals("DELETE /me")) {
            return session(registerClient("matrix.client.deactivate")).accessToken();
        }
        return client.accessToken();
    }

    private List<Caller> callers() {
        List<Caller> callers = new ArrayList<>();

        callers.add(new Caller("anônimo", row -> null,
                row -> row.audience() == Audience.PUBLIC ? Outcome.ALLOWED : Outcome.UNAUTHORIZED));

        callers.add(new Caller("cliente", this::clientToken,
                row -> row.audience() == Audience.ADMIN ? Outcome.FORBIDDEN : Outcome.ALLOWED));

        callers.add(new Caller("administrador", row -> admin.accessToken(),
                row -> row.audience() == Audience.CLIENT ? Outcome.FORBIDDEN : Outcome.ALLOWED));

        callers.add(new Caller("cliente sem nenhuma permissão", row -> clientNoPermissions,
                row -> switch (row.audience()) {
                    case PUBLIC -> null;
                    case ANY_USER -> Outcome.ALLOWED;
                    case CLIENT, ADMIN -> Outcome.FORBIDDEN;
                }));

        callers.add(new Caller("administrador sem nenhuma permissão", row -> adminNoPermissions,
                row -> switch (row.audience()) {
                    case PUBLIC -> null;
                    case ANY_USER -> Outcome.ALLOWED;
                    case CLIENT, ADMIN -> Outcome.FORBIDDEN;
                }));

        callers.add(new Caller("perfil certo sem a permissão da rota", this::withoutPermission,
                row -> row.audience() == Audience.CLIENT || row.audience() == Audience.ADMIN
                        ? Outcome.FORBIDDEN : null));

        // Aplicação mobile: só escopo read
        callers.add(new Caller("cliente pela aplicação mobile", row -> mobileClient.accessToken(),
                row -> switch (row.audience()) {
                    case PUBLIC -> null;
                    case ADMIN -> Outcome.FORBIDDEN;
                    case ANY_USER, CLIENT -> row.method().equals("GET") ? Outcome.ALLOWED : Outcome.FORBIDDEN;
                }));

        callers.add(new Caller("administrador pela aplicação mobile", row -> mobileAdmin.accessToken(),
                row -> switch (row.audience()) {
                    case PUBLIC -> null;
                    case CLIENT -> Outcome.FORBIDDEN;
                    case ANY_USER, ADMIN -> row.method().equals("GET") ? Outcome.ALLOWED : Outcome.FORBIDDEN;
                }));

        // Token vencido e refresh token no lugar do access token, sempre da conta que poderia chamar
        callers.add(new Caller("token vencido", row -> expired(ownerOf(row).accessToken()),
                row -> row.audience() == Audience.PUBLIC ? null : Outcome.UNAUTHORIZED));

        callers.add(new Caller("refresh token como access token", row -> ownerOf(row).refreshToken(),
                row -> row.audience() == Audience.PUBLIC ? null : Outcome.UNAUTHORIZED));

        return callers;
    }

    private Session ownerOf(Row row) {
        return row.audience() == Audience.ADMIN ? admin : client;
    }
}
