package io.github.liperasz.acemotors.audit.environment;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// O navegador só deixa o JavaScript ler os cabeçalhos que o CORS expõe: o frontend precisa do Location (recurso
// criado), do Retry-After (contagem regressiva do login travado) e do Content-Disposition (nome do PDF baixado)
@Tag("audit")
class CorsExposedHeadersTest extends AuditTestBase {

    private static final String FRONTEND_ORIGIN = "http://localhost:4200";

    @Test
    @DisplayName("CORS: a origem do frontend lê Location, Retry-After e Content-Disposition")
    void shouldExposeHeadersToFrontend() {
        String exposed = client.get().uri("/categories")
                .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                .exchange()
                .returnResult(String.class)
                .getResponseHeaders()
                .getFirst(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS);

        assertThat(exposed).as("Access-Control-Expose-Headers").isNotNull();
        List<String> headers = Arrays.stream(exposed.split(",")).map(String::trim).toList();
        assertThat(headers).contains(HttpHeaders.LOCATION, HttpHeaders.RETRY_AFTER, HttpHeaders.CONTENT_DISPOSITION);
    }
}
