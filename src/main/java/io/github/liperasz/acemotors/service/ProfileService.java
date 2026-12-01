package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.administrator.AdministratorUpdateRequest;
import io.github.liperasz.acemotors.dto.me.ProfileUpdateRequest;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.security.SessionService;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Dados de quem está logado (PUT /me), cliente ou administrador.
// O e-mail é o login da conta: trocá-lo exige a senha atual, encerra as sessões e avisa o endereço antigo,
// para um token roubado não bastar para tomar a conta
@Service
public class ProfileService {

    private final PersonService personService;

    private final ClientService clientService;

    private final AdministratorService administratorService;

    private final PasswordEncoder passwordEncoder;

    private final SessionService sessionService;

    private final MailService mailService;

    public ProfileService (PersonService personService, ClientService clientService,
                           AdministratorService administratorService, PasswordEncoder passwordEncoder,
                           SessionService sessionService, MailService mailService) {
        this.personService = personService;
        this.clientService = clientService;
        this.administratorService = administratorService;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
        this.mailService = mailService;
    }

    @Transactional
    public Person update(Long id, boolean administrator, ProfileUpdateRequest request) {
        Person person = personService.findById(id);
        String oldEmail = person.getEmail();
        boolean emailChanged = !PersonService.normalizeEmail(request.email()).equals(oldEmail);

        if (emailChanged) {
            if (request.currentPassword() == null || request.currentPassword().isBlank()) {
                throw new BusinessException("profile.password-required", "Troca de e-mail sem a senha atual");
            }
            if (!passwordEncoder.matches(request.currentPassword(), person.getPasswordHash())) {
                throw new BusinessException("password.current-invalid", "Senha atual não confere");
            }
        }

        Person updated = administrator
                ? administratorService.update(id, new AdministratorUpdateRequest(request.name(), request.email(), null))
                : clientService.update(id, request);

        if (emailChanged) {
            sessionService.revokeAll(id);
            mailService.sendEmailChangeNotice(id, oldEmail, updated.getName());
        }

        return updated;
    }
}
