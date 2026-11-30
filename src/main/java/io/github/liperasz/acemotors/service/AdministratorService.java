package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.administrator.AdministratorCreateRequest;
import io.github.liperasz.acemotors.dto.administrator.AdministratorUpdateRequest;
import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.repository.AdministratorRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdministratorService {

    private final AdministratorRepository administratorRepository;

    private final PersonService personService;

    private final PasswordEncoder passwordEncoder;

    public AdministratorService (AdministratorRepository administratorRepository, PersonService personService,
                                 PasswordEncoder passwordEncoder) {
        this.administratorRepository = administratorRepository;
        this.personService = personService;
        this.passwordEncoder = passwordEncoder;
    }

    public Page<Administrator> findAll(Pageable pageable) {
        return administratorRepository.findAll(pageable);
    }

    public Administrator findById(Long id) {
        return administratorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Administrador", id));
    }

    // Usado quando o adminId vem no corpo de outra requisição (ex: mudança de status).
    // Por isso é 400 (dado inválido no pedido) e não 404
    public Administrator findForAction(Long adminId) {
        return administratorRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException("administrator.not-found",
                        "Administrador com id " + adminId + " não existe"));
    }

    @Transactional
    public Administrator create(AdministratorCreateRequest request) {
        String email = PersonService.normalizeEmail(request.email());
        personService.validateUniqueEmail(email, null);

        Administrator admin = new Administrator();
        admin.setName(request.name());
        admin.setEmail(email);
        // Nunca em texto puro: só o hash BCrypt vai para o banco
        admin.setPasswordHash(passwordEncoder.encode(request.password()));

        return administratorRepository.save(admin);
    }

    @Transactional
    public Administrator update(Long id, AdministratorUpdateRequest request) {
        Administrator admin = findById(id);
        String email = PersonService.normalizeEmail(request.email());
        personService.validateUniqueEmail(email, id);

        admin.setName(request.name());
        admin.setEmail(email);

        return administratorRepository.save(admin);
    }

    // Administrador que já alterou algum status não pode ser excluído (o banco barra -> 400)
    @Transactional
    public void delete(Long id) {
        Administrator admin = findById(id);
        administratorRepository.delete(admin);
        administratorRepository.flush();
    }
}
