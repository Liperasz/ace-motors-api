package io.github.liperasz.acemotors.dto.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

// Dados recebidos no POST e no PUT de produto.
// O status não vem aqui: produto novo nasce ACTIVE e muda pelo PUT /products/{id}/status
public record ProductRequest(

        @NotBlank
        @Size(min = 2, max = 150)
        String name,

        @Size(max = 255)
        String description,

        // Texto editorial da página do veículo
        @Size(max = 5000)
        String longDescription,

        @NotNull
        @Positive
        // 8 dígitos inteiros: assim preço x 99 unidades ainda cabe nas colunas DECIMAL(12,2) do pedido
        @Digits(integer = 8, fraction = 2)
        BigDecimal price,

        @NotEmpty
        Set<Long> categoryIds,

        // Opcional: vazio = sem controle de estoque
        @PositiveOrZero
        Integer stockQuantity,

        // Ficha técnica, na ordem de exibição. Vazio ou ausente = sem especificações
        @Valid
        @Size(max = 30)
        List<ProductSpecRequest> specs
) {
}
