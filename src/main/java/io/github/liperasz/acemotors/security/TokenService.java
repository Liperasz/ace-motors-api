package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.config.security.OAuthClientProperties;
import io.github.liperasz.acemotors.entity.RefreshToken;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.repository.RefreshTokenRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Gera, renova e revoga os tokens JWT (HS256).
// Access token: curto (15 min), vai no cabeçalho Authorization. Refresh token: longo (24 h), fica só no cookie
// HttpOnly e serve apenas para pedir um novo access token. Cada refresh token vale uma vez só (rotação)
@Profile("oauth-security")
@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);

    // Janela em que o mesmo refresh token pode ser reapresentado (abas renovando ao mesmo tempo)
    private static final Duration ROTATION_TOLERANCE = Duration.ofSeconds(10);

    // Quem emitiu o token (claim "iss"): o decoder recusa token de outro emissor
    public static final String ISSUER = "ace-motors-api";

    // Tipo do token (claim "token_use"): impede usar um no lugar do outro
    public static final String ACCESS = "access";

    public static final String REFRESH = "refresh";

    private final JwtEncoder jwtEncoder;

    private final JwtDecoder refreshTokenDecoder;

    private final RefreshTokenRepository refreshTokenRepository;

    private final PersonRepository personRepository;

    private final AppUserDetailsService userDetailsService;

    private final long accessTokenMinutes;

    private final long refreshTokenHours;

    public TokenService (JwtEncoder jwtEncoder, @Qualifier("refreshTokenDecoder") JwtDecoder refreshTokenDecoder,
                         RefreshTokenRepository refreshTokenRepository, PersonRepository personRepository,
                         AppUserDetailsService userDetailsService,
                         @Value("${app.jwt.expiration-minutes}") long accessTokenMinutes,
                         @Value("${app.jwt.refresh-expiration-hours}") long refreshTokenHours) {
        this.jwtEncoder = jwtEncoder;
        this.refreshTokenDecoder = refreshTokenDecoder;
        this.refreshTokenRepository = refreshTokenRepository;
        this.personRepository = personRepository;
        this.userDetailsService = userDetailsService;
        this.accessTokenMinutes = accessTokenMinutes;
        this.refreshTokenHours = refreshTokenHours;
    }

    // Par de tokens devolvido pelo login e pela renovação
    public record IssuedTokens(String accessToken, long accessExpiresInSeconds, String scope,
                               String refreshToken, long refreshExpiresInSeconds) {
    }

    // Login aceito: gera o access token e um refresh token novo (registrado no banco pelo jti)
    @Transactional
    public IssuedTokens issue(OAuthClientProperties.Client client, AppUser user) {
        Instant now = Instant.now();
        long accessSeconds = accessTokenMinutes * 60;
        long refreshSeconds = refreshTokenHours * 3600;
        String scope = String.join(" ", client.scopes());

        List<String> authorities = user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .sorted()
                .toList();

        JwtClaimsSet access = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .id(UUID.randomUUID().toString())
                .subject(user.getUsername())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(accessSeconds))
                .claim("person_id", user.getPersonId())
                .claim("name", user.getName())
                .claim("user_type", user.isAdministrator() ? "ADMINISTRATOR" : "CLIENT")
                .claim("authorities", authorities)
                .claim("scope", scope)
                .claim("client_id", client.id())
                .claim("token_use", ACCESS)
                .build();

        // O refresh token não leva permissões: elas são lidas de novo do banco a cada renovação
        String refreshJti = UUID.randomUUID().toString();
        Instant refreshExpiresAt = now.plusSeconds(refreshSeconds);
        JwtClaimsSet refresh = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .id(refreshJti)
                .subject(user.getUsername())
                .issuedAt(now)
                .expiresAt(refreshExpiresAt)
                .claim("person_id", user.getPersonId())
                .claim("client_id", client.id())
                .claim("token_use", REFRESH)
                .build();

        RefreshToken stored = new RefreshToken();
        stored.setJti(refreshJti);
        stored.setPerson(personRepository.getReferenceById(user.getPersonId()));
        stored.setClientId(client.id());
        stored.setExpiresAt(refreshExpiresAt);
        refreshTokenRepository.save(stored);

        return new IssuedTokens(sign(access), accessSeconds, scope, sign(refresh), refreshSeconds);
    }

    // Renovação (grant_type=refresh_token): o refresh token usado é trocado e um par novo é emitido.
    // Várias abas renovando ao mesmo tempo apresentam o mesmo token: se ele foi trocado há no máximo
    // ROTATION_TOLERANCE, a renovação é aceita. Fora disso (ou se o token foi revogado por logout, troca de senha...),
    // alguém copiou o cookie: todas as sessões da pessoa são encerradas.
    // noRollbackFor: essa revogação precisa ser gravada mesmo com a requisição recusada
    @Transactional(noRollbackFor = BusinessException.class)
    public IssuedTokens refresh(OAuthClientProperties.Client client, String refreshToken) {
        Jwt jwt = decodeRefresh(refreshToken);

        if (!client.id().equals(jwt.getClaimAsString("client_id"))) {
            throw invalidRefresh("O refresh token pertence a outra aplicação");
        }

        // A troca é a primeira operação no banco: a leitura abaixo já vê o resultado de uma renovação concorrente
        Instant now = Instant.now();
        boolean rotated = refreshTokenRepository.rotate(jwt.getId(), now) == 1;

        RefreshToken stored = refreshTokenRepository.findByJti(jwt.getId())
                .orElseThrow(() -> invalidRefresh("Refresh token não registrado"));
        Long personId = stored.getPerson().getId();

        boolean tolerated = !rotated && stored.getRotatedAt() != null
                && stored.getRotatedAt().plus(ROTATION_TOLERANCE).isAfter(now);
        if (!rotated && !tolerated) {
            refreshTokenRepository.revokeAllActive(personId, now);
            log.warn("Refresh token reutilizado: todas as sessões da pessoa {} foram encerradas", personId);
            throw invalidRefresh("Refresh token já usado ou revogado: todas as sessões foram encerradas");
        }

        // Carrega a pessoa de novo: permissões atualizadas e a garantia de que ela ainda existe
        AppUser user;
        try {
            user = userDetailsService.loadUserById(personId);
        } catch (UsernameNotFoundException ex) {
            throw invalidRefresh(ex.getMessage());
        }

        // Conta bloqueada ou encerrada depois do login: a sessão termina aqui
        if (!user.isAccountNonLocked() || !user.isEnabled()) {
            refreshTokenRepository.revokeAllActive(personId, Instant.now());
            throw invalidRefresh("Conta bloqueada ou encerrada");
        }

        return issue(client, user);
    }

    // Logout: revoga o refresh token do cookie. Token inválido ou já revogado não é erro (já não vale nada)
    @Transactional
    public void revoke(String refreshToken) {
        try {
            Jwt jwt = refreshTokenDecoder.decode(refreshToken);
            refreshTokenRepository.findByJti(jwt.getId())
                    .filter(stored -> stored.getRevokedAt() == null)
                    .ifPresent(stored -> stored.setRevokedAt(Instant.now()));
        } catch (JwtException ex) {
            // nada a revogar
        }
    }

    private Jwt decodeRefresh(String refreshToken) {
        try {
            return refreshTokenDecoder.decode(refreshToken);
        } catch (JwtException ex) {
            throw invalidRefresh(ex.getMessage());
        }
    }

    private BusinessException invalidRefresh(String developerMessage) {
        return new BusinessException("auth.invalid-refresh-token", developerMessage);
    }

    private String sign(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
