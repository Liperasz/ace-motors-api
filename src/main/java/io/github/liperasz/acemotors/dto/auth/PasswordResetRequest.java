package io.github.liperasz.acemotors.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Nova senha a partir do link recebido por e-mail (POST /auth/password-reset)
public record PasswordResetRequest(

        @NotBlank
        @Size(max = 100)
        String token,

        @NotBlank
        @Size(min = 8, max = 100)
        String newPassword
) {
}
