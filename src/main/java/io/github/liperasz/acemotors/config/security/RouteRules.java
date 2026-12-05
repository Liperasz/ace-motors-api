package io.github.liperasz.acemotors.config.security;

import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

// Regras de acesso por URL, iguais nos dois tipos de segurança. Ficam no filtro do Spring Security, antes do
// controller: assim um cliente em rota de administrador recebe 403 antes de o corpo ser validado.
// Depois daqui, o @PreAuthorize de cada endpoint ainda confere a permissão específica (ex: ROLE_REGISTER_PRODUCT).
// Com tokens (oauth-security), cada regra também confere o escopo da aplicação: GET exige "read", o resto "write"
public final class RouteRules {

    private static final String ADMINISTRATOR = "ROLE_ADMINISTRATOR";

    private static final String CLIENT = "ROLE_CLIENT";

    private static final String SUPER_ADMINISTRATOR = "ROLE_SUPER_ADMINISTRATOR";

    // Áreas só de administrador
    private static final String[] ADMIN_AREA = {
            "/clients/**", "/orders/**", "/payments/**", "/administrators/**", "/reports/**", "/coupons/**"
    };

    private RouteRules () {

    }

    public static void apply(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry auth,
            boolean checkScopes) {
        // Públicas: login, logout, cadastro, recuperação de senha, catálogo e imagens
        auth.requestMatchers(HttpMethod.POST, "/oauth/token", "/oauth/revoke", "/auth/register",
                "/auth/password-recovery", "/auth/password-reset", "/auth/email-confirmation",
                "/auth/email-confirmation/resend").permitAll();
        auth.requestMatchers(HttpMethod.GET, "/products/*/status-history").access(access(ADMINISTRATOR, checkScopes));
        auth.requestMatchers(HttpMethod.GET, "/products", "/products/**", "/categories", "/categories/**",
                "/reviews/*", "/uploads/**").permitAll();
        // Documentação da API (Swagger)
        auth.requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
                .permitAll();
        // Página de erro interna do Spring: sem isto, um erro numa rota pública viraria 401
        auth.requestMatchers("/error").permitAll();

        // Conta de quem está logado (cliente ou administrador)
        auth.requestMatchers("/me", "/me/password").access(access(null, checkScopes));

        // Área do cliente: carrinho, pedidos, pagamentos, endereços...
        auth.requestMatchers("/me/**").access(access(CLIENT, checkScopes));

        // Gerenciar administradores (criar, editar, desativar, reativar): só o super administrador
        auth.requestMatchers(HttpMethod.POST, "/administrators", "/administrators/**")
                .access(access(SUPER_ADMINISTRATOR, checkScopes));
        auth.requestMatchers(HttpMethod.PUT, "/administrators/**").access(access(SUPER_ADMINISTRATOR, checkScopes));
        auth.requestMatchers(HttpMethod.DELETE, "/administrators/**").access(access(SUPER_ADMINISTRATOR, checkScopes));

        // Administração: catálogo (escrita), clientes, pedidos, pagamentos, cupons, relatórios e moderação
        auth.requestMatchers(ADMIN_AREA).access(access(ADMINISTRATOR, checkScopes));
        auth.requestMatchers(HttpMethod.POST, "/products/**", "/categories/**").access(access(ADMINISTRATOR, checkScopes));
        auth.requestMatchers(HttpMethod.PUT, "/products/**", "/categories/**").access(access(ADMINISTRATOR, checkScopes));
        auth.requestMatchers(HttpMethod.DELETE, "/products/**", "/categories/**", "/reviews/**")
                .access(access(ADMINISTRATOR, checkScopes));

        // Qualquer outra rota: só com login
        auth.anyRequest().access(access(null, checkScopes));
    }

    // Perfil exigido (null = qualquer usuário logado) e, com tokens, o escopo de acordo com o método HTTP
    private static AuthorizationManager<RequestAuthorizationContext> access(String role, boolean checkScopes) {
        AuthorizationManager<RequestAuthorizationContext> profile = role == null
                ? AuthenticatedAuthorizationManager.authenticated()
                : AuthorityAuthorizationManager.hasAuthority(role);

        if (!checkScopes) {
            return profile;
        }

        AuthorizationManager<RequestAuthorizationContext> read =
                AuthorizationManagers.allOf(profile, AuthorityAuthorizationManager.hasAuthority("SCOPE_read"));
        AuthorizationManager<RequestAuthorizationContext> write =
                AuthorizationManagers.allOf(profile, AuthorityAuthorizationManager.hasAuthority("SCOPE_write"));

        return (authentication, context) -> HttpMethod.GET.matches(context.getRequest().getMethod())
                ? read.authorize(authentication, context)
                : write.authorize(authentication, context);
    }
}
