package io.github.liperasz.acemotors.audit.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// R-01: o administrador é desativado (não excluído), perde as sessões e não age mais em nome do sistema.
// R-02: só o super administrador gerencia administradores, e sempre sobra um super ativo
class AdministratorLifecycleTest extends AccessTestSupport {

    private String status(long adminId) {
        return jdbc.queryForObject("SELECT status FROM administrator WHERE id = ?", String.class, adminId);
    }

    @Test
    @DisplayName("R-01: desativar um administrador mantém o registro e recusa o login dele")
    void shouldKeepRecordAndRefuseLogin_whenAdministratorIsDisabled() {
        String superAdmin = session(createSuperAdministrator("r01.super")).accessToken();
        String targetEmail = createAdministrator("r01.target");
        long target = personId(targetEmail);

        Response response = call(HttpMethod.DELETE, "/administrators/" + target, superAdmin, null);

        assertThat(response.status()).as(response.body()).isEqualTo(204);
        assertThat(status(target)).isEqualTo("DISABLED");
        Response login = passwordLogin(targetEmail, PASSWORD, false);
        assertThat(login.status()).as(login.body()).isEqualTo(400);
        assertThat(login.body()).doesNotContain("access_token");
    }

    @Test
    @DisplayName("R-01: desativar encerra as sessões (a renovação é recusada)")
    void shouldRevokeSessions_whenAdministratorIsDisabled() {
        String superAdmin = session(createSuperAdministrator("r01.sessions.super")).accessToken();
        String targetEmail = createAdministrator("r01.sessions");
        Session targetSession = session(targetEmail);

        call(HttpMethod.DELETE, "/administrators/" + personId(targetEmail), superAdmin, null);

        assertThat(refresh(targetSession.refreshToken()).status()).isNotEqualTo(200);
    }

    @Test
    @DisplayName("R-01: o access token que sobrou não registra ação em nome do administrador desativado (400)")
    void shouldRejectActions_whenAdministratorIsDisabled() {
        String superAdmin = session(createSuperAdministrator("r01.action.super")).accessToken();
        String targetEmail = createAdministrator("r01.action");
        String targetToken = session(targetEmail).accessToken();
        long client = personId(registerClient("r01.action.client"));
        call(HttpMethod.DELETE, "/administrators/" + personId(targetEmail), superAdmin, null);

        Response response = call(HttpMethod.PUT, "/clients/" + client + "/status", targetToken,
                "{\"status\":\"BLOCKED\",\"notes\":\"tentativa\"}");

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT status FROM client WHERE id = ?", String.class, client))
                .isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("R-01: o super administrador reativa um administrador desativado, que volta a fazer login")
    void shouldAllowLogin_whenAdministratorIsReactivated() {
        String superAdmin = session(createSuperAdministrator("r01.reactivate.super")).accessToken();
        String targetEmail = createAdministrator("r01.reactivate");
        long target = personId(targetEmail);
        call(HttpMethod.DELETE, "/administrators/" + target, superAdmin, null);

        Response response = call(HttpMethod.POST, "/administrators/" + target + "/reactivate", superAdmin, null);

        assertThat(response.status()).as(response.body()).isEqualTo(200);
        assertThat(status(target)).isEqualTo("ACTIVE");
        assertThat(passwordLogin(targetEmail, PASSWORD, false).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("R-02: ninguém desativa a si mesmo (400)")
    void shouldRejectSelfDisable() {
        String email = createSuperAdministrator("r02.self");
        String token = session(email).accessToken();

        Response response = call(HttpMethod.DELETE, "/administrators/" + personId(email), token, null);

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertThat(status(personId(email))).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("R-02: administrador comum não reativa outro administrador (403)")
    void shouldRejectReactivation_whenCallerIsCommonAdministrator() {
        String superAdmin = session(createSuperAdministrator("r02.reactivate.super")).accessToken();
        long target = personId(createAdministrator("r02.reactivate.target"));
        call(HttpMethod.DELETE, "/administrators/" + target, superAdmin, null);
        String common = session(createAdministrator("r02.reactivate.common")).accessToken();

        Response response = call(HttpMethod.POST, "/administrators/" + target + "/reactivate", common, null);

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(status(target)).isEqualTo("DISABLED");
    }

    @Test
    @DisplayName("R-02: o último super administrador ativo não perde o papel (400)")
    void shouldKeepLastSuperAdministrator() {
        String email = createSuperAdministrator("r02.last");
        long id = personId(email);
        String token = session(email).accessToken();
        // Por um instante, este é o único super administrador ativo
        List<Long> others = jdbc.queryForList(
                "SELECT id FROM administrator WHERE super_admin = 1 AND id <> ?", Long.class, id);
        others.forEach(other -> jdbc.update("UPDATE administrator SET super_admin = 0 WHERE id = ?", other));
        try {
            Response response = call(HttpMethod.PUT, "/administrators/" + id, token,
                    "{\"name\":\"Último\",\"email\":\"" + email + "\",\"superAdmin\":false}");

            assertThat(response.status()).as(response.body()).isEqualTo(400);
            assertThat(jdbc.queryForObject("SELECT super_admin FROM administrator WHERE id = ?", Boolean.class, id))
                    .isTrue();
        } finally {
            others.forEach(other -> jdbc.update("UPDATE administrator SET super_admin = 1 WHERE id = ?", other));
        }
    }

    @Test
    @DisplayName("R-02: administrador criado sem indicação é comum; o super pode criar outro super")
    void shouldCreateCommonAdministratorByDefault() {
        String superAdmin = session(createSuperAdministrator("r02.default.super")).accessToken();

        long common = personId(createAdministrator("r02.default.common"));
        String email = uniqueEmail("r02.default.new.super");
        Response response = call(HttpMethod.POST, "/administrators", superAdmin, "{\"name\":\"Novo Super\",\"email\":\""
                + email + "\",\"password\":\"" + PASSWORD + "\",\"superAdmin\":true}");

        assertThat(response.status()).as(response.body()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT super_admin FROM administrator WHERE id = ?", Boolean.class, common))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT super_admin FROM administrator WHERE id = ?", Boolean.class,
                personId(email))).isTrue();
    }
}
