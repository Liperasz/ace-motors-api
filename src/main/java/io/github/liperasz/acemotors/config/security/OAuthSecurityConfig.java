package io.github.liperasz.acemotors.config.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.github.liperasz.acemotors.security.ApiAuthErrorHandler;
import io.github.liperasz.acemotors.security.TokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

// Segurança com OAuth 2 + JWT (aulas 03 a 06). Ativada com SECURITY_PROFILE=oauth-security (padrão).
// O login é feito em POST /oauth/token (password flow); as demais requisições mandam o token no cabeçalho
// "Authorization: Bearer <token>", que é conferido aqui (assinatura, validade, emissor e tipo)
@Profile("oauth-security")
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(OAuthClientProperties.class)
public class OAuthSecurityConfig {

    private final SecretKey key;

    public OAuthSecurityConfig (@Value("${app.jwt.secret}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);

        // HS256 exige uma chave de pelo menos 256 bits; com menos, qualquer token seria fácil de falsificar
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET precisa ter pelo menos 32 caracteres");
        }

        this.key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    public SecurityFilterChain oauthFilterChain(HttpSecurity http, ApiAuthErrorHandler errorHandler) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.POST, "/oauth/token", "/oauth/revoke").permitAll();
                    PublicRoutes.permit(auth);

                    // Escopo da aplicação que pediu o token: "read" só consulta (GET), "write" altera.
                    // As permissões do usuário são conferidas depois, no @PreAuthorize de cada endpoint
                    auth.requestMatchers(HttpMethod.GET, "/**").hasAuthority("SCOPE_read");
                    auth.anyRequest().hasAuthority("SCOPE_write");
                })
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler));

        return http.build();
    }

    // Confere o access token de cada requisição: assinatura HS256, expiração (sem tolerância), emissor e tipo
    @Bean
    @Primary
    public JwtDecoder jwtDecoder() {
        return decoderFor(TokenService.ACCESS);
    }

    // Mesmas conferências, para o refresh token do cookie (usado só no POST /oauth/token)
    @Bean
    public JwtDecoder refreshTokenDecoder() {
        return decoderFor(TokenService.REFRESH);
    }

    private JwtDecoder decoderFor(String tokenUse) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();

        OAuth2TokenValidator<Jwt> rightType = jwt -> tokenUse.equals(jwt.getClaimAsString("token_use"))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token não é do tipo " + tokenUse, null));

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator(TokenService.ISSUER),
                rightType));
        return decoder;
    }

    @Bean
    public JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    // Usado pelo POST /oauth/token para conferir e-mail e senha (AppUserDetailsService + BCrypt)
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    // Do token para o Spring: as permissões do usuário (ROLE_...) e os escopos da aplicação (SCOPE_read/write)
    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> authorities = new ArrayList<>();

            List<String> permissions = jwt.getClaimAsStringList("authorities");
            if (permissions != null) {
                permissions.forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission)));
            }

            String scope = jwt.getClaimAsString("scope");
            if (scope != null && !scope.isBlank()) {
                for (String item : scope.split(" ")) {
                    authorities.add(new SimpleGrantedAuthority("SCOPE_" + item));
                }
            }

            return authorities;
        });
        return converter;
    }
}
