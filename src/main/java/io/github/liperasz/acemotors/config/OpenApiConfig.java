package io.github.liperasz.acemotors.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Set;

// Contrato da API (OpenAPI 3), gerado a partir dos controllers e publicado em /swagger-ui.html e /v3/api-docs.
// Aqui ficam as informações gerais, como fazer login pelo botão "Authorize" e as respostas de erro padrão
@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearer";

    private static final String OAUTH = "oauth2";

    private static final String API_ERROR = "#/components/schemas/ApiError";

    // Rotas públicas (mesmas do RouteRules): no Swagger aparecem sem o cadeado
    private static final Set<String> PUBLIC_POSTS = Set.of(
            "/oauth/token", "/oauth/revoke", "/auth/register", "/auth/password-recovery", "/auth/password-reset",
            "/auth/email-confirmation", "/auth/email-confirmation/resend");

    @Bean
    public OpenAPI apiInfo() {
        return new OpenAPI()
                .info(new Info()
                        .title("Ace Motors API")
                        .version("1.0")
                        .description("""
                                API REST do e-commerce Ace Motors.

                                **Login:** clique em *Authorize* e use o fluxo `oauth2` (password) com o e-mail e a senha \
                                (ex: `ana@email.com` / `senha12345` ou `admin@acemotors.com` / `senha12345`), client_id \
                                `angular` e o segredo da aplicação; ou cole um access token em `bearer`.

                                **Erros:** sempre uma lista `[{"userMessage", "developerMessage"}]`. \
                                **Paginação:** `?page=&size=&sort=campo,asc` e a resposta traz `content` e `page`."""))
                .components(new Components()
                        .addSecuritySchemes(BEARER, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Access token devolvido pelo POST /oauth/token (vale 15 minutos)"))
                        .addSecuritySchemes(OAUTH, new SecurityScheme()
                                .type(SecurityScheme.Type.OAUTH2)
                                .description("Login pelo próprio Swagger: client_id angular (read + write) ou mobile (read)")
                                .flows(new OAuthFlows().password(new OAuthFlow()
                                        .tokenUrl("/oauth/token")
                                        .scopes(new Scopes()
                                                .addString("read", "Consultar (GET)")
                                                .addString("write", "Criar, alterar e excluir")))))
                        .addSchemas("ApiError", new ObjectSchema()
                                .description("Erro no formato padrão da API")
                                .addProperty("code", new StringSchema()
                                        .description("Código estável do erro (ex: auth.email-not-confirmed)"))
                                .addProperty("userMessage", new StringSchema().description("Mensagem para o usuário"))
                                .addProperty("developerMessage", new StringSchema().description("Detalhe técnico"))))
                .security(List.of(
                        new SecurityRequirement().addList(BEARER),
                        new SecurityRequirement().addList(OAUTH, List.of("read", "write"))));
    }

    // Ajusta cada operação: rota pública fica sem cadeado; as demais ganham 401 e 403; e todas documentam
    // os erros padrão (400 e, quando há id na URL, 404) no formato ApiError
    @Bean
    public OpenApiCustomizer standardResponses() {
        return openApi -> openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
            boolean isPublic = isPublic(path, method);
            ApiResponses responses = operation.getResponses();
            if (isPublic) {
                operation.setSecurity(List.of());
            }
            if (path.equals("/oauth/token")) {
                responses.putIfAbsent("401", error("Aplicação (client_id e segredo no Basic) não autorizada"));
            }

            responses.putIfAbsent("400", error("Requisição inválida ou regra de negócio não atendida"));
            if (!isPublic) {
                responses.putIfAbsent("401", error("Sem login, ou token inválido ou vencido"));
                responses.putIfAbsent("403", error("Sem permissão para esta operação"));
            }
            if (path.contains("{")) {
                responses.putIfAbsent("404", error("Recurso não encontrado (ou de outro cliente)"));
            }
        }));
    }

    private static boolean isPublic(String path, PathItem.HttpMethod method) {
        if (method == PathItem.HttpMethod.POST) {
            return PUBLIC_POSTS.contains(path);
        }
        if (method != PathItem.HttpMethod.GET) {
            return false;
        }
        boolean catalog = (path.startsWith("/products") || path.startsWith("/categories"))
                && !path.endsWith("/status-history");
        return catalog || path.equals("/reviews/{id}");
    }

    private static ApiResponse error(String description) {
        Schema<?> list = new ArraySchema().items(new Schema<>().$ref(API_ERROR));
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json", new MediaType().schema(list)));
    }
}
