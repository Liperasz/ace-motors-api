package io.github.liperasz.acemotors.audit.environment;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThatCode;

// As migrations de produção (src/main/resources/db/migration) aplicadas num PostgreSQL limpo, sem o Spring.
// Mostra se trocar o motor (Supabase, RDS for PostgreSQL) exige reescrever o schema.
// O motor da entrega é o MySQL 8.4, então fica fora da execução padrão: -Dtest.excludedGroups= inclui
@Tag("audit")
@Tag("environment")
@Tag("postgres")
class ProductionMigrationsPortabilityTest {

    @Test
    @DisplayName("Portabilidade: as migrations de produção aplicam num PostgreSQL 17 limpo")
    void shouldApplyProductionMigrations_onCleanPostgres() {
        String image = System.getProperty("audit.postgres.image", "postgres:17");
        try (PostgreSQLContainer postgres = new PostgreSQLContainer(
                DockerImageName.parse(image).asCompatibleSubstituteFor("postgres"))) {
            postgres.start();
            Flyway flyway = Flyway.configure()
                    .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                    .locations("classpath:db/migration")
                    .load();

            assertThatCode(flyway::migrate)
                    .as("migrations de produção no %s", image)
                    .doesNotThrowAnyException();
        }
    }
}
