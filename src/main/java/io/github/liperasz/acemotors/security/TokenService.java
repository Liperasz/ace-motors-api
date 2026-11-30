package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.config.security.OAuthClientProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Gera e assina os tokens JWT (HS256)
@Profile("oauth-security")
@Service
public class TokenService {

    // Quem emitiu o token (claim "iss"): o decoder recusa token de outro emissor
    public static final String ISSUER = "ace-motors-api";

    // Tipo do token (claim "token_use"): impede usar um refresh token no lugar do access token
    public static final String ACCESS = "access";

    private final JwtEncoder jwtEncoder;

    private final long accessTokenMinutes;

    public TokenService (JwtEncoder jwtEncoder, @Value("${app.jwt.expiration-minutes}") long accessTokenMinutes) {
        this.jwtEncoder = jwtEncoder;
        this.accessTokenMinutes = accessTokenMinutes;
    }

    // Resposta do POST /oauth/token
    public record IssuedToken(String value, long expiresInSeconds, String scope) {
    }

    // Access token: diz quem é o usuário, o que ele pode fazer e o que a aplicação pode fazer
    public IssuedToken issueAccessToken(OAuthClientProperties.Client client, AppUser user) {
        Instant now = Instant.now();
        long seconds = accessTokenMinutes * 60;
        String scope = String.join(" ", client.scopes());

        List<String> authorities = user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .sorted()
                .toList();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .id(UUID.randomUUID().toString())
                .subject(user.getUsername())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(seconds))
                .claim("person_id", user.getPersonId())
                .claim("name", user.getName())
                .claim("user_type", user.isAdministrator() ? "ADMINISTRATOR" : "CLIENT")
                .claim("authorities", authorities)
                .claim("scope", scope)
                .claim("client_id", client.id())
                .claim("token_use", ACCESS)
                .build();

        return new IssuedToken(sign(claims), seconds, scope);
    }

    private String sign(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
