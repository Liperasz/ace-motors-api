package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.order.OrderResponse;
import io.github.liperasz.acemotors.dto.order.OrderStatusHistoryResponse;
import io.github.liperasz.acemotors.dto.order.OrderStatusRequest;
import io.github.liperasz.acemotors.dto.order.OrderSummary;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

// Visão geral dos pedidos (área administrativa)
@Tag(name = "Admin - Pedidos", description = "Todos os pedidos")
@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;

    private final CurrentUser currentUser;

    public OrderController (OrderService orderService, CurrentUser currentUser) {
        this.orderService = orderService;
        this.currentUser = currentUser;
    }

    // GET /orders?clientId=&status=&from=2026-11-01&to=2026-11-30&page=&size=&sort=
    @PreAuthorize("hasAuthority('ROLE_SEARCH_ORDER')")
    @Operation(summary = "Listar pedidos com filtros")
    @GetMapping
    public Page<OrderSummary> filter(OrderFilter filter,
                                      @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return orderService.filter(filter, pageable).map(OrderSummary::from);
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_ORDER')")
    @Operation(summary = "Buscar pedido")
    @GetMapping("/{id}")
    public OrderResponse findById(@PathVariable Long id) {
        return OrderResponse.from(orderService.findById(id));
    }

    // Atualização parcial: só o status, respeitando as transições permitidas
    @PreAuthorize("hasAuthority('ROLE_UPDATE_ORDER_STATUS')")
    @Operation(summary = "Mudar o status do pedido")
    @PutMapping("/{id}/status")
    public OrderResponse changeStatus(@PathVariable Long id, @Valid @RequestBody OrderStatusRequest request) {
        return OrderResponse.from(orderService.changeStatus(id, request, currentUser.personId()));
    }

    @PreAuthorize("hasAuthority('ROLE_SEARCH_ORDER')")
    @Operation(summary = "Histórico de status do pedido")
    @GetMapping("/{id}/status-history")
    public Page<OrderStatusHistoryResponse> findStatusHistory(@PathVariable Long id, Pageable pageable) {
        return orderService.findStatusHistory(id, pageable).map(OrderStatusHistoryResponse::from);
    }
}
