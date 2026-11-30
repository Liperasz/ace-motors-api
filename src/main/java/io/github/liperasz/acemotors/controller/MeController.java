package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.administrator.AdministratorUpdateRequest;
import io.github.liperasz.acemotors.dto.me.ProfileResponse;
import io.github.liperasz.acemotors.dto.me.ProfileUpdateRequest;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.AdministratorService;
import io.github.liperasz.acemotors.service.ClientService;
import io.github.liperasz.acemotors.service.PersonService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

// Conta de quem está logado (cliente ou administrador): o id vem do token, nunca da URL.
// O frontend usa o GET /me logo depois do login para saber quem é o usuário e qual tela mostrar
@RestController
@RequestMapping("/me")
public class MeController {

    private final PersonService personService;

    private final ClientService clientService;

    private final AdministratorService administratorService;

    private final CurrentUser currentUser;

    public MeController (PersonService personService, ClientService clientService,
                         AdministratorService administratorService, CurrentUser currentUser) {
        this.personService = personService;
        this.clientService = clientService;
        this.administratorService = administratorService;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ProfileResponse find() {
        return ProfileResponse.from(personService.findById(currentUser.personId()));
    }

    // Nome e e-mail. Depois de trocar o e-mail, o próximo login já usa o novo
    @PutMapping
    public ProfileResponse update(@Valid @RequestBody ProfileUpdateRequest request) {
        Long id = currentUser.personId();
        Person person = currentUser.isAdministrator()
                ? administratorService.update(id, new AdministratorUpdateRequest(request.name(), request.email()))
                : clientService.update(id, request);

        return ProfileResponse.from(person);
    }
}
