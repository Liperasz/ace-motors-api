package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.coupon.CouponValidationResponse;
import io.github.liperasz.acemotors.service.CouponService;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

// Cupom visto pelo cliente: simula o desconto no carrinho, sem usar o cupom
@PreAuthorize("hasAuthority('ROLE_PLACE_ORDER')")
@RestController
@RequestMapping("/me/coupons")
public class ClientCouponController {

    private final CouponService couponService;

    public ClientCouponController (CouponService couponService) {
        this.couponService = couponService;
    }

    // GET /me/coupons/validate?code=ACE10&subtotal=1000 -> desconto calculado ou 400 com o motivo
    @GetMapping("/validate")
    public CouponValidationResponse validate(@RequestParam String code,
                                             @RequestParam @NotNull @Positive BigDecimal subtotal) {
        return couponService.simulate(code, subtotal);
    }
}
