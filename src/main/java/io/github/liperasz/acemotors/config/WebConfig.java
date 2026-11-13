package io.github.liperasz.acemotors.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

// Configurações da camada web: arquivos estáticos de /uploads e liberação do frontend (CORS)
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final String uploadDir;

    private final String[] allowedOrigins;

    public WebConfig (@Value("${app.upload-dir}") String uploadDir,
                      @Value("${app.cors.allowed-origins}") String[] allowedOrigins) {
        this.uploadDir = uploadDir;
        this.allowedOrigins = allowedOrigins;
    }

    // Expõe a pasta de uploads como arquivos estáticos: GET /uploads/products/xxx.webp
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // A pasta precisa terminar com "/" para o Spring tratá-la como diretório
        String location = Path.of(uploadDir).toAbsolutePath().toUri().toString();
        if (!location.endsWith("/")) {
            location += "/";
        }

        registry.addResourceHandler("/uploads/**").addResourceLocations(location);
    }

    // O frontend roda em outra origem (ex: localhost:4200); sem isto o navegador bloqueia as chamadas.
    // O Location precisa ser exposto para o frontend conseguir ler a URL do recurso criado
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "DELETE")
                .exposedHeaders("Location");
    }
}
