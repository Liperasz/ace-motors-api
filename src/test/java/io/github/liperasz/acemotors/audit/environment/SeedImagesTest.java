package io.github.liperasz.acemotors.audit.environment;

import io.github.liperasz.acemotors.audit.AuditTestBase;
import io.github.liperasz.acemotors.config.SeedImagesConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Galerias dos dados de exemplo (V22): os arquivos vêm dentro da aplicação e são copiados para a pasta de uploads
// na subida, então um banco novo ou um volume vazio já mostram as imagens
@Tag("audit")
class SeedImagesTest extends AuditTestBase {

    @Autowired
    private SeedImagesConfig seedImagesConfig;

    @Value("${app.upload-dir}")
    private String uploadDir;

    @Test
    @DisplayName("Imagens de exemplo: toda URL da galeria dos produtos 1 a 9 é servida como WebP")
    void shouldServeEverySeedImage() {
        List<String> urls = jdbc.queryForList(
                "SELECT url FROM product_image WHERE url LIKE '/uploads/products/ace-%'", String.class);

        assertThat(urls).as("4 imagens em cada um dos 9 produtos").hasSize(36);
        for (String url : urls) {
            byte[] body = client.get().uri(url).exchange()
                    .expectStatus().isOk()
                    .returnResult(byte[].class)
                    .getResponseBody();
            assertThat(new String(body, 0, 4, StandardCharsets.US_ASCII)).as("cabeçalho de %s", url).isEqualTo("RIFF");
            assertThat(new String(body, 8, 4, StandardCharsets.US_ASCII)).as("formato de %s", url).isEqualTo("WEBP");
        }
    }

    @Test
    @DisplayName("Imagens de exemplo: a capa do produto é a foto de frente, e a galeria vem em ordem")
    void shouldUseFrontViewAsCover() {
        Map<?, ?> product = client.get().uri("/products/1").exchange()
                .expectStatus().isOk()
                .returnResult(Map.class)
                .getResponseBody();

        List<?> images = (List<?>) product.get("images");
        assertThat(images).hasSize(4);
        assertThat(((Map<?, ?>) images.get(0)).get("url")).isEqualTo("/uploads/products/ace-voltage-r-front.webp");
        assertThat(((Map<?, ?>) images.get(3)).get("altText")).isEqualTo("Ace Voltage R: interior");
    }

    @Test
    @DisplayName("Imagens de exemplo: arquivo que sumiu do disco volta na subida seguinte")
    void shouldRestoreMissingFile_onStartup() throws Exception {
        Path file = Path.of(uploadDir, "products", "ace-razor-v4-on.webp").toAbsolutePath();
        Files.deleteIfExists(file);

        seedImagesConfig.run(null);

        assertThat(file).exists();
        assertThat(Files.size(file)).isPositive();
    }
}
