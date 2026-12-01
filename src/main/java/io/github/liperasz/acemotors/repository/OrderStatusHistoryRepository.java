package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.OrderStatusHistory;
import io.github.liperasz.acemotors.enums.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Long> {

    Page<OrderStatusHistory> findByOrderIdOrderByUpdateTimeDesc(Long orderId, Pageable pageable);

    // Primeira vez que o pedido chegou a um status (ex: a entrega, mesmo depois de uma devolução recusada)
    Optional<OrderStatusHistory> findFirstByOrderIdAndNewStatusOrderByUpdateTimeAsc(Long orderId, OrderStatus status);
}
