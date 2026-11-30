package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.client.ClientCreateRequest;
import io.github.liperasz.acemotors.dto.client.ClientResponse;
import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.service.ClientService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

// Rotas públicas de conta (RF02): cadastro de cliente. O login fica em POST /oauth/token
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final ClientService clientService;

    public AuthController (ClientService clientService) {
        this.clientService = clientService;
    }

    // Cadastro -> 201 + Location: /me (onde o cliente vê os próprios dados depois do login)
    @PostMapping("/register")
    public ResponseEntity<ClientResponse> register(@Valid @RequestBody ClientCreateRequest request) {
        Client client = clientService.create(request);

        URI location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/me").build().toUri();
        return ResponseEntity.created(location).body(ClientResponse.from(client));
    }
}
