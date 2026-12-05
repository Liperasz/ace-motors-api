package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.client.ClientCreateRequest;
import io.github.liperasz.acemotors.dto.client.ClientStatusRequest;
import io.github.liperasz.acemotors.dto.me.ProfileUpdateRequest;
import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.entity.ClientStatusHistory;
import io.github.liperasz.acemotors.enums.ClientStatus;
import io.github.liperasz.acemotors.enums.PermissionProfile;
import io.github.liperasz.acemotors.repository.*;
import io.github.liperasz.acemotors.repository.filter.ClientFilter;
import io.github.liperasz.acemotors.security.SessionService;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import io.github.liperasz.acemotors.util.PageableUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;

@Service
public class ClientService {

    private static final Logger log = LoggerFactory.getLogger(ClientService.class);

    private final ClientRepository clientRepository;

    private final ClientStatusHistoryRepository historyRepository;

    private final PersonService personService;

    private final AdministratorService administratorService;

    private final PasswordEncoder passwordEncoder;

    private final PermissionRepository permissionRepository;

    private final SessionService sessionService;

    public ClientService (ClientRepository clientRepository, ClientStatusHistoryRepository historyRepository,
                          PersonService personService, AdministratorService administratorService,
                          PasswordEncoder passwordEncoder, PermissionRepository permissionRepository,
                          SessionService sessionService) {
        this.clientRepository = clientRepository;
        this.historyRepository = historyRepository;
        this.personService = personService;
        this.administratorService = administratorService;
        this.passwordEncoder = passwordEncoder;
        this.permissionRepository = permissionRepository;
        this.sessionService = sessionService;
    }

    public Page<Client> filter(ClientFilter filter, Pageable pageable) {
        return clientRepository.filter(filter, pageable);
    }

    public Client findById(Long id) {
        return clientRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", id));
    }

    // Regra de negócio: só cliente ativo pode comprar, favoritar, avaliar etc.
    // (a conta desativada ainda faz login, para poder reativar, mas não compra)
    public Client findActive(Long id) {
        Client client = findById(id);

        if (client.getStatus() == ClientStatus.BLOCKED) {
            throw new BusinessException("client.blocked", "Cliente " + id + " está bloqueado");
        }
        if (client.getStatus() != ClientStatus.ACTIVE) {
            throw new BusinessException("client.inactive", "Cliente " + id + " está inativo");
        }

        return client;
    }

    @Transactional
    public Client create(ClientCreateRequest request) {
        String email = PersonService.normalizeEmail(request.email());
        personService.validateUniqueEmail(email, null);

        Client client = new Client();
        client.setName(request.name());
        client.setEmail(email);
        // Nunca em texto puro: só o hash BCrypt vai para o banco
        client.setPasswordHash(passwordEncoder.encode(request.password()));
        // Todo cliente novo recebe as permissões de cliente (comprar, favoritar, avaliar...)
        client.setPermissions(new HashSet<>(permissionRepository.findByProfile(PermissionProfile.CLIENT)));

        return clientRepository.save(client);
    }

    @Transactional
    public Client update(Long id, ProfileUpdateRequest request) {
        Client client = findById(id);
        String email = PersonService.normalizeEmail(request.email());
        personService.validateUniqueEmail(email, id);

        client.setName(request.name());
        client.setEmail(email);

        return clientRepository.save(client);
    }

    // Atualização parcial feita pelo administrador: bloqueia (BLOCKED) ou ativa (ACTIVE) o cliente.
    // INACTIVE é só do próprio cliente (DELETE /me), que tem o prazo para voltar atrás
    @Transactional
    public Client changeStatus(Long id, ClientStatusRequest request, Long adminId) {
        Client client = findById(id);

        if (client.getAnonymizedAt() != null) {
            throw new BusinessException("client.anonymized", "Cliente " + id + " teve os dados anonimizados");
        }
        if (request.status() == ClientStatus.INACTIVE) {
            throw new BusinessException("client.status-not-allowed", "Só o próprio cliente desativa a conta");
        }
        if (client.getStatus() == request.status()) {
            throw new BusinessException("status.unchanged", "O cliente já está com status " + request.status());
        }
        // A desativação é um pedido de exclusão do titular: só ele desfaz (reativando dentro do prazo)
        if (client.getStatus() == ClientStatus.INACTIVE) {
            throw new BusinessException("client.deactivated-by-owner",
                    "Cliente " + id + " desativou a própria conta; só ele pode reativar");
        }

        recordStatus(client, request.status(), administratorService.findForAction(adminId), request.notes());

        // Ativado pelo administrador: a desativação feita antes pelo cliente deixa de contar
        if (request.status() == ClientStatus.ACTIVE) {
            client.setDeactivatedAt(null);
        }

        // Bloqueado: as sessões abertas terminam (o access token que sobrar vale no máximo 15 minutos)
        if (request.status() == ClientStatus.BLOCKED) {
            sessionService.revokeAll(id);
            log.info("Cliente {} bloqueado pelo administrador {}", id, adminId);
        }

        return clientRepository.save(client);
    }

    // Muda o status e grava no histórico (admin = null quando foi o próprio cliente ou o sistema)
    public void recordStatus(Client client, ClientStatus newStatus, Administrator admin, String notes) {
        ClientStatusHistory history = new ClientStatusHistory();
        history.setClient(client);
        history.setChangedBy(admin);
        history.setPreviousStatus(client.getStatus());
        history.setNewStatus(newStatus);
        history.setUpdateNotes(notes);
        historyRepository.save(history);

        client.setStatus(newStatus);
    }

    public Page<ClientStatusHistory> findStatusHistory(Long id, Pageable pageable) {
        findById(id);
        return historyRepository.findByClientIdOrderByUpdateTimeDescIdDesc(id, PageableUtils.fixedOrder(pageable));
    }
}
