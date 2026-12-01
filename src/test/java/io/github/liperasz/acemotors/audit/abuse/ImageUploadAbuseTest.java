package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.mysql.MySQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

// Upload da imagem do produto (README/Swagger): só WebP, conferido pelos bytes RIFF....WEBP; até 5 MB
// (acima → 413); salvo como uploads/products/<uuid>.webp; o banco guarda só a URL.
// R-23: se a transação falhar, o produto continua apontando para uma imagem que existe e nada fica órfão
class ImageUploadAbuseTest extends AbuseTestSupport {

    private static final int FIVE_MB = 5 * 1024 * 1024;

    private static final Path PRODUCTS_DIR = Path.of(UPLOAD_DIR, "products");

    private static final String UUID_WEBP = "/uploads/products/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.webp";

    @Autowired
    private MySQLContainer mysql;

    @Test
    @DisplayName("Upload: PNG com nome .webp e Content-Type image/webp é recusado e nada é salvo")
    void shouldRejectImage_whenBytesAreNotWebp() {
        String admin = adminToken();
        long productId = newProduct(admin);
        List<Path> before = storedFiles();
        byte[] png = pngBytes();

        Response response = upload(admin, productId, png, "carro.webp");

        assertError(response, 400, "image.invalid");
        assertThat(imageUrl(productId)).as("URL no banco").isNull();
        assertThat(storedFiles()).as("arquivos na pasta").containsExactlyInAnyOrderElementsOf(before);
    }

    @Test
    @DisplayName("Upload: imagem com exatamente 5 MB é aceita (o limite é inclusivo)")
    void shouldAcceptImage_whenExactlyAtLimit() {
        String admin = adminToken();
        long productId = newProduct(admin);

        Response response = upload(admin, productId, webpBytes(FIVE_MB), "limite.webp");

        assertThat(response.status()).as("status; corpo: %s", response.body()).isEqualTo(200);
        String url = imageUrl(productId);
        assertThat(url).matches(UUID_WEBP);
        assertThat(fileOf(url)).as("arquivo salvo com o tamanho enviado").hasSize(FIVE_MB);
    }

    @Test
    @DisplayName("Upload: imagem com 5 MB + 1 byte é recusada (413) e nada é salvo")
    void shouldRejectImage_whenOneByteOverLimit() {
        String admin = adminToken();
        long productId = newProduct(admin);
        List<Path> before = storedFiles();

        Response response = upload(admin, productId, webpBytes(FIVE_MB + 1), "grande.webp");

        assertThat(response.status()).as("status; corpo: %s", response.body()).isEqualTo(413);
        assertThat(imageUrl(productId)).as("URL no banco").isNull();
        assertThat(storedFiles()).as("arquivos na pasta").containsExactlyInAnyOrderElementsOf(before);
    }

    @Test
    @DisplayName("Upload: nome de arquivo com ../ é ignorado; o arquivo vai para products/<uuid>.webp")
    void shouldIgnoreClientFileName_whenItHasPathTraversal() {
        String admin = adminToken();
        long productId = newProduct(admin);
        String evil = "evil-" + productId + ".webp";

        for (String name : List.of("../../" + evil, "..\\..\\" + evil, "/tmp/" + evil)) {
            Response response = upload(admin, productId, webpBytes(1024), name);

            assertThat(response.status()).as("upload com nome %s; corpo: %s", name, response.body()).isEqualTo(200);
            assertThat(imageUrl(productId)).as("URL gravada para o nome %s", name).matches(UUID_WEBP);
        }
        try (Stream<Path> files = Files.walk(Path.of("target"))) {
            assertThat(files.filter(path -> path.getFileName().toString().equals(evil)))
                    .as("nenhum arquivo com o nome enviado pelo cliente").isEmpty();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        assertThat(Path.of("/tmp", evil)).doesNotExist();
    }

    @Test
    @DisplayName("R-23: se a gravação no banco falhar, a imagem antiga continua existindo e a nova não fica órfã")
    void shouldKeepOldImageAndLeaveNoOrphan_whenTransactionFails() throws SQLException {
        String admin = adminToken();
        long productId = newProduct(admin);
        assertThat(upload(admin, productId, webpBytes(2048), "antiga.webp").status()).isEqualTo(200);
        String oldUrl = imageUrl(productId);
        List<Path> before = storedFiles();

        String trigger = "audit_fail_product_" + productId;
        // Falha forçada só para este produto: qualquer UPDATE da linha é recusado pelo banco
        rootSql("CREATE TRIGGER " + trigger + " BEFORE UPDATE ON product FOR EACH ROW BEGIN "
                + "IF NEW.id = " + productId + " THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced'; END IF; END");
        Response response;
        try {
            response = upload(admin, productId, webpBytes(4096), "nova.webp");
        } finally {
            rootSql("DROP TRIGGER IF EXISTS " + trigger);
        }

        assertThat(response.status()).as("a troca deveria falhar; corpo: %s", response.body()).isNotEqualTo(200);
        assertThat(imageUrl(productId)).as("URL no banco").isEqualTo(oldUrl);
        // As duas metades da regra são conferidas e relatadas juntas
        assertSoftly(soft -> {
            soft.assertThat(fileOf(oldUrl)).as("a imagem antiga ainda existe").exists();
            soft.assertThat(storedFiles()).as("arquivos na pasta (nenhum órfão novo)")
                    .containsExactlyInAnyOrderElementsOf(before.stream().filter(Files::exists).toList());
        });
    }

    // Apoio

    private long newProduct(String admin) {
        Response response = call(HttpMethod.POST, "/products", admin,
                "{\"name\":\"Produto upload\",\"price\":1000.00,\"categoryIds\":[1]}");
        assertThat(response.status()).as("produto: %s", response.body()).isEqualTo(201);
        return response.id();
    }

    private Response upload(String admin, long productId, byte[] bytes, String fileName) {
        HttpHeaders partHeaders = new HttpHeaders();
        partHeaders.setContentType(MediaType.parseMediaType("image/webp"));
        partHeaders.setContentDispositionFormData("file", fileName);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new HttpEntity<>(bytes, partHeaders));
        return toResponse(client.post().uri("/products/" + productId + "/image")
                .headers(headers -> headers.setBearerAuth(admin))
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .exchange()
                .returnResult(String.class));
    }

    private String imageUrl(long productId) {
        return jdbc.queryForObject("SELECT image_url FROM product WHERE id = ?", String.class, productId);
    }

    private static Path fileOf(String url) {
        return PRODUCTS_DIR.resolve(url.substring(url.lastIndexOf('/') + 1));
    }

    private static List<Path> storedFiles() {
        if (!Files.isDirectory(PRODUCTS_DIR)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(PRODUCTS_DIR)) {
            return files.toList();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    // Cabeçalho RIFF <tamanho> WEBP seguido de zeros até o tamanho pedido
    private static byte[] webpBytes(int size) {
        byte[] bytes = new byte[size];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 4);
        int riffSize = size - 8;
        bytes[4] = (byte) riffSize;
        bytes[5] = (byte) (riffSize >>> 8);
        bytes[6] = (byte) (riffSize >>> 16);
        bytes[7] = (byte) (riffSize >>> 24);
        System.arraycopy("WEBPVP8 ".getBytes(StandardCharsets.US_ASCII), 0, bytes, 8, 8);
        return bytes;
    }

    private static byte[] pngBytes() {
        byte[] bytes = new byte[256];
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
        System.arraycopy(signature, 0, bytes, 0, signature.length);
        return bytes;
    }

    // Gatilhos exigem privilégio que o usuário da aplicação não tem: usa o root do container descartável
    private void rootSql(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
