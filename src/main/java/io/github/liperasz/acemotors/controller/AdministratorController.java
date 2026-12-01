package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.administrator.AdministratorCreateRequest;
import io.github.liperasz.acemotors.dto.administrator.AdministratorResponse;
import io.github.liperasz.acemotors.dto.administrator.AdministratorUpdateRequest;
import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.AdministratorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Admin - Administradores", description = "Contas de administrador")
@RestController
@RequestMapping("/administrators")
public class AdministratorController {

    private final AdministratorService administratorService;

    private final ApplicationEventPublisher publisher;

    private final CurrentUser currentUser;

    public AdministratorController (AdministratorService administratorService, ApplicationEventPublisher publisher,
                                    CurrentUser currentUser) {
        this.administratorService = administratorService;
        this.publisher = publisher;
        this.currentUser = currentUser;
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_ADMINISTRATOR')")
    @Operation(summary = "Listar administradores")
    @GetMapping
    public Page<AdministratorResponse> findAll(Pageable pageable) {
        return administratorService.findAll(pageable).map(AdministratorResponse::from);
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_ADMINISTRATOR')")
    @Operation(summary = "Buscar administrador")
    @GetMapping("/{id}")
    public AdministratorResponse findById(@PathVariable Long id) {
        return AdministratorResponse.from(administratorService.findById(id));
    }

    // Criar, editar, desativar e reativar: só o super administrador (o RouteRules também confere)
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMINISTRATOR') and hasAuthority('ROLE_REGISTER_ADMINISTRATOR')")
    @Operation(summary = "Cadastrar administrador")
    @PostMapping
    public ResponseEntity<AdministratorResponse> create(@Valid @RequestBody AdministratorCreateRequest request,
                                                        HttpServletResponse response) {
        Administrator admin = administratorService.create(request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, admin.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(AdministratorResponse.from(admin));
    }

    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMINISTRATOR') and hasAuthority('ROLE_REGISTER_ADMINISTRATOR')")
    @Operation(summary = "Atualizar administrador")
    @PutMapping("/{id}")
    public AdministratorResponse update(@PathVariable Long id,
                                        @Valid @RequestBody AdministratorUpdateRequest request) {
        return AdministratorResponse.from(administratorService.update(id, request));
    }

    // Desativa (não exclui): o login é recusado e as sessões abertas terminam
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMINISTRATOR') and hasAuthority('ROLE_REMOVE_ADMINISTRATOR')")
    @Operation(summary = "Desativar administrador")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disable(@PathVariable Long id) {
        administratorService.disable(id, currentUser.personId());
    }

    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMINISTRATOR') and hasAuthority('ROLE_REGISTER_ADMINISTRATOR')")
    @Operation(summary = "Reativar administrador desativado")
    @PostMapping("/{id}/reactivate")
    public AdministratorResponse reactivate(@PathVariable Long id) {
        return AdministratorResponse.from(administratorService.reactivate(id));
    }
}
