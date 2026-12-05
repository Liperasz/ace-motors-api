package io.github.liperasz.acemotors.audit.abuse;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

// Apoio dos testes de abuso e limites. O contexto roda como a entrega exige (R-17):
// FORWARD_HEADERS_STRATEGY=native, isto é, a API confia no X-Forwarded-For vindo do proxy local.
// As imagens vão para uma pasta própria em target/, longe da pasta uploads/ do projeto
@TestPropertySource(properties = {
        "server.forward-headers-strategy=native",
        "app.upload-dir=" + AbuseTestSupport.UPLOAD_DIR
})
@Tag("abuse")
abstract class AbuseTestSupport extends AuditTestBase {

    static final String UPLOAD_DIR = "target/audit-abuse-uploads";

    protected static final String PASSWORD = "senha-forte-123";

    // Limites documentados (README / application.properties)
    protected static final int LOGIN_MAX_FAILURES = 5;

    protected static final int RECOVERY_MAX_PER_HOUR = 5;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Properties MESSAGES = loadMessages();

    @Value("${app.oauth.clients[0].secret}")
    private String angularSecret;

    protected record Response(int status, String body, HttpHeaders headers) {

        JsonNode json() {
            return JSON.readTree(body == null || body.isBlank() ? "null" : body);
        }

        long id() {
            return json().get("id").asLong();
        }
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

    protected static Response toResponse(EntityExchangeResult<String> result) {
        return new Response(result.getStatus().value(), result.getResponseBody(), result.getResponseHeaders());
    }

    // Tentativa de login sem exigir sucesso; extraHeaders permite simular o IP enviado pelo proxy
    protected Response tryLogin(String username, String password, Consumer<HttpHeaders> extraHeaders) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("username", username);
        form.add("password", password);
        return toResponse(client.post().uri("/oauth/token")
                .headers(headers -> {
                    headers.setBasicAuth("angular", angularSecret);
                    extraHeaders.accept(headers);
                })
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .returnResult(String.class));
    }

    protected Response tryLogin(String username, String password) {
        return tryLogin(username, password, headers -> { });
    }

    protected static Consumer<HttpHeaders> fromIp(String ip) {
        return headers -> headers.set("X-Forwarded-For", ip);
    }

    // Cliente novo pelo cadastro público; devolve o e-mail (em minúsculas, como a API grava)
    protected String newClient(String prefix) {
        String email = uniqueEmail(prefix);
        Response response = call(HttpMethod.POST, "/auth/register", null,
                "{\"name\":\"Cliente " + prefix + "\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(response.status()).as("cadastro: %s", response.body()).isEqualTo(201);
        confirmEmail(email);
        return email;
    }

    protected long personId(String email) {
        return jdbc.queryForObject("SELECT id FROM person WHERE email = ?", Long.class, email);
    }

    protected String adminToken() {
        return login(ADMIN_EMAIL, SEED_PASSWORD);
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    // Erro no formato padrão da API, com a mensagem de uma das chaves aceitas
    protected static void assertError(Response response, int status, String... keys) {
        assertThat(response.status()).as("status HTTP; corpo: %s", response.body()).isEqualTo(status);
        if (keys.length == 0) {
            return;
        }
        JsonNode json = response.json();
        assertThat(json.isArray() && !json.isEmpty())
                .as("corpo do erro deveria ser a lista padrão, veio: %s", response.body()).isTrue();
        assertThat(json.get(0).get("userMessage").asString())
                .as("mensagem do erro (chaves aceitas: %s)", List.of(keys))
                .isIn(List.of(keys).stream().map(AbuseTestSupport::message).toList());
    }

    protected static String message(String key) {
        String text = MESSAGES.getProperty(key);
        assertThat(text).as("chave %s no messages.properties", key).isNotNull();
        return text;
    }

    private static Properties loadMessages() {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                AbuseTestSupport.class.getResourceAsStream("/messages.properties"), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return properties;
    }
}
