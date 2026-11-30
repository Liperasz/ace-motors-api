package io.github.liperasz.acemotors.dto.product;

import io.github.liperasz.acemotors.enums.ProductStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// Corpo do PUT /products/{id}/status.
// O administrador que fez a mudança vem do token, não do corpo
public record ProductStatusRequest(

        @NotNull
        ProductStatus status,


        @NotBlank
        @Size(max = 255)
        String notes
) {
}
