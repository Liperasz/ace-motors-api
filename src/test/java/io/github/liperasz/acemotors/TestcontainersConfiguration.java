package io.github.liperasz.acemotors;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

// Banco descartável para os testes. Como bean, sobe uma vez por contexto do Spring e é reaproveitado
// pelas classes de teste que usam a mesma configuração; o @ServiceConnection aponta o datasource para ele.
// Padrão: MySQL 8.4 (o motor da entrega). Para a portabilidade:
//   -Daudit.db=postgres           PostgreSQL (schema portado em src/test/resources/db/postgresql)
//   -Daudit.db.image=postgres:18  outra imagem do motor escolhido
//   -Daudit.db.timezone=UTC       fuso do servidor do banco (o da JVM é -DargLine=-Duser.timezone=...)
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // Mesma imagem do docker-compose.yml
    @Bean
    @ServiceConnection
    @ConditionalOnProperty(name = "audit.db", havingValue = "mysql", matchIfMissing = true)
    MySQLContainer mysqlContainer(Environment environment) {
        MySQLContainer container = new MySQLContainer(
                DockerImageName.parse(environment.getProperty("audit.db.image", "mysql:8.4")));
        String timezone = environment.getProperty("audit.db.timezone");
        if (timezone != null) {
            container.withEnv("TZ", timezone);
        }
        return container;
    }

    // Supabase usa PostgreSQL 17 nos projetos novos
    @Bean
    @ServiceConnection
    @ConditionalOnProperty(name = "audit.db", havingValue = "postgres")
    PostgreSQLContainer postgresContainer(Environment environment) {
        PostgreSQLContainer container = new PostgreSQLContainer(
                DockerImageName.parse(environment.getProperty("audit.db.image", "postgres:17"))
                        .asCompatibleSubstituteFor("postgres"));
        String timezone = environment.getProperty("audit.db.timezone");
        if (timezone != null) {
            container.withEnv("TZ", timezone).withCommand("postgres", "-c", "timezone=" + timezone);
        }
        return container;
    }

    // As migrations de src/main são de MySQL; no PostgreSQL o Flyway usa o schema portado só para teste
    @Bean
    @ConditionalOnProperty(name = "audit.db", havingValue = "postgres")
    DynamicPropertyRegistrar postgresMigrations() {
        return registry -> registry.add("spring.flyway.locations", () -> "classpath:db/postgresql");
    }
}
