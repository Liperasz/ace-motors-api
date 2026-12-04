package io.github.liperasz.acemotors.dto.product;

import io.github.liperasz.acemotors.dto.category.CategoryResponse;
import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.entity.Product;
import io.github.liperasz.acemotors.enums.ProductStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

public record ProductResponse(
        Long id,
        String name,
        String description,
        String longDescription,
        BigDecimal price,
        List<ProductImageResponse> images,
        ProductStatus status,
        Integer stockQuantity,
        List<CategoryResponse> categories,
        List<ProductSpecResponse> specs,
        Double averageRating,
        Long reviewCount,
        Instant createdAt,
        Instant updatedAt
) {

    public static ProductResponse from(Product product, ProductRating rating) {
        List<CategoryResponse> categories = product.getCategories().stream()
                .map(CategoryResponse::from)
                .sorted(Comparator.comparing(CategoryResponse::name))
                .toList();

        List<ProductSpecResponse> specs = product.getSpecs().stream().map(ProductSpecResponse::from).toList();
        List<ProductImageResponse> images = product.getImages().stream().map(ProductImageResponse::from).toList();

        return new ProductResponse(product.getId(), product.getName(), product.getDescription(),
                product.getLongDescription(), product.getPrice(), images, product.getStatus(),
                product.getStockQuantity(), categories, specs, rating.average(), rating.count(),
                product.getCreatedAt(), product.getUpdatedAt());
    }
}
