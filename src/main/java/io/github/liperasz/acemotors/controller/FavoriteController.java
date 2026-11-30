package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.favorite.FavoriteRequest;
import io.github.liperasz.acemotors.dto.favorite.FavoriteResponse;
import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.entity.Favorite;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.service.FavoriteService;
import io.github.liperasz.acemotors.service.ReviewService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@PreAuthorize("hasAuthority('ROLE_MANAGE_FAVORITES')")
@RestController
@RequestMapping("/clients/{clientId}/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;

    private final ReviewService reviewService;

    private final ApplicationEventPublisher publisher;

    public FavoriteController (FavoriteService favoriteService, ReviewService reviewService,
                               ApplicationEventPublisher publisher) {
        this.favoriteService = favoriteService;
        this.reviewService = reviewService;
        this.publisher = publisher;
    }

    @GetMapping
    public Page<FavoriteResponse> findAll(@PathVariable Long clientId, Pageable pageable) {
        Page<Favorite> favorites = favoriteService.findAll(clientId, pageable);

        // As avaliações dos produtos favoritados vêm em uma consulta só
        Map<Long, ProductRating> ratings = reviewService.ratingsOf(
                favorites.map(favorite -> favorite.getProduct().getId()).getContent());

        return favorites.map(favorite -> FavoriteResponse.from(favorite, ratings.get(favorite.getProduct().getId())));
    }

    @GetMapping("/{id}")
    public FavoriteResponse findById(@PathVariable Long clientId, @PathVariable Long id) {
        return toResponse(favoriteService.findById(clientId, id));
    }

    @PostMapping
    public ResponseEntity<FavoriteResponse> create(@PathVariable Long clientId,
                                                   @Valid @RequestBody FavoriteRequest request,
                                                   HttpServletResponse response) {
        Favorite favorite = favoriteService.create(clientId, request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, favorite.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(favorite));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long clientId, @PathVariable Long id) {
        favoriteService.delete(clientId, id);
    }

    private FavoriteResponse toResponse(Favorite favorite) {
        return FavoriteResponse.from(favorite, reviewService.ratingOf(favorite.getProduct().getId()));
    }
}
