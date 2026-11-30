package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.administrator.AdministratorCreateRequest;
import io.github.liperasz.acemotors.dto.administrator.AdministratorUpdateRequest;
import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.enums.PermissionProfile;
import io.github.liperasz.acemotors.repository.AdministratorRepository;
import io.github.liperasz.acemotors.repository.PermissionRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;

@Service
public class AdministratorService {

    private final AdministratorRepository administratorRepository;

    private final PersonService personService;

    private final PasswordEncoder passwordEncoder;

    private final PermissionRepository permissionRepository;

    public AdministratorService (AdministratorRepository administratorRepository, PersonService personService,
                                 PasswordEncoder passwordEncoder, PermissionRepository permissionRepository) {
        this.administratorRepository = administratorRepository;
        this.personService = personService;
        this.passwordEncoder = passwordEncoder;
        this.permissionRepository = permissionRepository;
    }

    public Page<Administrator> findAll(Pageable pageable) {
        return administratorRepository.findAll(pageable);
    }

    public Administrator findById(Long id) {
        return administratorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Administrador", id));
    }

    // Administrador logado que registra uma mudança de status (o id vem do token).
    // 400 e não 404: o recurso da URL existe; quem não existe mais é o autor da mudança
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
        // Todo administrador novo recebe as permissões de administrador
        admin.setPermissions(new HashSet<>(permissionRepository.findByProfile(PermissionProfile.ADMINISTRATOR)));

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

    // Administrador que já alterou algum status não pode ser excluído (o banco barra -> 400).
    // Ninguém exclui a própria conta de administrador: evita o sistema ficar sem quem o administre
    @Transactional
    public void delete(Long id, Long currentAdminId) {
        Administrator admin = findById(id);

        if (id.equals(currentAdminId)) {
            throw new BusinessException("administrator.self-delete", "Administrador " + id + " tentou excluir a si mesmo");
        }

        administratorRepository.delete(admin);
        administratorRepository.flush();
    }
}
