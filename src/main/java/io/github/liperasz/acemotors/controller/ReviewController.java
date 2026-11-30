package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.review.ProductReviewsResponse;
import io.github.liperasz.acemotors.dto.review.ReviewResponse;
import io.github.liperasz.acemotors.service.ReviewService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

// Avaliações públicas (catálogo) e moderação pelo administrador. O cliente avalia em /me/... (ClientReviewController)
@RestController
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController (ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    // Avaliações de um produto (paginado) + média das notas
    @GetMapping("/products/{productId}/reviews")
    public ProductReviewsResponse findByProduct(@PathVariable Long productId, Pageable pageable) {
        PagedModel<ReviewResponse> reviews = new PagedModel<>(
                reviewService.findByProduct(productId, pageable).map(ReviewResponse::from));

        return new ProductReviewsResponse(productId, reviewService.averageRating(productId), reviews);
    }

    @GetMapping("/reviews/{id}")
    public ReviewResponse findById(@PathVariable Long id) {
        return ReviewResponse.from(reviewService.findById(id));
    }

    // Moderação: o administrador apaga qualquer avaliação
    @PreAuthorize("hasAuthority('ROLE_MODERATE_REVIEW')")
    @DeleteMapping("/reviews/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        reviewService.delete(id);
    }
}
