package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.auth.EmailConfirmationRequest;
import io.github.liperasz.acemotors.dto.auth.EmailConfirmationResendRequest;
import io.github.liperasz.acemotors.dto.auth.PasswordRecoveryRequest;
import io.github.liperasz.acemotors.dto.auth.PasswordResetRequest;
import io.github.liperasz.acemotors.dto.client.ClientCreateRequest;
import io.github.liperasz.acemotors.dto.client.ClientResponse;
import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.service.ClientService;
import io.github.liperasz.acemotors.service.EmailConfirmationService;
import io.github.liperasz.acemotors.service.PasswordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

// Rotas públicas de conta: cadastro de cliente e recuperação de senha. O login fica em POST /oauth/token
@Tag(name = "Autenticação", description = "Login, renovação e logout (OAuth 2 + JWT), cadastro e recuperação de senha")
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final ClientService clientService;

    private final PasswordService passwordService;

    private final EmailConfirmationService emailConfirmationService;

    public AuthController (ClientService clientService, PasswordService passwordService,
                           EmailConfirmationService emailConfirmationService) {
        this.clientService = clientService;
        this.passwordService = passwordService;
        this.emailConfirmationService = emailConfirmationService;
    }

    // Cadastro -> 201 + Location: /me. A conta só entra depois de confirmar o e-mail com o código enviado
    @Operation(summary = "Cadastrar cliente (envia o código de confirmação por e-mail)")
    @PostMapping("/register")
    public ResponseEntity<ClientResponse> register(@Valid @RequestBody ClientCreateRequest request) {
        emailConfirmationService.ensureAvailable();

        Client client = clientService.create(request);
        emailConfirmationService.sendCode(client);

        URI location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/me").build().toUri();
        return ResponseEntity.created(location).body(ClientResponse.from(client));
    }

    // Esqueci a senha -> sempre 204, mesmo para e-mail sem conta (não revela quem é cliente).
    // Se a conta existir, chega um e-mail com o link <frontend>/reset-password?token=... (ou o link vai para o log)
    @Operation(summary = "Pedir o link de recuperação de senha (sempre 204)")
    @PostMapping("/password-recovery")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestRecovery(@Valid @RequestBody PasswordRecoveryRequest request) {
        passwordService.requestRecovery(request.email());
    }

    // Nova senha com o token do link -> 204. Depois disso é preciso fazer login com a senha nova
    @Operation(summary = "Definir senha nova com o token do link")
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody PasswordResetRequest request) {
        passwordService.reset(request);
    }

    // Código do e-mail no cadastro -> 204. Código errado, vencido ou sem tentativas -> 400
    // email-confirmation.invalid-code; IP com códigos errados demais -> 429 email-confirmation.too-many-attempts + Retry-After
    @Operation(summary = "Confirmar o e-mail do cadastro com o código de 6 dígitos")
    @PostMapping("/email-confirmation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmEmail(@Valid @RequestBody EmailConfirmationRequest request, HttpServletRequest http) {
        emailConfirmationService.confirm(http.getRemoteAddr(), request.email(), request.code());
    }

    // Novo código -> 204, mesmo para e-mail sem conta ou já confirmado;
    // IP com reenvios demais -> 429 email-confirmation.too-many-resends + Retry-After
    @Operation(summary = "Reenviar o código de confirmação (204; 429 se o IP pedir demais)")
    @PostMapping("/email-confirmation/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resendConfirmation(@Valid @RequestBody EmailConfirmationResendRequest request,
                                   HttpServletRequest http) {
        emailConfirmationService.resend(http.getRemoteAddr(), request.email());
    }
}
