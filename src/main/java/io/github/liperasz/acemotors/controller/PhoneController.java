package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.phone.PhoneRequest;
import io.github.liperasz.acemotors.dto.phone.PhoneResponse;
import io.github.liperasz.acemotors.entity.Phone;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.PhoneService;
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

@Tag(name = "Cliente - Telefones", description = "Telefones do cliente logado")
@PreAuthorize("hasAuthority('ROLE_MANAGE_ACCOUNT')")
@RestController
@RequestMapping("/me/phones")
public class PhoneController {

    private final PhoneService phoneService;

    private final ApplicationEventPublisher publisher;

    private final CurrentUser currentUser;

    public PhoneController (PhoneService phoneService, ApplicationEventPublisher publisher, CurrentUser currentUser) {
        this.phoneService = phoneService;
        this.publisher = publisher;
        this.currentUser = currentUser;
    }

    @Operation(summary = "Listar meus telefones")
    @GetMapping
    public Page<PhoneResponse> findAll(Pageable pageable) {
        return phoneService.findAll(currentUser.personId(), pageable).map(PhoneResponse::from);
    }

    @Operation(summary = "Buscar um telefone meu")
    @GetMapping("/{id}")
    public PhoneResponse findById(@PathVariable Long id) {
        return PhoneResponse.from(phoneService.findById(currentUser.personId(), id));
    }

    @Operation(summary = "Cadastrar telefone")
    @PostMapping
    public ResponseEntity<PhoneResponse> create(@Valid @RequestBody PhoneRequest request,
                                                HttpServletResponse response) {
        Phone phone = phoneService.create(currentUser.personId(), request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, phone.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(PhoneResponse.from(phone));
    }

    @Operation(summary = "Atualizar telefone")
    @PutMapping("/{id}")
    public PhoneResponse update(@PathVariable Long id,
                                @Valid @RequestBody PhoneRequest request) {
        return PhoneResponse.from(phoneService.update(currentUser.personId(), id, request));
    }

    @Operation(summary = "Excluir telefone")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        phoneService.delete(currentUser.personId(), id);
    }
}
