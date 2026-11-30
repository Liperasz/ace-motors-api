package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.payment.PaymentResponse;
import io.github.liperasz.acemotors.dto.payment.PaymentStatusHistoryResponse;
import io.github.liperasz.acemotors.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

// Pagamentos vistos pelo administrador (qualquer pedido). O cliente paga e consulta em /me/... (ClientPaymentController)
@Tag(name = "Admin - Pagamentos", description = "Pagamentos de qualquer pedido")
@RestController
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController (PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    // Tentativas de pagamento de um pedido
    @PreAuthorize("hasAuthority('ROLE_SEARCH_PAYMENT')")
    @Operation(summary = "Tentativas de pagamento de um pedido")
    @GetMapping("/orders/{orderId}/payments")
    public Page<PaymentResponse> findByOrder(@PathVariable Long orderId, Pageable pageable) {
        return paymentService.findByOrder(orderId, pageable).map(PaymentResponse::from);
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_PAYMENT')")
    @Operation(summary = "Buscar pagamento")
    @GetMapping("/payments/{id}")
    public PaymentResponse findById(@PathVariable Long id) {
        return PaymentResponse.from(paymentService.findById(id));
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_PAYMENT')")
    @Operation(summary = "Histórico de status do pagamento")
    @GetMapping("/payments/{id}/status-history")
    public Page<PaymentStatusHistoryResponse> findStatusHistory(@PathVariable Long id, Pageable pageable) {
        return paymentService.findStatusHistory(id, pageable).map(PaymentStatusHistoryResponse::from);
    }
}
