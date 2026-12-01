package io.github.liperasz.acemotors.dto.order;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Set;

// Finalização da compra (POST /me/orders)
public record CheckoutRequest(

        // Endereço de entrega (precisa ser do cliente)
        @NotNull
        Long addressId,

        // Opcional
        @Size(max = 30)
        String couponCode,

        // Opcional: itens do carrinho a comprar (id repetido conta uma vez). Vazio/ausente = compra o carrinho inteiro
        Set<Long> cartItemIds,

        // Opcional: o total que o cliente viu na tela. Diferente do calculado (o preço mudou) → 409 e nada é gravado
        @Digits(integer = 10, fraction = 2)
        BigDecimal expectedTotal
) {
}
