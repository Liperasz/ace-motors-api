package io.github.liperasz.acemotors.config.security;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

// Rotas que não exigem login (RNF-A01), iguais nos dois tipos de segurança: catálogo, imagens e cadastro.
// Todo o resto precisa de usuário autenticado
public final class PublicRoutes {

    private PublicRoutes () {

    }

    public static void permit(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry auth) {
        auth
                // Histórico de status do produto é dado administrativo, apesar de ficar dentro de /products
                .requestMatchers(HttpMethod.GET, "/products/*/status-history").authenticated()
                .requestMatchers(HttpMethod.GET, "/products", "/products/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/categories", "/categories/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/reviews/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/uploads/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/clients").permitAll()
                // Página de erro interna do Spring: sem isto, um erro numa rota pública viraria 401
                .requestMatchers("/error").permitAll();
    }
}
