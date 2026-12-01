package io.github.liperasz.acemotors.dto.client;

import io.github.liperasz.acemotors.validation.MaxBytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Cadastro de cliente (POST /clients)
public record ClientCreateRequest(

        @NotBlank
        @Size(min = 2, max = 150)
        String name,

        @NotBlank
        @Email
        @Size(max = 255)
        String email,

        @NotBlank
        @Size(min = 8)
        @MaxBytes(72)
        String password
) {
}
