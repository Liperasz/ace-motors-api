package io.github.liperasz.acemotors.audit;

import io.github.liperasz.acemotors.TestcontainersConfiguration;
import io.github.liperasz.acemotors.job.AccountAnonymizationJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Base dos testes de auditoria: a API inteira numa porta aleatória (requisições HTTP de verdade,
// inclusive em paralelo), o banco num MySQL 8.4 descartável e a configuração só do test.properties.
// Os dados não são apagados entre os testes: cada teste cria os seus (ex.: uniqueEmail)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@TestPropertySource(locations = "classpath:test.properties")
@Tag("audit")
public abstract class AuditTestBase {

    protected static final String ADMIN_EMAIL = "admin@acemotors.com";

    protected static final String SEED_PASSWORD = "senha12345";

    @LocalServerPort
    private int port;

    @Value("${app.oauth.clients[0].secret}")
    private String angularSecret;

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    protected JdbcTemplate jdbc;

    // A anonimização não roda sozinha nos testes (nem ao subir); quem testar a regra chama o AccountService
    @MockitoBean
    private AccountAnonymizationJob anonymizationJob;

    protected RestTestClient client;

    @BeforeEach
    void setUpClient() {
        // Proteção extra para execução fora do Maven (ex.: pela IDE, a partir da raiz do projeto)
        assertThat(environment.getPropertySources().stream().map(PropertySource::getName))
                .as("os testes não podem carregar o .env")
                .noneMatch(name -> name.contains(".env"));
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    // Login pela aplicação angular (escopos read e write); devolve o access token
    protected String login(String email, String password) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("username", email);
        form.add("password", password);
        Map<?, ?> body = client.post().uri("/oauth/token")
                .headers(headers -> headers.setBasicAuth("angular", angularSecret))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .expectStatus().isOk()
                .returnResult(Map.class)
                .getResponseBody();
        return (String) body.get("access_token");
    }

    // Cadastro novo só entra depois do código do e-mail (que vai para o log/e-mail simulado e não é lido pelos testes).
    // Os testes que precisam de um cliente logado confirmam o e-mail direto no banco
    protected void confirmEmail(String email) {
        jdbc.update("UPDATE person SET email_confirmed_at = NOW(6) WHERE email = ?", email);
    }

    protected static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID() + "@test.com";
    }
}
