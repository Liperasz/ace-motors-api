package io.github.liperasz.acemotors.dto.favorite;

import io.github.liperasz.acemotors.dto.product.ProductSummary;
import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.entity.Favorite;

import java.time.Instant;

public record FavoriteResponse(Long id, ProductSummary product, Instant createdAt) {

    public static FavoriteResponse from(Favorite favorite, ProductRating rating) {
        ProductSummary product = ProductSummary.from(favorite.getProduct(), rating);

        return new FavoriteResponse(favorite.getId(), product, favorite.getCreatedAt());
    }
}
