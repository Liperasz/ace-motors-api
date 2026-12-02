package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.enums.ClientStatus;
import io.github.liperasz.acemotors.enums.OrderStatus;
import io.github.liperasz.acemotors.repository.client.ClientRepositoryQuery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ClientRepository extends JpaRepository<Client, Long>, ClientRepositoryQuery {

    // Contas desativadas há mais tempo que o prazo e que ainda não foram anonimizadas
    List<Client> findByStatusAndAnonymizedAtIsNullAndDeactivatedAtBefore(ClientStatus status, Instant limit);

    // Contas bloqueadas antes do limite (data do último bloqueio no histórico), ainda não anonimizadas e sem
    // pedido pago ou enviado em andamento
    @Query("""
            select c.id from Client c
            where c.status = io.github.liperasz.acemotors.enums.ClientStatus.BLOCKED and c.anonymizedAt is null
              and (select max(h.updateTime) from ClientStatusHistory h
                   where h.client = c
                     and h.newStatus = io.github.liperasz.acemotors.enums.ClientStatus.BLOCKED) < :limit
              and not exists (select o.id from Orders o where o.client = c and o.status in :inProgress)""")
    List<Long> findBlockedIdsToAnonymize(Instant limit, Collection<OrderStatus> inProgress);

    // Trava a conta até o fim da transação (desativações simultâneas da mesma conta viram uma só)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Client c where c.id = :id")
    Optional<Client> findByIdForUpdate(Long id);
}
