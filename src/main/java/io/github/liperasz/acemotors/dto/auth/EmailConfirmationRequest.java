package io.github.liperasz.acemotors.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// Código recebido por e-mail no cadastro (POST /auth/email-confirmation)
public record EmailConfirmationRequest(

        @NotBlank
        @Email
        @Size(max = 255)
        String email,

        @NotBlank
        @Pattern(regexp = "\\d{6}")
        String code
) {
}
