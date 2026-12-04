package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.dto.review.ReviewRequest;
import io.github.liperasz.acemotors.entity.OrderItem;
import io.github.liperasz.acemotors.entity.Review;
import io.github.liperasz.acemotors.enums.ClientStatus;
import io.github.liperasz.acemotors.enums.OrderStatus;
import io.github.liperasz.acemotors.repository.OrderItemRepository;
import io.github.liperasz.acemotors.repository.ReviewRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Avaliação: feita sobre um item de pedido, garantindo que o cliente realmente comprou o produto
@Service
public class ReviewService {

    private static final Set<String> PUBLIC_SORT_FIELDS = Set.of("id", "rating", "createdAt");

    private final ReviewRepository reviewRepository;

    private final OrderItemRepository orderItemRepository;

    private final ClientService clientService;

    private final ProductService productService;

    private final AdministratorService administratorService;

    public ReviewService (ReviewRepository reviewRepository, OrderItemRepository orderItemRepository,
                          ClientService clientService, ProductService productService,
                          AdministratorService administratorService) {
        this.reviewRepository = reviewRepository;
        this.orderItemRepository = orderItemRepository;
        this.clientService = clientService;
        this.productService = productService;
        this.administratorService = administratorService;
    }

    // Só as visíveis: a removida pela moderação responde como se não existisse
    public Review findById(Long id) {
        return reviewRepository.findByIdAndRemovedAtIsNull(id)
                .orElseThrow(() -> new ResourceNotFoundException("Avaliação", id));
    }

    public Page<Review> findByProduct(Long productId, Pageable pageable) {
        validatePublicSort(pageable);
        productService.findById(productId);
        return reviewRepository.findByOrderItemProductIdAndRemovedAtIsNull(productId, pageable);
    }

    public Double averageRating(Long productId) {
        return reviewRepository.averageRating(productId);
    }

    // Avaliação resumida de cada produto pedido (usada nas listagens do catálogo e dos favoritos).
    // Todo id recebido volta no mapa, mesmo que o produto ainda não tenha avaliações
    public Map<Long, ProductRating> ratingsOf(Collection<Long> productIds) {
        Map<Long, ProductRating> ratings = new HashMap<>();
        productIds.forEach(id -> ratings.put(id, ProductRating.empty(id)));

        reviewRepository.findRatings(productIds)
                .forEach(rating -> ratings.put(rating.productId(), rating));

        return ratings;
    }

    public ProductRating ratingOf(Long productId) {
        return ratingsOf(List.of(productId)).get(productId);
    }

    // O que a página do produto precisa para mostrar "Avaliar": as mesmas condições do create (pedido entregue
    // do próprio cliente, item sem avaliação, conta ativa). Conta não ativa não avalia, então a lista vem vazia
    public List<OrderItem> findReviewable(Long clientId, Long productId) {

        if (clientService.findById(clientId).getStatus() != ClientStatus.ACTIVE) {
            return List.of();
        }

        return orderItemRepository.findReviewable(clientId, productId, OrderStatus.DELIVERED);
    }

    // Só avalia: item de pedido ENTREGUE, de cliente ativo, uma única vez
    @Transactional
    public Review create(Long clientId, Long orderItemId, ReviewRequest request) {
        // Só o cliente que comprou avalia: item de pedido de outro cliente responde como se não existisse
        OrderItem item = orderItemRepository.findByIdAndOrderClientId(orderItemId, clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Item do pedido", orderItemId));

        if (item.getOrder().getStatus() != OrderStatus.DELIVERED) {
            throw new BusinessException("review.order-not-delivered",
                    "Pedido " + item.getOrder().getId() + " está com status " + item.getOrder().getStatus());
        }

        clientService.findActive(item.getOrder().getClient().getId());

        if (reviewRepository.existsByOrderItemId(orderItemId)) {
            throw new BusinessException("review.already-exists",
                    "Item " + orderItemId + " já foi avaliado", HttpStatus.CONFLICT);
        }

        Review review = new Review();
        review.setOrderItem(item);
        review.setRating(request.rating());
        review.setComment(request.comment());
        return reviewRepository.save(review);
    }

    @Transactional
    public Review update(Long clientId, Long id, ReviewRequest request) {
        Review review = findByClient(clientId, id);
        clientService.findActive(clientId);

        review.setRating(request.rating());
        review.setComment(request.comment());
        return reviewRepository.save(review);
    }

    // O próprio cliente apaga a avaliação dele
    @Transactional
    public void deleteByClient(Long clientId, Long id) {
        reviewRepository.delete(findByClient(clientId, id));
    }

    // Moderação: o administrador remove qualquer avaliação (ex: conteúdo ofensivo). A remoção é lógica: some do
    // catálogo e da média, mas fica guardada com quem removeu e por quê, e o item continua avaliado (nova → 409)
    @Transactional
    public void remove(Long id, Long adminId, String reason) {
        Review review = findById(id);

        review.setRemovedAt(Instant.now());
        review.setRemovedBy(administratorService.findForAction(adminId));
        review.setRemovalReason(reason);
        reviewRepository.save(review);
    }

    // Rota pública: ordenar por campos de outras entidades (ex: orderItem.order.client.email) revelaria, pela
    // posição de cada avaliação, dados que a resposta não mostra
    private void validatePublicSort(Pageable pageable) {
        boolean allowed = pageable.getSort().stream()
                .allMatch(order -> PUBLIC_SORT_FIELDS.contains(order.getProperty()));

        if (!allowed) {
            throw new BusinessException("parameter.invalid", "Avaliações só ordenam por " + PUBLIC_SORT_FIELDS);
        }
    }

    private Review findByClient(Long clientId, Long id) {
        return reviewRepository.findByIdAndOrderItemOrderClientIdAndRemovedAtIsNull(id, clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Avaliação", id));
    }
}
