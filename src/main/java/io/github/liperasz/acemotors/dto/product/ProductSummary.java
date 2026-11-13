package io.github.liperasz.acemotors.dto.product;

import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.entity.Product;
import io.github.liperasz.acemotors.enums.ProductStatus;

import java.math.BigDecimal;

// Versão resumida do produto, para a listagem do catálogo (GET /products?summary) e para os favoritos
public record ProductSummary(Long id, String name, BigDecimal price, String imageUrl, ProductStatus status,
                             Double averageRating, Long reviewCount) {

    // Usado pela consulta do catálogo (builder.construct), que traz só as colunas do produto.
    // A avaliação é preenchida depois, com withRating
    public ProductSummary(Long id, String name, BigDecimal price, String imageUrl, ProductStatus status) {
        this(id, name, price, imageUrl, status, null, 0L);
    }

    public static ProductSummary from(Product product, ProductRating rating) {
        return new ProductSummary(product.getId(), product.getName(), product.getPrice(), product.getImageUrl(),
                product.getStatus(), rating.average(), rating.count());
    }

    public ProductSummary withRating(ProductRating rating) {
        return new ProductSummary(id, name, price, imageUrl, status, rating.average(), rating.count());
    }
}
