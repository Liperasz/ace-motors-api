package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.ProductImage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductImageRepository extends JpaRepository<ProductImage, Long> {

    boolean existsByUrl(String url);
}
