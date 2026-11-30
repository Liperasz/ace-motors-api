package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.cart.CartItemQuantityRequest;
import io.github.liperasz.acemotors.dto.cart.CartItemRequest;
import io.github.liperasz.acemotors.dto.cart.CartItemResponse;
import io.github.liperasz.acemotors.dto.cart.CartResponse;
import io.github.liperasz.acemotors.entity.Cart;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.CartService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@PreAuthorize("hasAuthority('ROLE_MANAGE_CART')")
@RestController
@RequestMapping("/me/cart")
public class CartController {

    private final CartService cartService;

    private final ApplicationEventPublisher publisher;

    private final CurrentUser currentUser;

    public CartController (CartService cartService, ApplicationEventPublisher publisher, CurrentUser currentUser) {
        this.cartService = cartService;
        this.publisher = publisher;
        this.currentUser = currentUser;
    }

    // Carrinho com os itens e o total (calculado com o preço atual dos produtos)
    @GetMapping
    public CartResponse find() {
        Cart cart = cartService.getOrCreateCart(currentUser.personId());
        List<CartItemResponse> items = cartService.findItems(cart.getId()).stream()
                .map(CartItemResponse::from)
                .toList();
        return CartResponse.from(cart.getId(), items);
    }

    @PostMapping("/items")
    public ResponseEntity<CartItemResponse> addItem(@Valid @RequestBody CartItemRequest request,
                                                    HttpServletResponse response) {
        CartService.AddItemResult result = cartService.addItem(currentUser.personId(), request);
        CartItemResponse body = CartItemResponse.from(result.item());

        // Produto que já estava no carrinho: nada foi criado, só a quantidade mudou
        if (!result.created()) {
            return ResponseEntity.ok(body);
        }

        publisher.publishEvent(new ResourceCreatedEvent(this, response, result.item().getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @PutMapping("/items/{itemId}")
    public CartItemResponse updateQuantity(@PathVariable Long itemId,
                                           @Valid @RequestBody CartItemQuantityRequest request) {
        return CartItemResponse.from(cartService.updateQuantity(currentUser.personId(), itemId, request));
    }

    @DeleteMapping("/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeItem(@PathVariable Long itemId) {
        cartService.removeItem(currentUser.personId(), itemId);
    }

    // Esvazia o carrinho
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear() {
        cartService.clear(currentUser.personId());
    }
}
