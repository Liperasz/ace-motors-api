package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.payment.PaymentRequest;
import io.github.liperasz.acemotors.dto.payment.PaymentResponse;
import io.github.liperasz.acemotors.entity.Payment;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

// Pagamentos do cliente logado (RF12, simulado). Pedido ou pagamento de outro cliente -> 404
@Tag(name = "Cliente - Pagamentos", description = "Pagamento simulado dos pedidos do cliente logado (RF12)")
@PreAuthorize("hasAuthority('ROLE_PAY_ORDER')")
@RestController
@RequestMapping("/me")
public class ClientPaymentController {

    private final PaymentService paymentService;

    private final CurrentUser currentUser;

    public ClientPaymentController (PaymentService paymentService, CurrentUser currentUser) {
        this.paymentService = paymentService;
        this.currentUser = currentUser;
    }

    // Pagar um pedido -> 201 + Location: /me/payments/{id}
    @Operation(summary = "Pagar pedido (cartão ou PIX)")
    @PostMapping("/orders/{orderId}/payments")
    public ResponseEntity<PaymentResponse> pay(@PathVariable Long orderId, @Valid @RequestBody PaymentRequest request) {
        Payment payment = paymentService.pay(currentUser.personId(), orderId, request);

        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/me/payments/{id}")
                .buildAndExpand(payment.getId())
                .toUri();

        return ResponseEntity.created(location).body(PaymentResponse.from(payment));
    }

    // Tentativas de pagamento de um pedido do cliente
    @Operation(summary = "Tentativas de pagamento de um pedido meu")
    @GetMapping("/orders/{orderId}/payments")
    public Page<PaymentResponse> findByOrder(@PathVariable Long orderId, Pageable pageable) {
        return paymentService.findByClientOrder(currentUser.personId(), orderId, pageable).map(PaymentResponse::from);
    }

    @Operation(summary = "Buscar um pagamento meu")
    @GetMapping("/payments/{id}")
    public PaymentResponse findById(@PathVariable Long id) {
        return PaymentResponse.from(paymentService.findByClient(currentUser.personId(), id));
    }

    // Simula o banco confirmando o PIX
    @Operation(summary = "Simular a confirmação do PIX pelo banco")
    @PostMapping("/payments/{id}/confirm")
    public PaymentResponse confirmPix(@PathVariable Long id) {
        return PaymentResponse.from(paymentService.confirmPix(currentUser.personId(), id));
    }

    // Cancela um PIX que ainda não foi pago, liberando o pedido para outra forma de pagamento
    @Operation(summary = "Cancelar PIX pendente")
    @PostMapping("/payments/{id}/cancel")
    public PaymentResponse cancelPix(@PathVariable Long id) {
        return PaymentResponse.from(paymentService.cancelPix(currentUser.personId(), id));
    }
}
