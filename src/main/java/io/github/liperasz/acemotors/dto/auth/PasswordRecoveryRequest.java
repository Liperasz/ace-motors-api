package io.github.liperasz.acemotors.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Pedido de recuperação de senha (POST /auth/password-recovery)
public record PasswordRecoveryRequest(

        @NotBlank
        @Email
        @Size(max = 255)
        String email
) {
}
