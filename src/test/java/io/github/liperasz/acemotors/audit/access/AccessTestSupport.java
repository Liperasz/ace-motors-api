package io.github.liperasz.acemotors.audit.access;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de autorização: cria contas pela API, tira permissões direto no banco,
// faz login pela aplicação escolhida e manda requisições guardando status, corpo e cabeçalhos
abstract class AccessTestSupport extends AuditTestBase {

    protected static final String PASSWORD = "senha-forte-123";

    protected static final JsonMapper JSON = JsonMapper.builder().build();

    @Value("${app.oauth.clients[0].secret}")
    private String angularSecret;

    @Value("${OAUTH_MOBILE_SECRET}")
    private String mobileSecret;

    @Value("${JWT_SECRET}")
    private String jwtSecret;

    // Resultado de uma requisição: o corpo vem como texto para não depender do tipo da resposta
    protected record Response(int status, String body, HttpHeaders headers) {

        JsonNode json() {
            return JSON.readTree(body == null || body.isBlank() ? "null" : body);
        }
    }

    // Sessão obtida no login: access token e o refresh token do cookie
    protected record Session(String accessToken, String refreshToken) {

    }

    protected Response call(HttpMethod method, String uri, String bearer, String jsonBody) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(uri);
        if (bearer != null) {
            spec.headers(headers -> headers.setBearerAuth(bearer));
        }
        if (jsonBody != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(jsonBody);
        }
        return toResponse(spec.exchange().returnResult(String.class));
    }

    // Envio de arquivo (multipart, campo file): a rota da galeria só aceita esse formato
    protected Response upload(String uri, String bearer) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource("RIFF0000WEBPVP8 ".getBytes(StandardCharsets.US_ASCII)) {
            @Override
            public String getFilename() {
                return "image.webp";
            }
        });
        RestTestClient.RequestBodySpec spec = client.post().uri(uri).contentType(MediaType.MULTIPART_FORM_DATA);
        if (bearer != null) {
            spec.headers(headers -> headers.setBearerAuth(bearer));
        }
        return toResponse(spec.body(form).exchange().returnResult(String.class));
    }

    private static Response toResponse(EntityExchangeResult<String> result) {
        return new Response(result.getStatus().value(), result.getResponseBody(), result.getResponseHeaders());
    }

    // Login com a aplicação angular (read + write) ou mobile (só read)
    protected Response tokenRequest(boolean mobile, MultiValueMap<String, String> form, String cookie) {
        RestTestClient.RequestBodySpec spec = client.post().uri("/oauth/token")
                .headers(headers -> {
                    headers.setBasicAuth(mobile ? "mobile" : "angular", mobile ? mobileSecret : angularSecret);
                    if (cookie != null) {
                        headers.add(HttpHeaders.COOKIE, "refreshToken=" + cookie);
                    }
                })
                .contentType(MediaType.APPLICATION_FORM_URLENCODED);
        return toResponse(spec.body(form).exchange().returnResult(String.class));
    }

    protected String angularSecret() {
        return angularSecret;
    }

    protected Response passwordLogin(String email, String password, boolean mobile) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("username", email);
        form.add("password", password);
        return tokenRequest(mobile, form, null);
    }

    protected Response refresh(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        return tokenRequest(false, form, refreshToken);
    }

    protected Session session(String email, boolean mobile) {
        Response response = passwordLogin(email, PASSWORD, mobile);
        assertThat(response.status()).as("login de %s: %s", email, response.body()).isEqualTo(200);
        return new Session(response.json().get("access_token").asString(), refreshCookie(response));
    }

    protected Session session(String email) {
        return session(email, false);
    }

    protected static String refreshCookie(Response response) {
        List<String> cookies = response.headers().getOrEmpty(HttpHeaders.SET_COOKIE);
        return cookies.stream()
                .filter(cookie -> cookie.startsWith("refreshToken=") && !cookie.startsWith("refreshToken=;"))
                .map(cookie -> cookie.substring("refreshToken=".length(), cookie.indexOf(';')))
                .findFirst().orElse(null);
    }

    // Cadastro público de cliente; devolve o e-mail
    protected String registerClient(String prefix) {
        String email = uniqueEmail(prefix);
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente " + prefix + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(response.status()).as("cadastro: %s", response.body()).isEqualTo(201);
        confirmEmail(email);
        return email;
    }

    // Administrador novo, criado pelo administrador do seed; devolve o e-mail
    protected String createAdministrator(String prefix) {
        String email = uniqueEmail(prefix);
        String seedAdmin = login(ADMIN_EMAIL, SEED_PASSWORD);
        Response response = call(HttpMethod.POST, "/administrators", seedAdmin,
                "{\"name\":\"Admin " + prefix + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(response.status()).as("criação de administrador: %s", response.body()).isEqualTo(201);
        return email;
    }

    // R-02: só o super administrador gerencia administradores (o token ganha ROLE_SUPER_ADMINISTRATOR no login)
    protected String createSuperAdministrator(String prefix) {
        String email = createAdministrator(prefix);
        jdbc.update("UPDATE administrator SET super_admin = 1 WHERE id = ?", personId(email));
        return email;
    }

    protected long personId(String email) {
        return jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
    }

    protected void removeAllPermissions(String email) {
        jdbc.update("DELETE FROM person_permission WHERE person_id = ?", personId(email));
    }

    protected void removePermission(String email, String permission) {
        int removed = jdbc.update("""
                DELETE pp FROM person_permission pp
                JOIN permission p ON p.id = pp.permission_id
                WHERE pp.person_id = ? AND p.description = ?""", personId(email), permission);
        assertThat(removed).as("a conta %s tinha a permissão %s", email, permission).isEqualTo(1);
    }

    // Reassina as claims de um token de verdade com o segredo de teste, mudando só a validade.
    // O teste de controle prova que a assinatura feita aqui é aceita pela API
    protected String resign(String accessToken, Instant issuedAt, Instant expiresAt) {
        try {
            JWTClaimsSet original = SignedJWT.parse(accessToken).getJWTClaimsSet();
            JWTClaimsSet claims = new JWTClaimsSet.Builder(original)
                    .issueTime(Date.from(issuedAt))
                    .expirationTime(Date.from(expiresAt))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Não foi possível reassinar o token", ex);
        }
    }

    protected String expired(String accessToken) {
        Instant now = Instant.now();
        return resign(accessToken, now.minusSeconds(20 * 60), now.minusSeconds(5 * 60));
    }

    // 401/403 seguem o formato de erro da API: lista de {userMessage, developerMessage}
    protected static void assertApiError(Response response) {
        JsonNode json = response.json();
        assertThat(json.isArray() && !json.isEmpty())
                .as("corpo do erro %d deveria ser a lista padrão, veio: %s", response.status(), response.body())
                .isTrue();
        assertThat(json.get(0).has("userMessage")).as("userMessage no erro: %s", response.body()).isTrue();
    }
}
