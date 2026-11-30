package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.address.AddressRequest;
import io.github.liperasz.acemotors.dto.address.AddressResponse;
import io.github.liperasz.acemotors.entity.Address;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.AddressService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@PreAuthorize("hasAuthority('ROLE_MANAGE_ACCOUNT')")
@RestController
@RequestMapping("/me/addresses")
public class AddressController {

    private final AddressService addressService;

    private final ApplicationEventPublisher publisher;

    private final CurrentUser currentUser;

    public AddressController (AddressService addressService, ApplicationEventPublisher publisher,
                              CurrentUser currentUser) {
        this.addressService = addressService;
        this.publisher = publisher;
        this.currentUser = currentUser;
    }

    @GetMapping
    public Page<AddressResponse> findAll(Pageable pageable) {
        return addressService.findAll(currentUser.personId(), pageable).map(AddressResponse::from);
    }

    @GetMapping("/{id}")
    public AddressResponse findById(@PathVariable Long id) {
        return AddressResponse.from(addressService.findById(currentUser.personId(), id));
    }

    @PostMapping
    public ResponseEntity<AddressResponse> create(@Valid @RequestBody AddressRequest request,
                                                  HttpServletResponse response) {
        Address address = addressService.create(currentUser.personId(), request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, address.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(AddressResponse.from(address));
    }

    @PutMapping("/{id}")
    public AddressResponse update(@PathVariable Long id,
                                  @Valid @RequestBody AddressRequest request) {
        return AddressResponse.from(addressService.update(currentUser.personId(), id, request));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        addressService.delete(currentUser.personId(), id);
    }
}
