package io.github.liperasz.acemotors.dto.review;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Corpo do DELETE /reviews/{id}: o motivo da remoção fica guardado com a avaliação
public record ReviewModerationRequest(

        @NotBlank
        @Size(max = 255)
        String reason
) {
}
