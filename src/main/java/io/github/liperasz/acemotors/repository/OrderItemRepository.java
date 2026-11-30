package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    // Item de pedido do próprio cliente (para avaliar)
    Optional<OrderItem> findByIdAndOrderClientId(Long id, Long clientId);
}
