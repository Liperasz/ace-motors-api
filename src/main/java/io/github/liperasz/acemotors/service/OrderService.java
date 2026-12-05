package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.order.CheckoutRequest;
import io.github.liperasz.acemotors.dto.order.OrderStatusRequest;
import io.github.liperasz.acemotors.entity.*;
import io.github.liperasz.acemotors.enums.OrderStatus;
import io.github.liperasz.acemotors.enums.PaymentStatus;
import io.github.liperasz.acemotors.repository.AddressRepository;
import io.github.liperasz.acemotors.repository.CartItemRepository;
import io.github.liperasz.acemotors.repository.CartRepository;
import io.github.liperasz.acemotors.repository.OrderRepository;
import io.github.liperasz.acemotors.repository.OrderStatusHistoryRepository;
import io.github.liperasz.acemotors.repository.PaymentRepository;
import io.github.liperasz.acemotors.repository.PaymentStatusHistoryRepository;
import io.github.liperasz.acemotors.repository.filter.OrderFilter;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import io.github.liperasz.acemotors.util.PageableUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class OrderService {

    // Para quais status cada status pode ir. SHIPPED → CANCELLED é o extravio ou a recusa na entrega (com estorno);
    // a devolução é pedida pelo cliente e aprovada (RETURNED) ou recusada (volta a DELIVERED) pelo administrador
    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS = Map.of(
            OrderStatus.AWAITING_PAYMENT, Set.of(OrderStatus.PAID, OrderStatus.CANCELLED),
            OrderStatus.PAID, Set.of(OrderStatus.SHIPPED, OrderStatus.CANCELLED),
            OrderStatus.SHIPPED, Set.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED),
            OrderStatus.DELIVERED, Set.of(OrderStatus.RETURN_REQUESTED),
            OrderStatus.RETURN_REQUESTED, Set.of(OrderStatus.RETURNED, OrderStatus.DELIVERED),
            OrderStatus.RETURNED, Set.of(),
            OrderStatus.CANCELLED, Set.of()
    );

    // Maior valor que cabe nas colunas DECIMAL(12,2) do pedido
    private static final BigDecimal MAX_ORDER_VALUE = new BigDecimal("9999999999.99");

    // Pedidos que já deram baixa no estoque
    private static final Set<OrderStatus> PAID_STATUSES = Set.of(OrderStatus.PAID, OrderStatus.SHIPPED);

    // Prazo de arrependimento depois da entrega (Código de Defesa do Consumidor)
    private static final int RETURN_DAYS = 7;

    private final OrderRepository orderRepository;

    private final OrderStatusHistoryRepository historyRepository;

    private final CartRepository cartRepository;

    private final CartItemRepository cartItemRepository;

    private final AddressRepository addressRepository;

    private final ClientService clientService;

    private final ProductService productService;

    private final CouponService couponService;

    private final AdministratorService administratorService;

    private final PaymentRepository paymentRepository;

    private final PaymentStatusHistoryRepository paymentHistoryRepository;

    private final long paymentDeadlineMinutes;

    public OrderService (OrderRepository orderRepository, OrderStatusHistoryRepository historyRepository,
                         CartRepository cartRepository, CartItemRepository cartItemRepository,
                         AddressRepository addressRepository, ClientService clientService,
                         ProductService productService, CouponService couponService,
                         AdministratorService administratorService, PaymentRepository paymentRepository,
                         PaymentStatusHistoryRepository paymentHistoryRepository,
                         @Value("${app.order.payment-deadline-minutes}") long paymentDeadlineMinutes) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.addressRepository = addressRepository;
        this.clientService = clientService;
        this.productService = productService;
        this.couponService = couponService;
        this.administratorService = administratorService;
        this.paymentRepository = paymentRepository;
        this.paymentHistoryRepository = paymentHistoryRepository;
        this.paymentDeadlineMinutes = paymentDeadlineMinutes;
    }

    public Page<Orders> filter(OrderFilter filter, Pageable pageable) {
        return orderRepository.filter(filter, pageable);
    }

    // Histórico de pedidos de um cliente (mesma pesquisa, com o cliente fixo)
    public Page<Orders> findByClient(Long clientId, OrderFilter filter, Pageable pageable) {
        clientService.findById(clientId);
        filter.setClientId(clientId);
        return orderRepository.filter(filter, pageable);
    }

    public Orders findById(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", id));
    }

    // Pedido visto pelo próprio cliente: se for de outro cliente, responde como se não existisse
    public Orders findByClient(Long clientId, Long id) {
        return orderRepository.findByIdAndClientId(id, clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", id));
    }

    // Busca já travando o pedido até o fim da transação (tem que ser a primeira leitura dele na transação,
    // senão a versão já carregada na memória é reaproveitada sem conferir o banco)
    public Orders findByIdForUpdate(Long id) {
        return orderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", id));
    }

    public Orders findByClientForUpdate(Long clientId, Long id) {
        Orders order = findByIdForUpdate(id);

        if (!order.getClient().getId().equals(clientId)) {
            throw new ResourceNotFoundException("Pedido", id);
        }

        return order;
    }

    // Finalização da compra: transforma itens do carrinho em um pedido.
    // @Transactional: se qualquer regra falhar, nada é salvo (nem pedido, nem uso do cupom, nem remoção do carrinho)
    @Transactional
    public Orders checkout(Long clientId, CheckoutRequest request) {
        Client client = clientService.findActive(clientId);

        Address address = addressRepository.findByIdAndPersonIdAndActiveTrue(request.addressId(), clientId)
                .orElseThrow(() -> new BusinessException("order.address-invalid",
                        "Endereço " + request.addressId() + " não pertence ao cliente ou está inativo"));

        List<CartItem> cartItems = findItemsToBuy(clientId, request.cartItemIds());

        Orders order = new Orders();
        order.setClient(client);
        order.setAddress(address);
        order.setStatus(OrderStatus.AWAITING_PAYMENT);

        // Cada item guarda o preço do momento da compra
        BigDecimal subtotal = BigDecimal.ZERO;
        for (CartItem cartItem : cartItems) {
            Product product = productService.findAvailable(cartItem.getProduct().getId());

            // A baixa só acontece no pagamento; aqui o checkout só recusa o que já não cabe no estoque
            if (product.getStockQuantity() != null && cartItem.getQuantity() > product.getStockQuantity()) {
                throw new BusinessException("product.insufficient-stock",
                        "Produto " + product.getId() + " tem " + product.getStockQuantity() + " unidade(s) em estoque");
            }
            BigDecimal itemSubtotal = product.getPrice().multiply(BigDecimal.valueOf(cartItem.getQuantity()));

            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProduct(product);
            item.setQuantity(cartItem.getQuantity());
            item.setUnitPrice(product.getPrice());
            item.setSubtotal(itemSubtotal);
            order.getItems().add(item);

            subtotal = subtotal.add(itemSubtotal);
        }

        // Cupom (opcional): valida, calcula o desconto e conta mais um uso
        BigDecimal discount = BigDecimal.ZERO;
        if (request.couponCode() != null && !request.couponCode().isBlank()) {
            Coupon coupon = couponService.findValidForUse(request.couponCode());
            discount = couponService.calculateDiscount(coupon, subtotal);
            couponService.registerUse(coupon);
            order.setCoupon(coupon);
        }

        // Teto das colunas DECIMAL(12,2) do pedido: acima disso o banco recusaria com um erro genérico
        if (subtotal.compareTo(MAX_ORDER_VALUE) > 0) {
            throw new BusinessException("order.total-too-large",
                    "Subtotal " + subtotal + " passa do máximo de " + MAX_ORDER_VALUE);
        }

        order.setSubtotal(subtotal);
        order.setDiscount(discount);
        order.setTotal(subtotal.subtract(discount));

        // O preço mudou entre a tela do cliente e o checkout: a exceção desfaz tudo (pedido, cupom, carrinho)
        if (request.expectedTotal() != null && request.expectedTotal().compareTo(order.getTotal()) != 0) {
            throw new BusinessException("order.price-changed",
                    "Total calculado: " + order.getTotal() + " (esperado: " + request.expectedTotal() + ")",
                    HttpStatus.CONFLICT);
        }

        // Snapshot: cópia do endereço e do total, que não muda mesmo se o cliente editar o endereço depois
        OrderSnapshot snapshot = new OrderSnapshot();
        snapshot.setOrder(order);
        snapshot.setAddressSnapshot(formatAddress(address));
        snapshot.setTotalSnapshot(order.getTotal());
        order.setSnapshot(snapshot);

        orderRepository.save(order);
        saveHistory(order, null, OrderStatus.AWAITING_PAYMENT, null, "Pedido criado");

        // Cupom cobriu o valor inteiro: não há o que pagar, então o pedido já sai pago
        if (order.getTotal().signum() == 0) {
            changeStatus(order, OrderStatus.PAID, null, "Pedido sem valor a pagar");
        }

        // Os itens comprados saem do carrinho
        cartItemRepository.deleteAll(cartItems);

        return order;
    }

    // Mudança de status feita por um administrador
    @Transactional
    public Orders changeStatus(Long id, OrderStatusRequest request, Long adminId) {
        Orders order = findByIdForUpdate(id);

        // PAID só acontece por pagamento aprovado; à mão, o pedido ficaria pago sem pagamento
        if (request.status() == OrderStatus.PAID && order.getStatus() != OrderStatus.PAID) {
            throw new BusinessException("order.paid-only-by-payment",
                    "Pedido " + id + " só passa para PAID por um pagamento aprovado");
        }

        // A devolução só é aberta pelo cliente, dentro do prazo (requestReturn)
        if (request.status() == OrderStatus.RETURN_REQUESTED && order.getStatus() != OrderStatus.RETURN_REQUESTED) {
            throw new BusinessException("order.invalid-transition",
                    "Pedido " + id + " só vai para RETURN_REQUESTED a pedido do cliente");
        }

        Administrator admin = administratorService.findForAction(adminId);
        return changeStatus(order, request.status(), admin, request.notes());
    }

    // O cliente só desiste enquanto não pagou; depois disso, o cancelamento é com o administrador.
    // O cancelamento em si (devolver o cupom, recusar o PIX pendente) é o mesmo do administrador
    @Transactional
    public Orders cancelByClient(Long clientId, Long id) {
        Orders order = findByClientForUpdate(clientId, id);

        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new BusinessException("order.cancel-not-allowed",
                    "Pedido " + id + " está com status " + order.getStatus());
        }

        return changeStatus(order, OrderStatus.CANCELLED, null, "Cancelado pelo cliente");
    }

    // Arrependimento: o cliente pede a devolução até 7 dias depois da entrega. O estorno só acontece quando o
    // administrador aprova; o prazo conta da primeira entrega (uma devolução recusada não reabre o prazo)
    @Transactional
    public Orders requestReturn(Long clientId, Long id, String reason) {
        Orders order = findByClientForUpdate(clientId, id);

        if (order.getStatus() != OrderStatus.DELIVERED) {
            throw new BusinessException("order.return-not-allowed",
                    "Pedido " + id + " está com status " + order.getStatus());
        }

        Instant deliveredAt = historyRepository
                .findFirstByOrderIdAndNewStatusOrderByUpdateTimeAsc(id, OrderStatus.DELIVERED)
                .map(OrderStatusHistory::getUpdateTime)
                .orElseThrow(() -> new BusinessException("order.return-not-allowed",
                        "Pedido " + id + " não tem registro de entrega"));
        Instant deadline = deliveredAt.plus(RETURN_DAYS, ChronoUnit.DAYS);

        if (deadline.isBefore(Instant.now())) {
            throw new BusinessException("order.return-expired", "Prazo de devolução terminou em " + deadline);
        }

        return changeStatus(order, OrderStatus.RETURN_REQUESTED, null, "Devolução pedida: " + reason);
    }

    // Usado também pelo pagamento (mudança automática, admin = null)
    @Transactional
    public Orders changeStatus(Orders order, OrderStatus newStatus, Administrator admin, String notes) {
        OrderStatus current = order.getStatus();

        if (current == newStatus) {
            throw new BusinessException("status.unchanged", "Pedido " + order.getId() + " já está " + current);
        }

        if (!ALLOWED_TRANSITIONS.get(current).contains(newStatus)) {
            throw new BusinessException("order.invalid-transition",
                    "Pedido não pode ir de " + current + " para " + newStatus);
        }

        if (newStatus == OrderStatus.CANCELLED) {
            // Pedido cancelado devolve o uso do cupom
            if (order.getCoupon() != null) {
                couponService.releaseUse(order.getCoupon());
            }

            // Pagamento já aprovado é estornado; PIX pendente é recusado
            updatePayments(order, PaymentStatus.APPROVED, PaymentStatus.REFUNDED, admin);
            updatePayments(order, PaymentStatus.PENDING, PaymentStatus.DECLINED, admin);
        }

        // Devolução aprovada: estorno, mas o uso do cupom não volta (o desconto já foi aproveitado)
        if (newStatus == OrderStatus.RETURNED) {
            updatePayments(order, PaymentStatus.APPROVED, PaymentStatus.REFUNDED, admin);
        }

        // Estoque: baixa quando o pedido é pago; volta quando um pedido pago é cancelado ou devolvido
        if (newStatus == OrderStatus.PAID) {
            productService.decreaseStock(order);
        }
        boolean paidOrderUndone = newStatus == OrderStatus.CANCELLED && PAID_STATUSES.contains(current);
        if (newStatus == OrderStatus.RETURNED || paidOrderUndone) {
            productService.increaseStock(order);
        }

        saveHistory(order, current, newStatus, admin, notes);
        order.setStatus(newStatus);
        return orderRepository.save(order);
    }

    // Pagamento depois do prazo é recusado mesmo que a tarefa agendada ainda não tenha cancelado o pedido
    public void checkPaymentDeadline(Orders order) {

        if (paymentDeadlineOf(order).isBefore(Instant.now())) {
            throw new BusinessException("order.payment-expired",
                    "Prazo de pagamento do pedido " + order.getId() + " terminou em " + paymentDeadlineOf(order));
        }
    }

    // Ids dos pedidos aguardando pagamento com o prazo vencido (usado pela tarefa agendada)
    public List<Long> findOverdueIds() {
        Instant limit = Instant.now().minus(paymentDeadlineMinutes, ChronoUnit.MINUTES);
        return orderRepository.findIdsByStatusAndCreatedAtBefore(OrderStatus.AWAITING_PAYMENT, limit);
    }

    // Cancela o pedido vencido pela mesma rotina do cancelamento manual (cupom devolvido, PIX recusado).
    // Confere de novo com o pedido travado: ele pode ter sido pago ou cancelado desde a busca
    @Transactional
    public void expire(Long id) {
        Orders order = findByIdForUpdate(id);

        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT || !paymentDeadlineOf(order).isBefore(Instant.now())) {
            return;
        }

        changeStatus(order, OrderStatus.CANCELLED, null, "Cancelado: prazo de pagamento vencido");
    }

    public Page<OrderStatusHistory> findStatusHistory(Long id, Pageable pageable) {
        findById(id);
        return historyRepository.findByOrderIdOrderByUpdateTimeDescIdDesc(id, PageableUtils.fixedOrder(pageable));
    }

    // Histórico visto pelo cliente: só dos próprios pedidos (de outro cliente -> 404), em ordem cronológica
    public List<OrderStatusHistory> findStatusHistoryByClient(Long clientId, Long id) {
        findByClient(clientId, id);
        return historyRepository.findByOrderIdOrderByUpdateTimeAscIdAsc(id);
    }

    private Instant paymentDeadlineOf(Orders order) {
        return order.getCreatedAt().plus(paymentDeadlineMinutes, ChronoUnit.MINUTES);
    }

    // Itens do carrinho que vão virar pedido: todos, ou só os ids informados
    private List<CartItem> findItemsToBuy(Long clientId, Set<Long> cartItemIds) {
        Cart cart = cartRepository.findByClientId(clientId)
                .orElseThrow(() -> new BusinessException("order.cart-empty", "Cliente não tem carrinho"));

        List<CartItem> items = cartItemRepository.findByCartIdOrderByCreatedAt(cart.getId());

        if (cartItemIds != null && !cartItemIds.isEmpty()) {
            items = items.stream().filter(item -> cartItemIds.contains(item.getId())).toList();

            if (items.size() != cartItemIds.size()) {
                throw new BusinessException("order.cart-item-invalid",
                        "Um ou mais itens não estão no carrinho do cliente: " + cartItemIds);
            }
        }

        if (items.isEmpty()) {
            throw new BusinessException("order.cart-empty", "Carrinho vazio");
        }

        return items;
    }

    private void updatePayments(Orders order, PaymentStatus from, PaymentStatus to, Administrator admin) {
        for (Payment payment : paymentRepository.findByOrderIdAndStatus(order.getId(), from)) {
            PaymentStatusHistory history = new PaymentStatusHistory();
            history.setPayment(payment);
            history.setChangedBy(admin);
            history.setPreviousStatus(from);
            history.setNewStatus(to);
            paymentHistoryRepository.save(history);

            payment.setStatus(to);
            paymentRepository.save(payment);
        }
    }

    private void saveHistory(Orders order, OrderStatus previous, OrderStatus next, Administrator admin,
                             String notes) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrder(order);
        history.setPreviousStatus(previous);
        history.setNewStatus(next);
        history.setChangedBy(admin);
        history.setUpdateNotes(notes);
        historyRepository.save(history);
    }

    // Ex: "Av. Brasil, 100 - Ap 12 - Centro, Cascavel/PR - CEP 85800-000"
    private String formatAddress(Address a) {
        String complement = a.getComplement() != null && !a.getComplement().isBlank()
                ? " - " + a.getComplement() : "";

        return a.getStreet() + ", " + a.getNumber() + complement + " - " + a.getNeighborhood() + ", "
                + a.getCity() + "/" + a.getState() + " - CEP " + a.getZipCode();
    }
}
