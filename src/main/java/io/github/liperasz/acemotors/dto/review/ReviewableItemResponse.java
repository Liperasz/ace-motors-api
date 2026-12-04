package io.github.liperasz.acemotors.dto.review;

import io.github.liperasz.acemotors.entity.OrderItem;

import java.time.Instant;

// Item de pedido que o cliente ainda pode avaliar (POST /me/order-items/{orderItemId}/review)
public record ReviewableItemResponse(
        Long orderItemId,
        Long orderId,
        Instant orderCreatedAt,
        Long productId,
        String productName,
        Integer quantity
) {

    public static ReviewableItemResponse from(OrderItem item) {
        return new ReviewableItemResponse(item.getId(), item.getOrder().getId(), item.getOrder().getCreatedAt(),
                item.getProduct().getId(), item.getProduct().getName(), item.getQuantity());
    }
}
