package io.github.liperasz.acemotors.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.ZoneId;

// Fuso do "dia" de negócio (validade dos cupons, filtro de pedidos por data e relatórios), independente do fuso do
// servidor: uma venda às 22h de Brasília é do mesmo dia mesmo com a API rodando em UTC.
// Os instantes continuam gravados em UTC no banco
@Configuration
public class BusinessZoneConfig {

    @Bean
    public ZoneId businessZone(@Value("${app.business-zone}") String zone) {
        return ZoneId.of(zone);
    }
}
