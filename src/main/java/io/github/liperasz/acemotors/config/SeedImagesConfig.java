package io.github.liperasz.acemotors.config;

import io.github.liperasz.acemotors.repository.ProductImageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

// Imagens dos dados de exemplo (V22): os arquivos vêm dentro da aplicação, em seed/products, mas a API serve e
// apaga imagens da pasta de uploads. Na subida, copia para lá as que o banco ainda usa e que faltam no disco
// (banco novo, volume do Docker vazio). Imagem removida pelo administrador some do banco e não volta
@Component
public class SeedImagesConfig implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedImagesConfig.class);

    private final ProductImageRepository productImageRepository;

    private final Path productsDir;

    public SeedImagesConfig (ProductImageRepository productImageRepository,
                             @Value("${app.upload-dir}") String uploadDir) {
        this.productImageRepository = productImageRepository;
        this.productsDir = Path.of(uploadDir).toAbsolutePath().resolve("products");
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Resource[] images = new PathMatchingResourcePatternResolver().getResources("classpath:seed/products/*.webp");

        int copied = 0;
        for (Resource image : images) {
            String fileName = image.getFilename();
            Path target = productsDir.resolve(fileName);

            if (Files.exists(target) || !productImageRepository.existsByUrl("/uploads/products/" + fileName)) {
                continue;
            }

            Files.createDirectories(productsDir);
            try (InputStream in = image.getInputStream()) {
                Files.copy(in, target);
            }
            copied++;
        }

        if (copied > 0) {
            log.info("Imagens de exemplo copiadas para a pasta de uploads: {}", copied);
        }
    }
}
