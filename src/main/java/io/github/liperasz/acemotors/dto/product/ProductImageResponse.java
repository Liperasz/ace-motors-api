package io.github.liperasz.acemotors.dto.product;

import io.github.liperasz.acemotors.entity.ProductImage;

public record ProductImageResponse(Long id, String url, String altText, Integer position) {

    public static ProductImageResponse from(ProductImage image) {
        return new ProductImageResponse(image.getId(), image.getUrl(), image.getAltText(), image.getPosition());
    }
}
