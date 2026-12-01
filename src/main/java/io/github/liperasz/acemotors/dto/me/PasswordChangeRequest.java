package io.github.liperasz.acemotors.dto.me;

import io.github.liperasz.acemotors.validation.MaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Troca de senha de quem está logado (PUT /me/password): a senha atual confirma que é a própria pessoa
public record PasswordChangeRequest(

        @NotBlank
        @MaxBytes(72)
        String currentPassword,

        @NotBlank
        @Size(min = 8)
        @MaxBytes(72)
        String newPassword
) {
}
