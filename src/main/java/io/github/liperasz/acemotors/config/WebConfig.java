package io.github.liperasz.acemotors.config;

import io.github.liperasz.acemotors.config.security.PermissionCheckInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

// Configurações da camada web: arquivos estáticos de /uploads, a conferência de permissão antes da leitura do
// corpo (PermissionCheckInterceptor) e a ordem estável da paginação (StablePageableResolver). O CORS fica em config/security/CorsConfig
// Precedência máxima: o resolvedor de paginação daqui precisa vir antes do padrão do Spring Data
@Order(Ordered.HIGHEST_PRECEDENCE)
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final String uploadDir;

    private final PageableHandlerMethodArgumentResolver pageableResolver;

    public WebConfig (@Value("${app.upload-dir}") String uploadDir,
                      PageableHandlerMethodArgumentResolver pageableResolver) {
        this.uploadDir = uploadDir;
        this.pageableResolver = pageableResolver;
    }

    // Embrulha o resolvedor de Pageable do Spring Data (mesmos limites de page/size) para garantir ordem total
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new StablePageableResolver(pageableResolver));
    }

    // Expõe a pasta de uploads como arquivos estáticos: GET /uploads/products/xxx.webp
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // A pasta precisa terminar com "/" para o Spring tratá-la como diretório
        String location = Path.of(uploadDir).toAbsolutePath().toUri().toString();
        if (!location.endsWith("/")) {
            location += "/";
        }

        // Cache HTTP: o navegador guarda a imagem por 30 dias e não baixa de novo a cada página.
        // É seguro porque cada imagem nova ganha um nome novo (UUID): trocar a foto muda a URL no produto
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(location)
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic());
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionCheckInterceptor());
    }
}
