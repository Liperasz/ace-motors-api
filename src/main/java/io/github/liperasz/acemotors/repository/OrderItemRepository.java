package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.OrderItem;
import io.github.liperasz.acemotors.enums.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    // Item de pedido do próprio cliente (para avaliar)
    Optional<OrderItem> findByIdAndOrderClientId(Long id, Long clientId);

    // Itens que o cliente ainda pode avaliar: pedido dele no status informado (entregue) e sem avaliação nenhuma,
    // nem a removida pela moderação (o item continua avaliado). productId nulo = todos os produtos.
    // Uma consulta só, com o pedido e o produto já carregados, mais recentes primeiro
    @Query("""
            select i from OrderItem i join fetch i.order o join fetch i.product p
            where o.client.id = :clientId and o.status = :status
              and (:productId is null or p.id = :productId)
              and not exists (select r.id from Review r where r.orderItem = i)
            order by o.createdAt desc, i.id""")
    List<OrderItem> findReviewable(Long clientId, Long productId, OrderStatus status);
}
