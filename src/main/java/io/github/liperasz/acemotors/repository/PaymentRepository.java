package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Payment;
import io.github.liperasz.acemotors.enums.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Page<Payment> findByOrderIdOrderByCreatedAtDescIdDesc(Long orderId, Pageable pageable);

    // Pagamento visto pelo cliente: só encontra se o pedido for dele
    Optional<Payment> findByIdAndOrderClientId(Long id, Long clientId);

    List<Payment> findByOrderIdAndStatus(Long orderId, PaymentStatus status);

    boolean existsByOrderIdAndStatus(Long orderId, PaymentStatus status);

    // Forma de pagamento salva que já foi usada (não pode ser apagada: o pagamento aponta para ela)
    boolean existsByPaymentMethodId(Long paymentMethodId);

    // Só o id do pedido, sem carregar o pagamento: o pedido é travado antes de o pagamento ser lido
    @Query("select p.order.id from Payment p where p.id = :id")
    Optional<Long> findOrderIdById(Long id);
}
