package io.github.liperasz.acemotors.audit.access;

import org.springframework.core.io.ClassPathResource;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

// Matriz de acesso esperada (audit/access-matrix.csv), escrita a partir das regras, e a lista de
// endpoints que o código registra de fato. A cobertura compara as duas nos dois sentidos
final class AccessMatrix {

    static final String FILE = "audit/access-matrix.csv";

    private static final String APP_PACKAGE = "io.github.liperasz.acemotors.";

    // Quem pode chamar a rota, segundo o guia de integração (seção "Quem pode o quê")
    enum Audience { PUBLIC, ANY_USER, CLIENT, ADMIN }

    record Row(String method, String path, String params, Audience audience, String permission) {

        String key() {
            return key(method, path, params);
        }

        static String key(String method, String path, String params) {
            return method + " " + path + (params.isEmpty() ? "" : "?" + params);
        }
    }

    private AccessMatrix () {

    }

    static List<Row> load() {
        List<Row> rows = new ArrayList<>();
        try {
            String content = new ClassPathResource(FILE).getContentAsString(StandardCharsets.UTF_8);
            for (String line : content.split("\\R")) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] cols = line.split(";", -1);
                rows.add(new Row(cols[0].trim(), cols[1].trim(), cols[2].trim(),
                        Audience.valueOf(cols[3].trim()), cols[4].trim()));
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Matriz de acesso não encontrada: " + FILE, ex);
        }
        return rows;
    }

    // Endpoints registrados pelos controllers do projeto (o /error e o Swagger são do framework)
    static TreeSet<String> registeredEndpoints(RequestMappingHandlerMapping mapping) {
        TreeSet<String> keys = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
            if (!entry.getValue().getBeanType().getName().startsWith(APP_PACKAGE)) {
                continue;
            }
            RequestMappingInfo info = entry.getKey();
            String params = String.join("&", info.getParamsCondition().getExpressions().stream()
                    .map(Object::toString).sorted().toList());
            for (String path : info.getPathPatternsCondition().getPatternValues()) {
                info.getMethodsCondition().getMethods().forEach(method ->
                        keys.add(Row.key(method.name(), path, params)));
            }
        }
        return keys;
    }
}
