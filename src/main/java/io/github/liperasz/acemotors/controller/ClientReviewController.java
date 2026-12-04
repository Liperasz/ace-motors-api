package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.review.ReviewRequest;
import io.github.liperasz.acemotors.dto.review.ReviewResponse;
import io.github.liperasz.acemotors.dto.review.ReviewableItemResponse;
import io.github.liperasz.acemotors.entity.Review;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

// Avaliações feitas pelo cliente logado: só de itens que ele mesmo comprou
@Tag(name = "Cliente - Avaliações", description = "Avaliações de itens comprados e entregues")
@PreAuthorize("hasAuthority('ROLE_REVIEW_PRODUCT')")
@RestController
@RequestMapping("/me")
public class ClientReviewController {

    private final ReviewService reviewService;

    private final CurrentUser currentUser;

    public ClientReviewController (ReviewService reviewService, CurrentUser currentUser) {
        this.reviewService = reviewService;
        this.currentUser = currentUser;
    }

    // Itens entregues e ainda sem avaliação, para a página do produto decidir se mostra "Avaliar".
    // GET /me/order-items/reviewable?productId= (sem productId: todos os pendentes do cliente)
    @Operation(summary = "Itens que eu ainda posso avaliar")
    @GetMapping("/order-items/reviewable")
    public List<ReviewableItemResponse> findReviewable(@RequestParam(required = false) Long productId) {
        return reviewService.findReviewable(currentUser.personId(), productId).stream()
                .map(ReviewableItemResponse::from)
                .toList();
    }

    // Avaliar um item de pedido entregue -> 201 + Location: /reviews/{id} (a avaliação é pública)
    @Operation(summary = "Avaliar item de pedido entregue")
    @PostMapping("/order-items/{orderItemId}/review")
    public ResponseEntity<ReviewResponse> create(@PathVariable Long orderItemId,
                                                 @Valid @RequestBody ReviewRequest request) {
        Review review = reviewService.create(currentUser.personId(), orderItemId, request);

        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/reviews/{id}")
                .buildAndExpand(review.getId())
                .toUri();

        return ResponseEntity.created(location).body(ReviewResponse.from(review));
    }

    @Operation(summary = "Editar a minha avaliação")
    @PutMapping("/reviews/{id}")
    public ReviewResponse update(@PathVariable Long id, @Valid @RequestBody ReviewRequest request) {
        return ReviewResponse.from(reviewService.update(currentUser.personId(), id, request));
    }

    @Operation(summary = "Excluir a minha avaliação")
    @DeleteMapping("/reviews/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        reviewService.deleteByClient(currentUser.personId(), id);
    }
}
