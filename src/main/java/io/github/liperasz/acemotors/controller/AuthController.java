package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.auth.PasswordRecoveryRequest;
import io.github.liperasz.acemotors.dto.auth.PasswordResetRequest;
import io.github.liperasz.acemotors.dto.client.ClientCreateRequest;
import io.github.liperasz.acemotors.dto.client.ClientResponse;
import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.service.ClientService;
import io.github.liperasz.acemotors.service.PasswordService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

// Rotas públicas de conta: cadastro de cliente (RF02) e recuperação de senha (RF11). O login fica em POST /oauth/token
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final ClientService clientService;

    private final PasswordService passwordService;

    public AuthController (ClientService clientService, PasswordService passwordService) {
        this.clientService = clientService;
        this.passwordService = passwordService;
    }

    // Cadastro -> 201 + Location: /me (onde o cliente vê os próprios dados depois do login)
    @PostMapping("/register")
    public ResponseEntity<ClientResponse> register(@Valid @RequestBody ClientCreateRequest request) {
        Client client = clientService.create(request);

        URI location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/me").build().toUri();
        return ResponseEntity.created(location).body(ClientResponse.from(client));
    }

    // Esqueci a senha -> sempre 204, mesmo para e-mail sem conta (não revela quem é cliente).
    // Se a conta existir, chega um e-mail com o link <frontend>/reset-password?token=... (ou o link vai para o log)
    @PostMapping("/password-recovery")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestRecovery(@Valid @RequestBody PasswordRecoveryRequest request) {
        passwordService.requestRecovery(request.email());
    }

    // Nova senha com o token do link -> 204. Depois disso é preciso fazer login com a senha nova
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody PasswordResetRequest request) {
        passwordService.reset(request);
    }
}
