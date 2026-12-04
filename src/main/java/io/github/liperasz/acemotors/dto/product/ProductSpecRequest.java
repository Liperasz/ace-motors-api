package io.github.liperasz.acemotors.dto.product;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Uma especificação do produto (rótulo e valor); a ordem é a da lista enviada
public record ProductSpecRequest(

        @NotBlank
        @Size(max = 60)
        String label,

        @NotBlank
        @Size(max = 100)
        String value
) {
}
