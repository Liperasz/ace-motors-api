package io.github.liperasz.acemotors.dto.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Corpo do POST /me/orders/{id}/return: o motivo fica no histórico do pedido
public record OrderReturnRequest(

        @NotBlank
        @Size(max = 200)
        String reason
) {
}
