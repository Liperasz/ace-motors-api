package io.github.liperasz.acemotors.dto.me;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Troca de senha de quem está logado (PUT /me/password): a senha atual confirma que é a própria pessoa
public record PasswordChangeRequest(

        @NotBlank
        @Size(max = 100)
        String currentPassword,

        @NotBlank
        @Size(min = 8, max = 100)
        String newPassword
) {
}
