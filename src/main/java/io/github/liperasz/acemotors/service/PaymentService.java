package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.payment.PaymentRequest;
import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.entity.Orders;
import io.github.liperasz.acemotors.entity.Payment;
import io.github.liperasz.acemotors.entity.PaymentStatusHistory;
import io.github.liperasz.acemotors.entity.SavedPaymentMethod;
import io.github.liperasz.acemotors.enums.OrderStatus;
import io.github.liperasz.acemotors.enums.PaymentMethod;
import io.github.liperasz.acemotors.enums.PaymentStatus;
import io.github.liperasz.acemotors.repository.PaymentRepository;
import io.github.liperasz.acemotors.repository.PaymentStatusHistoryRepository;
import io.github.liperasz.acemotors.repository.SavedPaymentMethodRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import io.github.liperasz.acemotors.util.CardUtils;
import io.github.liperasz.acemotors.util.PageableUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

// Pagamentos simulados: nenhuma comunicação com banco/operadora real
@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;

    private final PaymentStatusHistoryRepository historyRepository;

    private final OrderService orderService;

    private final ClientService clientService;

    private final SavedPaymentMethodRepository savedPaymentMethodRepository;

    private final AdministratorService administratorService;

    public PaymentService (PaymentRepository paymentRepository, PaymentStatusHistoryRepository historyRepository,
                           OrderService orderService, ClientService clientService,
                           SavedPaymentMethodRepository savedPaymentMethodRepository,
                           AdministratorService administratorService) {
        this.paymentRepository = paymentRepository;
        this.historyRepository = historyRepository;
        this.orderService = orderService;
        this.clientService = clientService;
        this.savedPaymentMethodRepository = savedPaymentMethodRepository;
        this.administratorService = administratorService;
    }

    public Payment findById(Long id) {
        return paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento", id));
    }

    public Page<Payment> findByOrder(Long orderId, Pageable pageable) {
        orderService.findById(orderId);
        return paymentRepository.findByOrderIdOrderByCreatedAtDescIdDesc(orderId, PageableUtils.fixedOrder(pageable));
    }

    // Visão do cliente: pedido ou pagamento de outro cliente responde como se não existisse (404)
    public Page<Payment> findByClientOrder(Long clientId, Long orderId, Pageable pageable) {
        orderService.findByClient(clientId, orderId);
        return paymentRepository.findByOrderIdOrderByCreatedAtDescIdDesc(orderId, PageableUtils.fixedOrder(pageable));
    }

    public Payment findByClient(Long clientId, Long id) {
        return paymentRepository.findByIdAndOrderClientId(id, clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento", id));
    }

    public Page<PaymentStatusHistory> findStatusHistory(Long id, Pageable pageable) {
        findById(id);
        return historyRepository.findByPaymentIdOrderByUpdateTimeDescIdDesc(id, PageableUtils.fixedOrder(pageable));
    }

    // Cria uma tentativa de pagamento para o pedido.
    // PIX: fica PENDING até ser confirmado. Cartão: já sai APPROVED (número válido) ou DECLINED
    @Transactional
    public Payment pay(Long clientId, Long orderId, PaymentRequest request) {
        Orders order = orderService.findByClientForUpdate(clientId, orderId);
        clientService.findActive(clientId);

        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new BusinessException("payment.order-not-awaiting",
                    "Pedido " + orderId + " está com status " + order.getStatus());
        }
        orderService.checkPaymentDeadline(order);

        // Um PIX pendente precisa ser confirmado antes de outra tentativa
        if (paymentRepository.existsByOrderIdAndStatus(orderId, PaymentStatus.PENDING)) {
            throw new BusinessException("payment.pending-exists", "Pedido " + orderId + " já tem pagamento pendente");
        }

        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setMethod(request.method());
        payment.setAmount(order.getTotal());

        if (request.savedPaymentMethodId() != null) {
            // A forma salva precisa ser do dono do pedido
            SavedPaymentMethod saved = savedPaymentMethodRepository
                    .findByIdAndClientId(request.savedPaymentMethodId(), order.getClient().getId())
                    .orElseThrow(() -> new BusinessException("payment.saved-method-invalid",
                            "Forma de pagamento " + request.savedPaymentMethodId() + " não é do cliente do pedido"));

            if (saved.getType() != request.method()) {
                throw new BusinessException("payment.method-mismatch",
                        "Forma salva é " + saved.getType() + ", mas o pagamento é " + request.method());
            }
            payment.setPaymentMethod(saved);
        }

        if (request.method() == PaymentMethod.PIX) {
            payment.setStatus(PaymentStatus.PENDING);
            payment.setTransactionCode(fakePixCode(order));
        } else {
            payment.setStatus(simulateCard(request) ? PaymentStatus.APPROVED : PaymentStatus.DECLINED);
            payment.setTransactionCode("CARD-" + UUID.randomUUID());
        }

        paymentRepository.save(payment);
        saveHistory(payment, null, payment.getStatus(), null);

        if (payment.getStatus() == PaymentStatus.APPROVED) {
            orderService.changeStatus(order, OrderStatus.PAID, null, "Pagamento aprovado (cartão)");
        }

        return payment;
    }

    // O administrador confirma que o PIX caiu na conta (o pagamento é simulado: não há aviso de um banco real).
    // O cliente não confirma o próprio PIX: senão o pedido ficaria pago sem pagamento nenhum
    @Transactional
    public Payment confirmPix(Long id, Long adminId) {
        Administrator admin = administratorService.findForAction(adminId);

        // Pedido travado antes de o pagamento ser lido, como no cancelamento (ver findPendingPix)
        Long orderId = paymentRepository.findOrderIdById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento", id));
        orderService.findByIdForUpdate(orderId);

        Payment payment = checkPendingPix(findById(id));
        orderService.checkPaymentDeadline(payment.getOrder());

        saveHistory(payment, PaymentStatus.PENDING, PaymentStatus.APPROVED, admin);
        payment.setStatus(PaymentStatus.APPROVED);
        paymentRepository.save(payment);

        orderService.changeStatus(payment.getOrder(), OrderStatus.PAID, admin, "Pagamento aprovado (PIX)");
        return payment;
    }

    // O cliente desistiu do PIX: o pagamento fica DECLINED e o pedido volta a aceitar outra tentativa
    @Transactional
    public Payment cancelPix(Long clientId, Long id) {
        Payment payment = findPendingPix(clientId, id);

        saveHistory(payment, PaymentStatus.PENDING, PaymentStatus.DECLINED, null);
        payment.setStatus(PaymentStatus.DECLINED);
        return paymentRepository.save(payment);
    }

    // O pedido é travado antes de o pagamento ser lido: confirmar e cancelar ao mesmo tempo (o PIX ou o pedido)
    // acontecem um depois do outro, e o segundo já vê o status deixado pelo primeiro
    private Payment findPendingPix(Long clientId, Long id) {
        Long orderId = paymentRepository.findOrderIdById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento", id));
        orderService.findByClientForUpdate(clientId, orderId);

        return checkPendingPix(findByClient(clientId, id));
    }

    private Payment checkPendingPix(Payment payment) {

        if (payment.getMethod() != PaymentMethod.PIX || payment.getStatus() != PaymentStatus.PENDING) {
            throw new BusinessException("payment.not-pending-pix",
                    "Pagamento " + payment.getId() + " não é um PIX pendente");
        }

        return payment;
    }

    // Cartão salvo: considerado válido (foi validado no cadastro).
    // Cartão digitado: obrigatório e aprovado só se passar no algoritmo de Luhn
    private boolean simulateCard(PaymentRequest request) {
        if (request.savedPaymentMethodId() != null) {
            return true;
        }

        if (request.cardNumber() == null || request.cardNumber().isBlank()) {
            throw new BusinessException("payment.card-required", "Informe cardNumber ou savedPaymentMethodId");
        }

        return CardUtils.isValidCardNumber(request.cardNumber());
    }

    // Código "copia e cola" fictício (só imita o formato de um PIX real)
    private String fakePixCode(Orders order) {
        return "00020126580014BR.GOV.BCB.PIX0136" + UUID.randomUUID()
                + "5204000053039865406" + order.getTotal() + "5802BR5910ACE MOTORS6009CASCAVEL6304ABCD";
    }

    private void saveHistory(Payment payment, PaymentStatus previous, PaymentStatus next, Administrator admin) {
        PaymentStatusHistory history = new PaymentStatusHistory();
        history.setPayment(payment);
        history.setChangedBy(admin);
        history.setPreviousStatus(previous);
        history.setNewStatus(next);
        historyRepository.save(history);
    }
}
