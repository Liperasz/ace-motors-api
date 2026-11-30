package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.enums.ClientStatus;
import io.github.liperasz.acemotors.repository.client.ClientRepositoryQuery;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface ClientRepository extends JpaRepository<Client, Long>, ClientRepositoryQuery {

    // Contas desativadas há mais tempo que o prazo e que ainda não foram anonimizadas
    List<Client> findByStatusAndAnonymizedAtIsNullAndDeactivatedAtBefore(ClientStatus status, Instant limit);
}
