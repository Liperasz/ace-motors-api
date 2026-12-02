package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.coupon.CouponValidationResponse;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.CouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

// Cupom visto pelo cliente: simula o desconto no carrinho, sem usar o cupom
@Tag(name = "Cliente - Pedidos", description = "Checkout, pedidos e cupons do cliente logado")
@PreAuthorize("hasAuthority('ROLE_PLACE_ORDER')")
@RestController
@RequestMapping("/me/coupons")
public class ClientCouponController {

    private final CouponService couponService;

    private final CurrentUser currentUser;

    public ClientCouponController (CouponService couponService, CurrentUser currentUser) {
        this.couponService = couponService;
        this.currentUser = currentUser;
    }

    // GET /me/coupons/validate?code=ACE10&subtotal=1000 -> desconto calculado ou 400 com o motivo
    @Operation(summary = "Simular o desconto de um cupom")
    @GetMapping("/validate")
    public CouponValidationResponse validate(
            @RequestParam String code,
            @RequestParam @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal subtotal) {
        return couponService.simulate(currentUser.personId(), code, subtotal);
    }
}
