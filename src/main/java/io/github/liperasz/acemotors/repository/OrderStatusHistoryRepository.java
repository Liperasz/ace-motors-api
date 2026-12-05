package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.OrderStatusHistory;
import io.github.liperasz.acemotors.enums.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Long> {

    Page<OrderStatusHistory> findByOrderIdOrderByUpdateTimeDescIdDesc(Long orderId, Pageable pageable);

    // Linha do tempo do pedido (o id desempata mudanças no mesmo instante, como o pedido de total zero)
    List<OrderStatusHistory> findByOrderIdOrderByUpdateTimeAscIdAsc(Long orderId);

    // Primeira vez que o pedido chegou a um status (ex: a entrega, mesmo depois de uma devolução recusada)
    Optional<OrderStatusHistory> findFirstByOrderIdAndNewStatusOrderByUpdateTimeAsc(Long orderId, OrderStatus status);
}
