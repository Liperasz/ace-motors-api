package io.github.liperasz.acemotors.audit.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

// Validade do cupom: o início e a expiração são dias de calendário inclusivos (R-24: "hoje" no fuso do
// negócio). Um cupom que expira hoje vale até o fim do dia; um que começa amanhã ainda não vale.
// As datas são relativas a hoje, sem esperar o relógio
class CouponDateBoundaryTest extends LifecycleTestSupport {

    private long coupon(int startOffset, int expirationOffset) {
        return expectStatus(createCoupon(uniqueCode(), today().plusDays(startOffset),
                today().plusDays(expirationOffset), 10), 201, "cupom").id();
    }

    private Response simulate(Buyer buyer, long couponId) {
        return call(HttpMethod.GET, "/me/coupons/validate?code=" + couponCode(couponId) + "&subtotal=1000",
                buyer.token(), null);
    }

    @ParameterizedTest(name = "início {0} dia(s), expiração {1} dia(s) → {2}")
    @CsvSource({
            "0, 30, valid",
            "-30, 0, valid",
            "0, 0, valid",
            "1, 30, coupon.not-started",
            "-30, -1, coupon.expired"
    })
    @DisplayName("Cupom: início e expiração inclusivos, na simulação e no checkout (que só consome o uso se valer)")
    void couponWindowIsInclusive(int startOffset, int expirationOffset, String expected) {
        long couponId = coupon(startOffset, expirationOffset);
        Buyer buyer = newBuyer("coupon-date");
        addToCart(buyer, SEED_PRODUCT, 1);

        Response simulation = simulate(buyer, couponId);
        Response checkout = checkout(buyer, buyer.addressId(), couponCode(couponId));

        if (expected.equals("valid")) {
            expectStatus(simulation, 200, "simulação");
            expectStatus(checkout, 201, "checkout");
            assertThat(couponUsage(couponId)).as("uso consumido").isEqualTo(1);
            return;
        }
        assertError(simulation, 400, expected);
        assertError(checkout, 400, expected);
        assertThat(couponUsage(couponId)).as("nenhum uso consumido").isZero();
        assertThat(count("SELECT COUNT(*) FROM orders WHERE client_id = ?", buyer.id())).as("nenhum pedido").isZero();
    }

    @Test
    @DisplayName("Cupom: expiração um dia antes do início é recusada; mesmo dia (cupom de um dia) é aceito")
    void expirationBeforeStartIsRejected() {
        LocalDate start = today().plusDays(5);
        String code = uniqueCode();

        Response refused = createCoupon(code, start, start.minusDays(1), 10);

        assertError(refused, 400, "coupon.invalid-period");
        assertThat(count("SELECT COUNT(*) FROM coupon WHERE code = ?", code)).as("nada gravado").isZero();
        expectStatus(createCoupon(code, start, start, 10), 201, "cupom de um dia");
    }
}
