package io.github.liperasz.acemotors.config.security;

import io.github.liperasz.acemotors.security.ApiAuthErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

// Segurança "Basic Auth" (aulas 01 e 02): e-mail e senha vão em toda requisição, no cabeçalho Authorization.
// Ativada com SECURITY_PROFILE=basic-security
@Profile("basic-security")
@Configuration
@EnableWebSecurity
public class BasicSecurityConfig {

    @Bean
    public SecurityFilterChain basicFilterChain(HttpSecurity http, ApiAuthErrorHandler errorHandler) throws Exception {
        // O cabeçalho WWW-Authenticate avisa o cliente HTTP de que a API espera Basic Auth
        AuthenticationEntryPoint entryPoint = (request, response, ex) -> {
            response.setHeader("WWW-Authenticate", "Basic realm=\"ace-motors\"");
            errorHandler.commence(request, response, ex);
        };

        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    PublicRoutes.permit(auth);
                    auth.anyRequest().authenticated();
                })
                .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(errorHandler));

        return http.build();
    }
}
