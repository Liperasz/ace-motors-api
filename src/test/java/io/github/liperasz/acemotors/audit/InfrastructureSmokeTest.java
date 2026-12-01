package io.github.liperasz.acemotors.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InfrastructureSmokeTest extends AuditTestBase {

    @Test
    @DisplayName("R-25: os testes rodam num MySQL 8.4 descartável, com todas as migrations aplicadas")
    void shouldRunOnDisposableMySql84() {
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("test");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class)).isPositive();
    }

    @Test
    @DisplayName("R-25: a API do teste autentica o administrador do seed e responde com o token")
    void shouldAuthenticateSeedAdministrator() {
        String token = login(ADMIN_EMAIL, SEED_PASSWORD);
        client.get().uri("/me")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange()
                .expectStatus().isOk();
    }
}
