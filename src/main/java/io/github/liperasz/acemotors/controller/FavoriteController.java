package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.favorite.FavoriteRequest;
import io.github.liperasz.acemotors.dto.favorite.FavoriteResponse;
import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.entity.Favorite;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.FavoriteService;
import io.github.liperasz.acemotors.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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

@Tag(name = "Cliente - Favoritos", description = "Lista de desejos do cliente logado")
@PreAuthorize("hasAuthority('ROLE_MANAGE_FAVORITES')")
@RestController
@RequestMapping("/me/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;

    private final ReviewService reviewService;

    private final ApplicationEventPublisher publisher;

    private final CurrentUser currentUser;

    public FavoriteController (FavoriteService favoriteService, ReviewService reviewService,
                               ApplicationEventPublisher publisher, CurrentUser currentUser) {
        this.favoriteService = favoriteService;
        this.reviewService = reviewService;
        this.publisher = publisher;
        this.currentUser = currentUser;
    }

    @Operation(summary = "Listar meus favoritos")
    @GetMapping
    public Page<FavoriteResponse> findAll(Pageable pageable) {
        Page<Favorite> favorites = favoriteService.findAll(currentUser.personId(), pageable);

        // As avaliações dos produtos favoritados vêm em uma consulta só
        Map<Long, ProductRating> ratings = reviewService.ratingsOf(
                favorites.map(favorite -> favorite.getProduct().getId()).getContent());

        return favorites.map(favorite -> FavoriteResponse.from(favorite, ratings.get(favorite.getProduct().getId())));
    }

    @Operation(summary = "Buscar um favorito")
    @GetMapping("/{id}")
    public FavoriteResponse findById(@PathVariable Long id) {
        return toResponse(favoriteService.findById(currentUser.personId(), id));
    }

    @Operation(summary = "Favoritar produto")
    @PostMapping
    public ResponseEntity<FavoriteResponse> create(@Valid @RequestBody FavoriteRequest request,
                                                   HttpServletResponse response) {
        Favorite favorite = favoriteService.create(currentUser.personId(), request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, favorite.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(favorite));
    }

    @Operation(summary = "Remover dos favoritos")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        favoriteService.delete(currentUser.personId(), id);
    }

    private FavoriteResponse toResponse(Favorite favorite) {
        return FavoriteResponse.from(favorite, reviewService.ratingOf(favorite.getProduct().getId()));
    }
}
