package io.github.liperasz.acemotors.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Pedido de novo código (POST /auth/email-confirmation/resend)
public record EmailConfirmationResendRequest(

        @NotBlank
        @Email
        @Size(max = 255)
        String email
) {
}
