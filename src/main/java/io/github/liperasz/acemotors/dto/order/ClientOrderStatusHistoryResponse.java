package io.github.liperasz.acemotors.dto.order;

import io.github.liperasz.acemotors.entity.OrderStatusHistory;
import io.github.liperasz.acemotors.enums.OrderStatus;

import java.time.Instant;

// Histórico do pedido visto pelo cliente: o mesmo do administrador, sem quem fez a mudança
public record ClientOrderStatusHistoryResponse(
        OrderStatus previousStatus,
        OrderStatus newStatus,
        String notes,
        Instant updateTime
) {

    public static ClientOrderStatusHistoryResponse from(OrderStatusHistory history) {
        return new ClientOrderStatusHistoryResponse(history.getPreviousStatus(), history.getNewStatus(),
                history.getUpdateNotes(), history.getUpdateTime());
    }
}
