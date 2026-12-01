package io.github.liperasz.acemotors.audit.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

// Contador de usos do cupom (I-08, I-09, R-05): em qualquer caminho, current_usage é igual ao número de
// pedidos não cancelados com o cupom e fica entre 0 e max_usage. Cada cenário tem um segundo pedido
// aberto com o mesmo cupom, para pegar um contador zerado ou devolvido em dobro
class CouponUsageLifecycleTest extends LifecycleTestSupport {

    private static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");

    // Caminhos que cancelam um pedido com cupom
    enum CancelPath {
        CLIENT_AWAITING,
        ADMIN_AWAITING,
        ADMIN_AWAITING_WITH_PIX,
        ADMIN_PAID,
        DEACTIVATION_AWAITING,
        DEACTIVATION_WITH_PIX
    }

    private void cancelBy(CancelPath path, Buyer buyer, long orderId) {
        switch (path) {
            case CLIENT_AWAITING -> expectStatus(clientCancel(buyer, orderId), 200, "cancelamento pelo cliente");
            case ADMIN_AWAITING -> expectStatus(changeOrderStatus(orderId, "CANCELLED"), 200, "cancelamento pelo admin");
            case ADMIN_AWAITING_WITH_PIX -> {
                expectStatus(payByPix(buyer, orderId), 201, "PIX");
                expectStatus(changeOrderStatus(orderId, "CANCELLED"), 200, "cancelamento pelo admin");
            }
            case ADMIN_PAID -> {
                expectStatus(payByCard(buyer, orderId), 201, "pagamento");
                expectStatus(changeOrderStatus(orderId, "CANCELLED"), 200, "cancelamento com estorno");
            }
            case DEACTIVATION_AWAITING -> expectStatus(deactivate(buyer), 204, "desativação da conta");
            case DEACTIVATION_WITH_PIX -> {
                expectStatus(payByPix(buyer, orderId), 201, "PIX");
                expectStatus(deactivate(buyer), 204, "desativação da conta");
            }
            default -> throw new IllegalArgumentException(path.name());
        }
        assertThat(orderStatus(orderId)).as("montagem: pedido cancelado").isEqualTo("CANCELLED");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(CancelPath.class)
    @DisplayName("I-09: cada caminho de cancelamento devolve exatamente um uso, e repetir não devolve de novo")
    void cancellationReturnsExactlyOneUse(CancelPath path) {
        long couponId = newCoupon(10);
        checkoutWithCoupon(newBuyer("coupon-other"), couponId);
        Buyer buyer = newBuyer("coupon-path" + path.ordinal());
        long orderId = checkoutWithCoupon(buyer, couponId);
        assertThat(couponUsage(couponId)).as("montagem: dois pedidos abertos").isEqualTo(2);

        cancelBy(path, buyer, orderId);

        assertThat(couponUsage(couponId)).as("um uso devolvido").isEqualTo(1)
                .isEqualTo(openOrdersWithCoupon(couponId));

        // Repetir o cancelamento (pelo cliente e pelo admin) é recusado e não devolve outro uso
        Response again = clientCancel(buyer, orderId);
        Response adminAgain = changeOrderStatus(orderId, "CANCELLED");
        assertThat(again.status()).as("novo cancelamento pelo cliente: %s", again.body()).isNotIn(200, 204);
        assertThat(adminAgain.status()).as("novo cancelamento pelo admin: %s", adminAgain.body()).isEqualTo(400);
        assertThat(couponUsage(couponId)).as("nenhum uso devolvido em dobro").isEqualTo(1)
                .isEqualTo(openOrdersWithCoupon(couponId));
    }

    @Test
    @DisplayName("I-09: pedido de total zero (cupom de 100%) nasce pago; cancelado pelo admin, devolve o uso")
    void zeroTotalOrderCancellationReturnsTheUse() {
        long couponId = newCoupon("PERCENTAGE", "100", 10);
        checkoutWithCoupon(newBuyer("coupon-zero-other"), couponId);
        Buyer buyer = newBuyer("coupon-zero");
        long orderId = checkoutWithCoupon(buyer, couponId);
        assertThat(orderStatus(orderId)).as("montagem: total zero nasce pago").isEqualTo("PAID");

        expectStatus(changeOrderStatus(orderId, "CANCELLED"), 200, "cancelamento pelo admin");

        assertThat(couponUsage(couponId)).isEqualTo(1).isEqualTo(openOrdersWithCoupon(couponId));
    }

    @Test
    @DisplayName("I-08: o último uso bloqueia o próximo checkout sem efeito; o cancelamento libera o uso de novo")
    void lastUseIsReleasedByCancellation() {
        long couponId = newCoupon(1);
        Buyer first = newBuyer("coupon-last-first");
        long firstOrder = checkoutWithCoupon(first, couponId);
        Buyer second = newBuyer("coupon-last-second");
        addToCart(second, SEED_PRODUCT, 1);

        Response refused = checkout(second, second.addressId(), couponCode(couponId));

        assertError(refused, 400, "coupon.usage-exhausted");
        assertThat(couponUsage(couponId)).as("nunca acima do limite").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", second.id())).as("nenhum pedido").isZero();
        assertThat(cartItems(second.id())).as("carrinho intacto").isEqualTo(1);

        expectStatus(clientCancel(first, firstOrder), 200, "cancelamento do primeiro pedido");
        assertThat(couponUsage(couponId)).as("uso devolvido").isZero();

        expectStatus(checkout(second, second.addressId(), couponCode(couponId)), 201, "checkout com o uso liberado");
        assertThat(couponUsage(couponId)).isEqualTo(1).isEqualTo(openOrdersWithCoupon(couponId));
    }

    // Checkouts que falham depois de o cupom ser aceito: nada pode ficar gravado, nem o uso
    enum CheckoutFailure {
        ADDRESS_OF_ANOTHER_CLIENT,
        PRODUCT_INACTIVATED_IN_CART,
        UNKNOWN_CART_ITEM,
        SUBTOTAL_ABOVE_COLUMN_LIMIT
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(CheckoutFailure.class)
    @DisplayName("I-09: checkout que falha no meio não consome o uso do cupom nem grava pedido")
    void failedCheckoutKeepsTheCounter(CheckoutFailure failure) {
        long couponId = newCoupon(10);
        checkoutWithCoupon(newBuyer("coupon-fail-other"), couponId);
        Buyer buyer = newBuyer("coupon-fail" + failure.ordinal());
        String admin = adminToken();
        String code = couponCode(couponId);

        Response response = switch (failure) {
            case ADDRESS_OF_ANOTHER_CLIENT -> {
                addToCart(buyer, SEED_PRODUCT, 1);
                yield checkout(buyer, newBuyer("coupon-fail-owner").addressId(), code);
            }
            case PRODUCT_INACTIVATED_IN_CART -> {
                long productId = newProduct(admin, new BigDecimal("1000.00"));
                addToCart(buyer, productId, 1);
                expectStatus(call(HttpMethod.PUT, "/products/" + productId + "/status", admin,
                        "{\"status\":\"INACTIVE\",\"notes\":\"teste\"}"), 200, "produto inativado");
                yield checkout(buyer, buyer.addressId(), code);
            }
            case UNKNOWN_CART_ITEM -> {
                addToCart(buyer, SEED_PRODUCT, 1);
                yield call(HttpMethod.POST, "/me/orders", buyer.token(), "{\"addressId\":" + buyer.addressId()
                        + ",\"couponCode\":\"" + code + "\",\"cartItemIds\":[999999999]}");
            }
            case SUBTOTAL_ABOVE_COLUMN_LIMIT -> {
                // 2 × 99 × 99.999.999,99 passa do teto de DECIMAL(12,2)
                addToCart(buyer, newProduct(admin, MAX_PRICE), 99);
                addToCart(buyer, newProduct(admin, MAX_PRICE), 99);
                yield checkout(buyer, buyer.addressId(), code);
            }
        };

        assertThat(response.status()).as("checkout recusado: %s", response.body()).isEqualTo(400);
        assertThat(couponUsage(couponId)).as("uso do cupom intacto").isEqualTo(1)
                .isEqualTo(openOrdersWithCoupon(couponId));
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", buyer.id())).as("nenhum pedido").isZero();
        assertThat(cartItems(buyer.id())).as("carrinho intacto").isPositive();
    }

    // O cupom deixou de valer depois do checkout: o pedido cancelado ainda devolve o uso que consumiu
    enum CouponChange {
        DEACTIVATED,
        EXPIRED
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(CouponChange.class)
    @DisplayName("I-09: cancelar depois de o cupom ser desativado ou vencer ainda devolve o uso")
    void cancellationReturnsUseOfInvalidatedCoupon(CouponChange change) {
        long couponId = newCoupon(10);
        checkoutWithCoupon(newBuyer("coupon-changed-other"), couponId);
        Buyer buyer = newBuyer("coupon-changed");
        long orderId = checkoutWithCoupon(buyer, couponId);
        if (change == CouponChange.DEACTIVATED) {
            expectStatus(call(HttpMethod.PUT, "/coupons/" + couponId + "/active", adminToken(), "false"),
                    204, "cupom desativado");
        } else {
            jdbc.update("UPDATE coupon SET expiration_date = NOW(6) - INTERVAL 2 DAY, "
                    + "start_date = NOW(6) - INTERVAL 10 DAY WHERE id = ?", couponId);
        }

        expectStatus(clientCancel(buyer, orderId), 200, "cancelamento");

        assertThat(couponUsage(couponId)).isEqualTo(1).isEqualTo(openOrdersWithCoupon(couponId));
    }

    @Test
    @DisplayName("I-08: o administrador não baixa o limite para menos que os usos já feitos")
    void maxUsageCannotDropBelowCurrentUsage() {
        long couponId = newCoupon(10);
        checkoutWithCoupon(newBuyer("coupon-limit-a"), couponId);
        checkoutWithCoupon(newBuyer("coupon-limit-b"), couponId);
        String code = couponCode(couponId);

        Response response = call(HttpMethod.PUT, "/coupons/" + couponId, adminToken(),
                couponJson(code, "PERCENTAGE", "10", today().minusDays(1), today().plusYears(1), 1));

        assertError(response, 400, "coupon.max-usage-below-current");
        assertThat(couponMaxUsage(couponId)).as("limite intacto").isEqualTo(10);
        assertThat(couponUsage(couponId)).isEqualTo(2).isLessThanOrEqualTo(couponMaxUsage(couponId));
    }

    private long newProduct(String admin, BigDecimal price) {
        return expectStatus(call(HttpMethod.POST, "/products", admin, "{\"name\":\"Produto D " + uniqueCode()
                + "\",\"price\":" + price.toPlainString() + ",\"categoryIds\":[1]}"), 201, "produto").id();
    }
}
