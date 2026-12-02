package io.github.liperasz.acemotors.audit.environment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import static org.assertj.core.api.Assertions.assertThat;

// S-01: em produção as contas dos dados de exemplo (senha pública) não entram mais, e o acesso começa pelo
// super administrador de ADMIN_EMAIL/ADMIN_PASSWORD. Contexto próprio, num banco descartável só dele
@TestPropertySource(properties = {
        "app.environment=production",
        "app.security.cookie.secure=true",
        "app.bootstrap.admin-email=" + ProductionSetupTest.ADMIN,
        "app.bootstrap.admin-password=" + ProductionSetupTest.ADMIN_PASSWORD
})
class ProductionSetupTest extends EnvironmentTestSupport {

    static final String ADMIN = "operador@acemotors.com";

    static final String ADMIN_PASSWORD = "senha-de-producao-forte";

    private int loginStatus(String email, String password) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("username", email);
        form.add("password", password);
        return client.post().uri("/oauth/token")
                .headers(headers -> headers.setBasicAuth("angular", "test-angular-secret"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .returnResult(String.class)
                .getStatus().value();
    }

    @Test
    @DisplayName("S-01: em produção, a senha pública dos dados de exemplo não entra em nenhuma conta")
    void shouldRefuseSamplePassword_inProduction() {
        assertThat(loginStatus(ADMIN_EMAIL, SEED_PASSWORD)).as("admin de exemplo").isEqualTo(400);
        assertThat(loginStatus("ana@email.com", SEED_PASSWORD)).as("cliente de exemplo").isEqualTo(400);
        assertThat(count("SELECT COUNT(*) FROM person WHERE password_hash LIKE '$2a$10$/r4NBn%'")).isZero();
    }

    @Test
    @DisplayName("S-01: o super administrador de ADMIN_EMAIL entra e gerencia administradores")
    void shouldCreateSuperAdministrator_fromEnvironment() {
        String token = login(ADMIN, ADMIN_PASSWORD);

        Response response = call(HttpMethod.POST, "/administrators", token, "{\"name\":\"Segundo\",\"email\":\""
                + uniqueEmail("prod.admin") + "\",\"password\":\"senha-forte-123\"}");

        assertThat(response.status()).as(response.body()).isEqualTo(201);
    }
}
