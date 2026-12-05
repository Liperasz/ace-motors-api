package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.order.CheckoutRequest;
import io.github.liperasz.acemotors.dto.order.ClientOrderStatusHistoryResponse;
import io.github.liperasz.acemotors.dto.order.OrderReturnRequest;
import io.github.liperasz.acemotors.dto.order.OrderResponse;
import io.github.liperasz.acemotors.dto.order.OrderSummary;
import io.github.liperasz.acemotors.entity.Orders;
import io.github.liperasz.acemotors.repository.filter.OrderFilter;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

// Pedidos vistos pelo cliente: checkout, histórico de compras, detalhe e cancelamento
@Tag(name = "Cliente - Pedidos", description = "Checkout, pedidos e cupons do cliente logado")
@PreAuthorize("hasAuthority('ROLE_PLACE_ORDER')")
@RestController
@RequestMapping("/me/orders")
public class ClientOrderController {

    private final OrderService orderService;

    private final CurrentUser currentUser;

    public ClientOrderController (OrderService orderService, CurrentUser currentUser) {
        this.orderService = orderService;
        this.currentUser = currentUser;
    }

    // Histórico de pedidos do cliente: GET /me/orders?status=&from=&to=
    @Operation(summary = "Histórico dos meus pedidos")
    @GetMapping
    public Page<OrderSummary> findAll(OrderFilter filter,
                                      @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return orderService.findByClient(currentUser.personId(), filter, pageable).map(OrderSummary::from);
    }

    // Detalhe de um pedido do cliente (404 se o pedido for de outro cliente)
    @Operation(summary = "Detalhe de um pedido meu")
    @GetMapping("/{orderId}")
    public OrderResponse findById(@PathVariable Long orderId) {
        return OrderResponse.from(orderService.findByClient(currentUser.personId(), orderId));
    }

    // Linha do tempo do pedido (feito, pago, enviado...), sem identificar o administrador que mudou o status
    @Operation(summary = "Histórico de status de um pedido meu")
    @GetMapping("/{orderId}/status-history")
    public List<ClientOrderStatusHistoryResponse> findStatusHistory(@PathVariable Long orderId) {
        return orderService.findStatusHistoryByClient(currentUser.personId(), orderId).stream()
                .map(ClientOrderStatusHistoryResponse::from)
                .toList();
    }

    // O cliente cancela o próprio pedido, só enquanto ele aguarda pagamento
    @Operation(summary = "Cancelar pedido aguardando pagamento")
    @PostMapping("/{orderId}/cancel")
    public OrderResponse cancel(@PathVariable Long orderId) {
        return OrderResponse.from(orderService.cancelByClient(currentUser.personId(), orderId));
    }

    // Arrependimento: pede a devolução de um pedido entregue (até 7 dias depois da entrega)
    @Operation(summary = "Pedir a devolução de um pedido entregue")
    @PostMapping("/{orderId}/return")
    public OrderResponse requestReturn(@PathVariable Long orderId, @Valid @RequestBody OrderReturnRequest request) {
        return OrderResponse.from(orderService.requestReturn(currentUser.personId(), orderId, request.reason()));
    }

    // Checkout. O Location aponta para /me/orders/{id} (onde o pedido é consultado),
    // por isso aqui não dá para usar o ResourceCreatedEvent, que monta a URL a partir da atual
    @Operation(summary = "Finalizar a compra (carrinho inteiro ou itens escolhidos)")
    @PostMapping
    public ResponseEntity<OrderResponse> checkout(@Valid @RequestBody CheckoutRequest request) {
        Orders order = orderService.checkout(currentUser.personId(), request);

        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/me/orders/{id}")
                .buildAndExpand(order.getId())
                .toUri();

        return ResponseEntity.created(location).body(OrderResponse.from(order));
    }
}
