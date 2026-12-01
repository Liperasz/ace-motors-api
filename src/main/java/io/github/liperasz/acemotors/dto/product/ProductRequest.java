package io.github.liperasz.acemotors.dto.product;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.Set;

// Dados recebidos no POST e no PUT de produto.
// O status não vem aqui: produto novo nasce ACTIVE e muda pelo PUT /products/{id}/status
public record ProductRequest(

        @NotBlank
        @Size(min = 2, max = 150)
        String name,

        @Size(max = 255)
        String description,

        @NotNull
        @Positive
        // 8 dígitos inteiros: assim preço x 99 unidades ainda cabe nas colunas DECIMAL(12,2) do pedido
        @Digits(integer = 8, fraction = 2)
        BigDecimal price,

        @NotEmpty
        Set<Long> categoryIds,

        // Opcional: vazio = sem controle de estoque
        @PositiveOrZero
        Integer stockQuantity
) {
}
