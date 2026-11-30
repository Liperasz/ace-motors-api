package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.paymentmethod.SavedPaymentMethodRequest;
import io.github.liperasz.acemotors.dto.paymentmethod.SavedPaymentMethodResponse;
import io.github.liperasz.acemotors.dto.paymentmethod.SavedPaymentMethodUpdateRequest;
import io.github.liperasz.acemotors.entity.SavedPaymentMethod;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.SavedPaymentMethodService;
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

@Tag(name = "Cliente - Formas de pagamento", description = "Cartões e chaves PIX salvos (só a versão mascarada)")
@PreAuthorize("hasAuthority('ROLE_MANAGE_ACCOUNT')")
@RestController
@RequestMapping("/me/payment-methods")
public class SavedPaymentMethodController {

    private final SavedPaymentMethodService service;

    private final ApplicationEventPublisher publisher;

    private final CurrentUser currentUser;

    public SavedPaymentMethodController (SavedPaymentMethodService service, ApplicationEventPublisher publisher,
                                         CurrentUser currentUser) {
        this.service = service;
        this.publisher = publisher;
        this.currentUser = currentUser;
    }

    @Operation(summary = "Listar minhas formas de pagamento")
    @GetMapping
    public Page<SavedPaymentMethodResponse> findAll(Pageable pageable) {
        return service.findAll(currentUser.personId(), pageable).map(SavedPaymentMethodResponse::from);
    }

    @Operation(summary = "Buscar uma forma de pagamento")
    @GetMapping("/{id}")
    public SavedPaymentMethodResponse findById(@PathVariable Long id) {
        return SavedPaymentMethodResponse.from(service.findById(currentUser.personId(), id));
    }

    @Operation(summary = "Salvar cartão ou chave PIX")
    @PostMapping
    public ResponseEntity<SavedPaymentMethodResponse> create(@Valid @RequestBody SavedPaymentMethodRequest request,
                                                             HttpServletResponse response) {
        SavedPaymentMethod method = service.create(currentUser.personId(), request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, method.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(SavedPaymentMethodResponse.from(method));
    }

    @Operation(summary = "Trocar o apelido")
    @PutMapping("/{id}")
    public SavedPaymentMethodResponse update(@PathVariable Long id,
                                             @Valid @RequestBody SavedPaymentMethodUpdateRequest request) {
        return SavedPaymentMethodResponse.from(service.update(currentUser.personId(), id, request));
    }

    @Operation(summary = "Excluir forma de pagamento")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(currentUser.personId(), id);
    }
}
