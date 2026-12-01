package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Orders;
import io.github.liperasz.acemotors.enums.OrderStatus;
import io.github.liperasz.acemotors.repository.order.OrderRepositoryQuery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Orders, Long>, OrderRepositoryQuery {

    // Endereço já usado em algum pedido não pode ser apagado de verdade
    boolean existsByAddressId(Long addressId);

    // Pedido de um cliente específico (impede ver ou cancelar o pedido de outro cliente)
    Optional<Orders> findByIdAndClientId(Long id, Long clientId);

    // Pedidos aguardando pagamento criados antes do limite (prazo de pagamento vencido)
    @Query("select o.id from Orders o where o.status = :status and o.createdAt < :limit")
    List<Long> findIdsByStatusAndCreatedAtBefore(OrderStatus status, Instant limit);

    // Trava o pedido até o fim da transação: pagar, confirmar o PIX e cancelar o mesmo pedido ao mesmo tempo
    // passam a acontecer uma depois da outra, cada uma vendo o resultado da anterior
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Orders o where o.id = :id")
    Optional<Orders> findByIdForUpdate(Long id);

    // Mesma trava, para a desativação da conta conferir os pedidos do cliente sem disputa com um pagamento
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Orders o where o.client.id = :clientId and o.status in :statuses")
    List<Orders> findByClientIdAndStatusInForUpdate(Long clientId, Collection<OrderStatus> statuses);
}
