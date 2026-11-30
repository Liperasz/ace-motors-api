package io.github.liperasz.acemotors.config;

import org.flywaydb.core.api.Location;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Dados de demonstração (clientes, pedidos, avaliações...) para apresentar a API com as telas já preenchidas.
// Ficam fora das migrations normais, em db/demo, e só entram no banco com DEMO_DATA=true: assim um banco de
// produção nunca recebe dados fictícios sem querer
@Configuration
public class DemoDataConfig {

    @Bean
    public FlywayConfigurationCustomizer demoDataLocation(@Value("${app.demo-data}") boolean demoData) {
        return configuration -> {
            if (demoData) {
                List<Location> locations = new ArrayList<>(Arrays.asList(configuration.getLocations()));
                locations.add(new Location("classpath:db/demo"));
                configuration.locations(locations.toArray(new Location[0]));
            }
        };
    }
}
