package io.github.liperasz.acemotors.audit.access;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class AccessMatrixCoverageTest extends AuditTestBase {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mapping;

    @Test
    @DisplayName("Matriz de acesso: todo endpoint do código tem uma linha, e toda linha é um endpoint do código")
    void shouldCoverEveryRegisteredEndpoint() throws IOException {
        TreeSet<String> registered = AccessMatrix.registeredEndpoints(mapping);

        // Gera a lista do código em target/test-workdir/audit/ (diretório dos testes) para facilitar a manutenção do CSV
        Path generated = Path.of("audit", "registered-endpoints.txt");
        Files.createDirectories(generated.getParent());
        Files.write(generated, registered);

        List<AccessMatrix.Row> rows = AccessMatrix.load();
        Set<String> inMatrix = rows.stream().map(AccessMatrix.Row::key).collect(Collectors.toCollection(TreeSet::new));

        assertThat(rows).as("linhas repetidas na matriz").hasSameSizeAs(inMatrix);
        assertThat(registered).as("endpoints sem linha na matriz (ver %s)", generated).isSubsetOf(inMatrix);
        assertThat(inMatrix).as("linhas da matriz que não existem no código").isSubsetOf(registered);
    }

    @Test
    @DisplayName("Matriz de acesso: rota de cliente ou de administrador declara a permissão exigida")
    void shouldDeclarePermissionForRestrictedRoutes() {
        assertThat(AccessMatrix.load())
                .filteredOn(row -> row.audience() == AccessMatrix.Audience.CLIENT
                        || row.audience() == AccessMatrix.Audience.ADMIN)
                .allSatisfy(row -> assertThat(row.permission()).as(row.key()).startsWith("ROLE_"));
    }
}
