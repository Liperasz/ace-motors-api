package io.github.liperasz.acemotors.dto.client;

import io.github.liperasz.acemotors.enums.ClientStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// Corpo do PUT /clients/{id}/status. O administrador que fez a mudança vem do token, não do corpo
public record ClientStatusRequest(

        @NotNull
        ClientStatus status,


        @NotBlank
        @Size(max = 255)
        String notes
) {
}
