package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.administrator.AdministratorUpdateRequest;
import io.github.liperasz.acemotors.dto.me.PasswordChangeRequest;
import io.github.liperasz.acemotors.dto.me.ProfileResponse;
import io.github.liperasz.acemotors.dto.me.ProfileUpdateRequest;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.AccountService;
import io.github.liperasz.acemotors.service.AdministratorService;
import io.github.liperasz.acemotors.service.ClientService;
import io.github.liperasz.acemotors.service.PasswordService;
import io.github.liperasz.acemotors.service.PersonService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

// Conta de quem está logado (cliente ou administrador): o id vem do token, nunca da URL.
// O frontend usa o GET /me logo depois do login para saber quem é o usuário e qual tela mostrar
@Tag(name = "Minha conta", description = "Dados de quem está logado (cliente ou administrador)")
@RestController
@RequestMapping("/me")
public class MeController {

    private final PersonService personService;

    private final ClientService clientService;

    private final AdministratorService administratorService;

    private final AccountService accountService;

    private final PasswordService passwordService;

    private final CurrentUser currentUser;

    public MeController (PersonService personService, ClientService clientService,
                         AdministratorService administratorService, AccountService accountService,
                         PasswordService passwordService, CurrentUser currentUser) {
        this.personService = personService;
        this.clientService = clientService;
        this.administratorService = administratorService;
        this.accountService = accountService;
        this.passwordService = passwordService;
        this.currentUser = currentUser;
    }

    @Operation(summary = "Quem está logado")
    @GetMapping
    public ProfileResponse find() {
        return ProfileResponse.from(personService.findById(currentUser.personId()));
    }

    // Nome e e-mail. Depois de trocar o e-mail, o próximo login já usa o novo
    @Operation(summary = "Atualizar nome e e-mail")
    @PutMapping
    public ProfileResponse update(@Valid @RequestBody ProfileUpdateRequest request) {
        Long id = currentUser.personId();
        Person person = currentUser.isAdministrator()
                ? administratorService.update(id, new AdministratorUpdateRequest(request.name(), request.email(), null))
                : clientService.update(id, request);

        return ProfileResponse.from(person);
    }

    // Troca de senha -> 204. Todas as sessões terminam: o frontend faz login de novo com a senha nova
    @Operation(summary = "Trocar a senha (encerra as sessões)")
    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody PasswordChangeRequest request) {
        passwordService.change(currentUser.personId(), request);
    }

    // O cliente desativa a própria conta -> 204. As sessões terminam; durante o prazo (30 dias) ele ainda faz
    // login e pode reativar; depois disso os dados pessoais são anonimizados
    @PreAuthorize("hasAuthority('ROLE_MANAGE_ACCOUNT')")
    @Operation(summary = "Desativar a minha conta (cliente)")
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate() {
        accountService.deactivate(currentUser.personId());
    }

    // Reativa a conta desativada, dentro do prazo
    @PreAuthorize("hasAuthority('ROLE_MANAGE_ACCOUNT')")
    @Operation(summary = "Reativar a conta dentro do prazo (cliente)")
    @PostMapping("/reactivate")
    public ProfileResponse reactivate() {
        return ProfileResponse.from(accountService.reactivate(currentUser.personId()));
    }
}
