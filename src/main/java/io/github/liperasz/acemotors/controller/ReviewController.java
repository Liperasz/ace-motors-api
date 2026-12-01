package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.review.ProductReviewsResponse;
import io.github.liperasz.acemotors.dto.review.PublicReviewResponse;
import io.github.liperasz.acemotors.dto.review.ReviewModerationRequest;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

// Avaliações públicas (catálogo) e moderação pelo administrador. O cliente avalia em /me/... (ClientReviewController)
@Tag(name = "Catálogo - Avaliações", description = "Avaliações públicas e moderação")
@RestController
public class ReviewController {

    private final ReviewService reviewService;

    private final CurrentUser currentUser;

    public ReviewController (ReviewService reviewService, CurrentUser currentUser) {
        this.reviewService = reviewService;
        this.currentUser = currentUser;
    }

    // Avaliações de um produto (paginado) + média das notas. O autor aparece abreviado, salvo para o administrador
    @Operation(summary = "Avaliações de um produto, com a média")
    @GetMapping("/products/{productId}/reviews")
    public ProductReviewsResponse findByProduct(@PathVariable Long productId, Pageable pageable) {
        boolean fullName = currentUser.isAdministrator();
        PagedModel<PublicReviewResponse> reviews = new PagedModel<>(reviewService.findByProduct(productId, pageable)
                .map(review -> PublicReviewResponse.from(review, fullName)));

        return new ProductReviewsResponse(productId, reviewService.averageRating(productId), reviews);
    }

    @Operation(summary = "Buscar avaliação")
    @GetMapping("/reviews/{id}")
    public PublicReviewResponse findById(@PathVariable Long id) {
        return PublicReviewResponse.from(reviewService.findById(id), currentUser.isAdministrator());
    }

    // Moderação: o administrador remove qualquer avaliação, com o motivo
    @PreAuthorize("hasAuthority('ROLE_MODERATE_REVIEW')")
    @Operation(summary = "Moderação: remover avaliação (motivo obrigatório)")
    @DeleteMapping("/reviews/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long id, @Valid @RequestBody ReviewModerationRequest request) {
        reviewService.remove(id, currentUser.personId(), request.reason());
    }
}
