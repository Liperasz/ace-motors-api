package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.address.AddressResponse;
import io.github.liperasz.acemotors.dto.client.ClientResponse;
import io.github.liperasz.acemotors.dto.client.ClientStatusHistoryResponse;
import io.github.liperasz.acemotors.dto.client.ClientStatusRequest;
import io.github.liperasz.acemotors.dto.phone.PhoneResponse;
import io.github.liperasz.acemotors.repository.filter.ClientFilter;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.AddressService;
import io.github.liperasz.acemotors.service.ClientService;
import io.github.liperasz.acemotors.service.PhoneService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

// Clientes vistos pelo administrador (consulta e bloqueio). O cadastro é público em POST /auth/register
// e o próprio cliente cuida dos dados dele em /me/...
@Tag(name = "Admin - Clientes", description = "Consulta e bloqueio de clientes")
@RestController
@RequestMapping("/clients")
public class ClientController {

    private final ClientService clientService;

    private final AddressService addressService;

    private final PhoneService phoneService;

    private final CurrentUser currentUser;

    public ClientController (ClientService clientService, AddressService addressService, PhoneService phoneService,
                             CurrentUser currentUser) {
        this.clientService = clientService;
        this.addressService = addressService;
        this.phoneService = phoneService;
        this.currentUser = currentUser;
    }

    // GET /clients?name=&email=&status=&page=&size=&sort=
    @PreAuthorize("hasAuthority('ROLE_SEARCH_CLIENT')")
    @Operation(summary = "Listar clientes com filtros")
    @GetMapping
    public Page<ClientResponse> filter(ClientFilter filter, Pageable pageable) {
        return clientService.filter(filter, pageable).map(ClientResponse::from);
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_CLIENT')")
    @Operation(summary = "Buscar cliente")
    @GetMapping("/{id}")
    public ClientResponse findById(@PathVariable Long id) {
        return ClientResponse.from(clientService.findById(id));
    }

    // Contato do cliente para o atendimento (só leitura)
    @PreAuthorize("hasAuthority('ROLE_SEARCH_CLIENT')")
    @Operation(summary = "Endereços do cliente")
    @GetMapping("/{id}/addresses")
    public Page<AddressResponse> findAddresses(@PathVariable Long id, Pageable pageable) {
        return addressService.findAll(id, pageable).map(AddressResponse::from);
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_CLIENT')")
    @Operation(summary = "Telefones do cliente")
    @GetMapping("/{id}/phones")
    public Page<PhoneResponse> findPhones(@PathVariable Long id, Pageable pageable) {
        return phoneService.findAll(id, pageable).map(PhoneResponse::from);
    }

    // Atualização parcial: só o status, registrando o administrador logado no histórico
    @PreAuthorize("hasAuthority('ROLE_BLOCK_CLIENT')")
    @Operation(summary = "Bloquear ou ativar o cliente")
    @PutMapping("/{id}/status")
    public ClientResponse changeStatus(@PathVariable Long id, @Valid @RequestBody ClientStatusRequest request) {
        return ClientResponse.from(clientService.changeStatus(id, request, currentUser.personId()));
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_CLIENT')")
    @Operation(summary = "Histórico de status do cliente")
    @GetMapping("/{id}/status-history")
    public Page<ClientStatusHistoryResponse> findStatusHistory(@PathVariable Long id, Pageable pageable) {
        return clientService.findStatusHistory(id, pageable).map(ClientStatusHistoryResponse::from);
    }
}
