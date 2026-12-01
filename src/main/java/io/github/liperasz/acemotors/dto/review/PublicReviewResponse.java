package io.github.liperasz.acemotors.dto.review;

import io.github.liperasz.acemotors.entity.Review;

import java.time.Instant;

// Avaliação vista no catálogo (rotas públicas): sem o id de quem comprou e só com o primeiro nome e a inicial do
// sobrenome ("Ana S."). O administrador vê o nome completo
public record PublicReviewResponse(
        Long id,
        Long productId,
        String productName,
        String clientName,
        Integer rating,
        String comment,
        Instant createdAt
) {

    public static PublicReviewResponse from(Review review, boolean fullName) {
        String name = review.getOrderItem().getOrder().getClient().getName();

        return new PublicReviewResponse(review.getId(), review.getOrderItem().getProduct().getId(),
                review.getOrderItem().getProduct().getName(), fullName ? name : abbreviate(name),
                review.getRating(), review.getComment(), review.getCreatedAt());
    }

    // "Ana Souza Lima" → "Ana L."
    private static String abbreviate(String name) {
        String[] parts = name.trim().split("\\s+");

        if (parts.length == 1) {
            return parts[0];
        }

        return parts[0] + " " + parts[parts.length - 1].charAt(0) + ".";
    }
}
