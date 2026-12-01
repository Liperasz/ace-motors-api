package io.github.liperasz.acemotors.dto.auth;

import io.github.liperasz.acemotors.validation.MaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Nova senha a partir do link recebido por e-mail (POST /auth/password-reset)
public record PasswordResetRequest(

        @NotBlank
        @Size(max = 100)
        String token,

        @NotBlank
        @Size(min = 8)
        @MaxBytes(72)
        String newPassword
) {
}
