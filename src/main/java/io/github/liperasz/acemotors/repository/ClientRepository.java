package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.enums.ClientStatus;
import io.github.liperasz.acemotors.repository.client.ClientRepositoryQuery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ClientRepository extends JpaRepository<Client, Long>, ClientRepositoryQuery {

    // Contas desativadas há mais tempo que o prazo e que ainda não foram anonimizadas
    List<Client> findByStatusAndAnonymizedAtIsNullAndDeactivatedAtBefore(ClientStatus status, Instant limit);

    // Trava a conta até o fim da transação (desativações simultâneas da mesma conta viram uma só)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Client c where c.id = :id")
    Optional<Client> findByIdForUpdate(Long id);
}
