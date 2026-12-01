package io.github.liperasz.acemotors.dto.me;

import io.github.liperasz.acemotors.validation.MaxBytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Atualização dos dados de quem está logado (PUT /me), cliente ou administrador. A senha muda em PUT /me/password
public record ProfileUpdateRequest(

        @NotBlank
        @Size(min = 2, max = 150)
        String name,

        @NotBlank
        @Email
        @Size(max = 255)
        String email,

        // Obrigatória só para trocar o e-mail (ele é o login da conta)
        @MaxBytes(72)
        String currentPassword
) {
}
