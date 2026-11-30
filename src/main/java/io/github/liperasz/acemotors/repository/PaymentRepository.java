package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Payment;
import io.github.liperasz.acemotors.enums.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Page<Payment> findByOrderIdOrderByCreatedAtDesc(Long orderId, Pageable pageable);

    // Pagamento visto pelo cliente: só encontra se o pedido for dele
    Optional<Payment> findByIdAndOrderClientId(Long id, Long clientId);

    List<Payment> findByOrderIdAndStatus(Long orderId, PaymentStatus status);

    boolean existsByOrderIdAndStatus(Long orderId, PaymentStatus status);

    // Forma de pagamento salva que já foi usada (não pode ser apagada: o pagamento aponta para ela)
    boolean existsByPaymentMethodId(Long paymentMethodId);
}
