package io.github.liperasz.acemotors.config.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

// CORS: libera o frontend, que roda em outra origem (ex: localhost:4200), para chamar a API pelo navegador.
// Fica na configuração do Spring Security (.cors() nos dois profiles), que responde o "preflight" (OPTIONS) antes
// de exigir login. allowCredentials permite o cookie do refresh token; por isso as origens são uma lista fixa
// (com credenciais, o navegador não aceita "*")
@Configuration
public class CorsConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") String allowedOrigins) {
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();

        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT));
        // O navegador esconde do JavaScript os cabeçalhos não expostos. O frontend lê o Location (URL do recurso
        // criado), o Retry-After (quanto falta para tentar o login de novo) e o Content-Disposition (nome do PDF)
        configuration.setExposedHeaders(List.of(HttpHeaders.LOCATION, HttpHeaders.RETRY_AFTER,
                HttpHeaders.CONTENT_DISPOSITION));
        configuration.setAllowCredentials(true);
        // O navegador guarda a resposta do preflight por 1 hora, em vez de perguntar antes de cada requisição
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
