package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.entity.Address;
import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.entity.Orders;
import io.github.liperasz.acemotors.entity.SavedPaymentMethod;
import io.github.liperasz.acemotors.enums.ClientStatus;
import io.github.liperasz.acemotors.enums.OrderStatus;
import io.github.liperasz.acemotors.repository.*;
import io.github.liperasz.acemotors.security.SessionService;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// Ciclo de vida da conta do cliente (LGPD):
// 1. o cliente desativa a conta (DELETE /me) -> INACTIVE; durante o prazo (30 dias) ainda faz login e pode reativar;
// 2. passado o prazo, o login é recusado e a tarefa agendada troca os dados pessoais por dados anônimos.
// Pedidos, pagamentos e avaliações continuam (relatórios e registro fiscal), mas sem ligação com a pessoa
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    // Pedidos que ainda vão ser entregues: a conta só pode ser desativada depois deles
    private static final Set<OrderStatus> IN_PROGRESS = Set.of(OrderStatus.PAID, OrderStatus.SHIPPED);

    // Pedidos que a desativação precisa conferir: os em andamento e os aguardando pagamento (que são cancelados)
    private static final Set<OrderStatus> OPEN = Set.of(OrderStatus.AWAITING_PAYMENT, OrderStatus.PAID,
            OrderStatus.SHIPPED);

    private static final String REMOVED = "Removido";

    private final ClientService clientService;

    private final OrderService orderService;

    private final ClientRepository clientRepository;

    private final OrderRepository orderRepository;

    private final AddressRepository addressRepository;

    private final PhoneRepository phoneRepository;

    private final FavoriteRepository favoriteRepository;

    private final CartRepository cartRepository;

    private final CartItemRepository cartItemRepository;

    private final SavedPaymentMethodRepository savedPaymentMethodRepository;

    private final PaymentRepository paymentRepository;

    private final PasswordRecoveryRepository passwordRecoveryRepository;

    private final EmailConfirmationRepository emailConfirmationRepository;

    private final SessionService sessionService;

    private final PasswordEncoder passwordEncoder;

    private final long gracePeriodDays;

    private final long blockedRetentionDays;

    private final ReviewRepository reviewRepository;

    public AccountService (ClientService clientService, OrderService orderService, ClientRepository clientRepository,
                           OrderRepository orderRepository, AddressRepository addressRepository,
                           PhoneRepository phoneRepository, FavoriteRepository favoriteRepository,
                           CartRepository cartRepository, CartItemRepository cartItemRepository,
                           SavedPaymentMethodRepository savedPaymentMethodRepository,
                           PaymentRepository paymentRepository,
                           PasswordRecoveryRepository passwordRecoveryRepository,
                           EmailConfirmationRepository emailConfirmationRepository, SessionService sessionService,
                           PasswordEncoder passwordEncoder,
                           @Value("${app.account.deletion-grace-days}") long gracePeriodDays,
                           @Value("${app.account.blocked-retention-days}") long blockedRetentionDays,
                           ReviewRepository reviewRepository) {
        this.clientService = clientService;
        this.orderService = orderService;
        this.clientRepository = clientRepository;
        this.orderRepository = orderRepository;
        this.addressRepository = addressRepository;
        this.phoneRepository = phoneRepository;
        this.favoriteRepository = favoriteRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.savedPaymentMethodRepository = savedPaymentMethodRepository;
        this.paymentRepository = paymentRepository;
        this.passwordRecoveryRepository = passwordRecoveryRepository;
        this.emailConfirmationRepository = emailConfirmationRepository;
        this.sessionService = sessionService;
        this.passwordEncoder = passwordEncoder;
        this.gracePeriodDays = gracePeriodDays;
        this.blockedRetentionDays = blockedRetentionDays;
        this.reviewRepository = reviewRepository;
    }

    // O cliente desativa a própria conta. Pedido ainda aguardando pagamento é cancelado (devolve o cupom e recusa o
    // PIX pendente); pedido pago ou a caminho impede a desativação, porque ainda precisa ser entregue
    @Transactional
    public void deactivate(Long clientId) {

        // Conta e pedidos em aberto travados antes de qualquer conferência: um pagamento ao mesmo tempo termina
        // antes (e a desativação vê o pedido pago) ou espera (e encontra o pedido já cancelado)
        Client client = clientRepository.findByIdForUpdate(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", clientId));
        List<Orders> openOrders = orderRepository.findByClientIdAndStatusInForUpdate(clientId, OPEN);

        if (client.getStatus() != ClientStatus.ACTIVE) {
            throw new BusinessException("account.not-active", "Conta do cliente " + clientId + " está " + client.getStatus());
        }
        if (openOrders.stream().anyMatch(order -> IN_PROGRESS.contains(order.getStatus()))) {
            throw new BusinessException("account.orders-in-progress", "Cliente " + clientId + " tem pedido pago ou enviado");
        }

        for (Orders order : openOrders) {
            orderService.changeStatus(order, OrderStatus.CANCELLED, null, "Cancelado: conta desativada pelo cliente");
        }

        clientService.recordStatus(client, ClientStatus.INACTIVE, null, "Conta desativada pelo cliente");
        client.setDeactivatedAt(Instant.now());
        clientRepository.save(client);

        // O frontend faz logout; outras sessões abertas (outro navegador, celular) também terminam
        sessionService.revokeAll(clientId);
    }

    // Arrependimento: dentro do prazo, o cliente volta a ter a conta ativa
    @Transactional
    public Client reactivate(Long clientId) {
        Client client = clientService.findById(clientId);

        if (client.getStatus() != ClientStatus.INACTIVE || client.getDeactivatedAt() == null) {
            throw new BusinessException("account.not-deactivated", "Conta do cliente " + clientId + " está " + client.getStatus());
        }
        if (deadlineOf(client).isBefore(Instant.now())) {
            throw new BusinessException("account.reactivation-expired", "Prazo de reativação terminou em " + deadlineOf(client));
        }

        clientService.recordStatus(client, ClientStatus.ACTIVE, null, "Conta reativada pelo cliente");
        client.setDeactivatedAt(null);
        return clientRepository.save(client);
    }

    // Ids das contas a anonimizar (usado pela tarefa agendada): desativadas há mais tempo que o prazo de
    // reativação e bloqueadas há mais tempo que o prazo de retenção, salvo pedido pago ou enviado em andamento
    public List<Long> findExpiredIds() {
        Instant limit = Instant.now().minus(gracePeriodDays, ChronoUnit.DAYS);
        List<Long> ids = new ArrayList<>(clientRepository
                .findByStatusAndAnonymizedAtIsNullAndDeactivatedAtBefore(ClientStatus.INACTIVE, limit)
                .stream()
                .map(Client::getId)
                .toList());

        Instant blockedLimit = Instant.now().minus(blockedRetentionDays, ChronoUnit.DAYS);
        ids.addAll(clientRepository.findBlockedIdsToAnonymize(blockedLimit, IN_PROGRESS));

        return ids;
    }

    // Troca os dados pessoais por dados anônimos. Cada conta numa transação: um erro não desfaz as outras
    @Transactional
    public void anonymize(Long clientId) {

        // Conta travada antes da conferência: com várias instâncias da API rodando a tarefa ao mesmo tempo, a segunda
        // espera a primeira terminar e já encontra a conta anonimizada
        Client client = clientRepository.findByIdForUpdate(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente", clientId));

        if (client.getAnonymizedAt() != null) {
            return;
        }

        // Identificação: sem nome, e-mail impossível de receber mensagem (.invalid) e senha que ninguém conhece
        client.setName("Cliente removido");
        client.setEmail("removed-" + clientId + "@anonymized.invalid");
        client.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
        client.getPermissions().clear();

        phoneRepository.deleteByPersonId(clientId);
        reviewRepository.eraseCommentsByClientId(clientId);
        passwordRecoveryRepository.deleteByPersonId(clientId);
        emailConfirmationRepository.deleteByPersonId(clientId);
        favoriteRepository.deleteByClientId(clientId);
        cartItemRepository.deleteByCartClientId(clientId);
        cartRepository.deleteByClientId(clientId);

        // Forma de pagamento já usada fica (o pagamento aponta para ela), mas já está mascarada; perde só o apelido
        for (SavedPaymentMethod method : savedPaymentMethodRepository.findByClientId(clientId)) {
            if (paymentRepository.existsByPaymentMethodId(method.getId())) {
                method.setNickname(REMOVED);
            } else {
                savedPaymentMethodRepository.delete(method);
            }
        }

        // Endereço usado em pedido fica, sem os dados; o texto da entrega continua só no OrderSnapshot do pedido
        for (Address address : addressRepository.findByPersonId(clientId)) {
            if (orderRepository.existsByAddressId(address.getId())) {
                address.setStreet(REMOVED);
                address.setNumber("0");
                address.setComplement(null);
                address.setNeighborhood(REMOVED);
                address.setCity(REMOVED);
                address.setState("XX");
                address.setZipCode("00000000");
                address.setActive(false);
            } else {
                addressRepository.delete(address);
            }
        }

        client.setAnonymizedAt(Instant.now());
        clientRepository.save(client);
        sessionService.revokeAll(clientId);

        log.info("Dados do cliente {} anonimizados (conta desativada em {})", clientId, client.getDeactivatedAt());
    }

    private Instant deadlineOf(Client client) {
        return client.getDeactivatedAt().plus(gracePeriodDays, ChronoUnit.DAYS);
    }
}
