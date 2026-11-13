package io.github.liperasz.acemotors.dto.order;

import io.github.liperasz.acemotors.entity.OrderItem;

import java.math.BigDecimal;

// reviewId: avaliação feita para este item (nulo se o item ainda não foi avaliado)
public record OrderItemResponse(Long id, Long productId, String productName, Integer quantity,
                                BigDecimal unitPrice, BigDecimal subtotal, Long reviewId) {

    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.getId(), item.getProduct().getId(), item.getProduct().getName(),
                item.getQuantity(), item.getUnitPrice(), item.getSubtotal(),
                item.getReview() != null ? item.getReview().getId() : null);
    }
}
