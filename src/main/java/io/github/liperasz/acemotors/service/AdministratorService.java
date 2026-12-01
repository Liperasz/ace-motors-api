package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.administrator.AdministratorCreateRequest;
import io.github.liperasz.acemotors.dto.administrator.AdministratorUpdateRequest;
import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.enums.AdministratorStatus;
import io.github.liperasz.acemotors.enums.PermissionProfile;
import io.github.liperasz.acemotors.repository.AdministratorRepository;
import io.github.liperasz.acemotors.repository.PermissionRepository;
import io.github.liperasz.acemotors.security.SessionService;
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

    private final SessionService sessionService;

    public AdministratorService (AdministratorRepository administratorRepository, PersonService personService,
                                 PasswordEncoder passwordEncoder, PermissionRepository permissionRepository,
                                 SessionService sessionService) {
        this.administratorRepository = administratorRepository;
        this.personService = personService;
        this.passwordEncoder = passwordEncoder;
        this.permissionRepository = permissionRepository;
        this.sessionService = sessionService;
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
    // Desativado: o access token que sobrou (até 15 min) não registra mais nada em nome dele
    public Administrator findForAction(Long adminId) {
        Administrator admin = administratorRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException("administrator.not-found",
                        "Administrador com id " + adminId + " não existe"));

        if (admin.getStatus() != AdministratorStatus.ACTIVE) {
            throw new BusinessException("administrator.disabled", "Administrador " + adminId + " está desativado");
        }

        return admin;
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
        admin.setSuperAdmin(Boolean.TRUE.equals(request.superAdmin()));

        return administratorRepository.save(admin);
    }

    @Transactional
    public Administrator update(Long id, AdministratorUpdateRequest request) {
        Administrator admin = findById(id);
        String email = PersonService.normalizeEmail(request.email());
        personService.validateUniqueEmail(email, id);

        admin.setName(request.name());
        admin.setEmail(email);

        if (request.superAdmin() != null && request.superAdmin() != admin.isSuperAdmin()) {
            if (!request.superAdmin()) {
                checkAnotherSuperAdmin(admin);
            }
            admin.setSuperAdmin(request.superAdmin());
        }

        return administratorRepository.save(admin);
    }

    // A desativação substitui a exclusão: o histórico continua apontando para ele, e as sessões terminam.
    // Ninguém desativa a si mesmo, e o último super administrador ativo não é desativado
    @Transactional
    public void disable(Long id, Long currentAdminId) {
        Administrator admin = findById(id);

        if (id.equals(currentAdminId)) {
            throw new BusinessException("administrator.self-disable", "Administrador " + id + " tentou se desativar");
        }
        if (admin.getStatus() == AdministratorStatus.DISABLED) {
            throw new BusinessException("status.unchanged", "Administrador " + id + " já está desativado");
        }
        if (admin.isSuperAdmin()) {
            checkAnotherSuperAdmin(admin);
        }

        admin.setStatus(AdministratorStatus.DISABLED);
        administratorRepository.save(admin);
        sessionService.revokeAll(id);
    }

    @Transactional
    public Administrator reactivate(Long id) {
        Administrator admin = findById(id);

        if (admin.getStatus() == AdministratorStatus.ACTIVE) {
            throw new BusinessException("status.unchanged", "Administrador " + id + " já está ativo");
        }

        admin.setStatus(AdministratorStatus.ACTIVE);
        return administratorRepository.save(admin);
    }

    private void checkAnotherSuperAdmin(Administrator admin) {

        if (administratorRepository.countBySuperAdminTrueAndStatusAndIdNot(AdministratorStatus.ACTIVE,
                admin.getId()) == 0) {
            throw new BusinessException("administrator.last-super",
                    "Administrador " + admin.getId() + " é o último super administrador ativo");
        }
    }
}
