package io.github.liperasz.acemotors.audit.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// A renovação (refresh token) devolve um access token com o mesmo perfil do login: o administrador continua
// administrador (e o super continua super), e o cliente continua cliente
class RefreshAuthoritiesTest extends AccessTestSupport {

    private static List<String> authorities(String accessToken) {
        String payload = new String(Base64.getUrlDecoder().decode(accessToken.split("\\.")[1]), StandardCharsets.UTF_8);
        List<String> authorities = new ArrayList<>();
        JSON.readTree(payload).get("authorities").forEach(node -> authorities.add(node.asString()));
        return authorities;
    }

    private static String accessToken(Response response) {
        assertThat(response.status()).as("renovação: %s", response.body()).isEqualTo(200);
        JsonNode json = response.json();
        return json.get("access_token").asString();
    }

    @Test
    @DisplayName("Renovação: o super administrador continua com ROLE_ADMINISTRATOR e ROLE_SUPER_ADMINISTRATOR")
    void shouldKeepSuperAdministratorRoles_onRefresh() {
        String email = createSuperAdministrator("refresh.super");
        Session login = session(email);

        String renewed = accessToken(refresh(login.refreshToken()));

        assertThat(authorities(renewed))
                .as("perfil depois da renovação")
                .contains("ROLE_ADMINISTRATOR", "ROLE_SUPER_ADMINISTRATOR")
                .doesNotContain("ROLE_CLIENT")
                .containsExactlyInAnyOrderElementsOf(authorities(login.accessToken()));
        assertThat(call(HttpMethod.GET, "/clients", renewed, null).status()).as("área de admin").isEqualTo(200);
        assertThat(call(HttpMethod.GET, "/administrators", renewed, null).status()).as("área do super").isEqualTo(200);
    }

    @Test
    @DisplayName("Renovação: o administrador comum continua administrador (e não vira super)")
    void shouldKeepAdministratorRoles_onRefresh() {
        String email = createAdministrator("refresh.admin");
        Session login = session(email);

        String renewed = accessToken(refresh(login.refreshToken()));

        assertThat(authorities(renewed))
                .contains("ROLE_ADMINISTRATOR")
                .doesNotContain("ROLE_CLIENT", "ROLE_SUPER_ADMINISTRATOR")
                .containsExactlyInAnyOrderElementsOf(authorities(login.accessToken()));
        assertThat(call(HttpMethod.GET, "/clients", renewed, null).status()).as("área de admin").isEqualTo(200);
    }

    @Test
    @DisplayName("Renovação: o cliente continua cliente")
    void shouldKeepClientRole_onRefresh() {
        String email = registerClient("refresh.client");
        Session login = session(email);

        String renewed = accessToken(refresh(login.refreshToken()));

        assertThat(authorities(renewed))
                .contains("ROLE_CLIENT")
                .doesNotContain("ROLE_ADMINISTRATOR")
                .containsExactlyInAnyOrderElementsOf(authorities(login.accessToken()));
        assertThat(call(HttpMethod.GET, "/me/cart", renewed, null).status()).as("área do cliente").isEqualTo(200);
    }

    @Test
    @DisplayName("Renovação em sequência (vários F5): o administrador nunca perde o perfil")
    void shouldKeepAdministratorRoles_onChainedRefresh() {
        String email = createSuperAdministrator("refresh.chain");
        String refreshToken = session(email).refreshToken();

        for (int i = 0; i < 3; i++) {
            Response response = refresh(refreshToken);
            assertThat(authorities(accessToken(response))).as("renovação %d", i + 1)
                    .contains("ROLE_ADMINISTRATOR", "ROLE_SUPER_ADMINISTRATOR");
            refreshToken = refreshCookie(response);
        }
    }

    @Test
    @DisplayName("Renovação: administrador desativado com a sessão ainda viva não renova")
    void shouldRefuseRefresh_whenAdministratorWasDisabled() {
        String email = createAdministrator("refresh.disabled");
        Session login = session(email);
        // Sem passar pela API (que também encerraria as sessões): só a conferência da renovação pode barrar
        jdbc.update("UPDATE administrator SET status = 'DISABLED' WHERE id = ?", personId(email));

        assertThat(refresh(login.refreshToken()).status()).as("renovação do desativado").isNotEqualTo(200);
    }
}
