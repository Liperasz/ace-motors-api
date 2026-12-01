package io.github.liperasz.acemotors.audit.concurrency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Vários clientes disputam o último uso de um cupom no checkout
class CouponRaceTest extends ConcurrencyTestSupport {

    @RepeatedTest(ROUNDS)
    @DisplayName("R-05: 10 checkouts simultâneos com o último uso do cupom → um pedido usa o cupom, o contador não passa do limite")
    void lastCouponUseIsTakenOnlyOnce() {
        long couponId = newCoupon(1);
        List<Buyer> buyers = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            Buyer buyer = newBuyer("coupon-race");
            addToCart(buyer);
            buyers.add(buyer);
        }

        List<Response> responses = race(THREADS, i -> checkout(buyers.get(i), couponId));

        // Invariantes no banco (I-08 e I-09)
        int ordersWithCoupon = count("SELECT COUNT(*) FROM orders WHERE coupon_id = ?", couponId);
        assertThat(couponUsage(couponId)).as("current_usage ≤ max_usage (1); respostas: %s", statusCount(responses))
                .isLessThanOrEqualTo(1);
        assertThat(ordersWithCoupon).as("pedidos criados com o cupom de 1 uso; respostas: %s", statusCount(responses))
                .isEqualTo(1);
        assertThat(couponUsage(couponId)).as("current_usage = pedidos não cancelados com o cupom")
                .isEqualTo(openOrdersWithCoupon(couponId));
        // Quem perdeu não deixa efeito parcial: o item continua no carrinho
        for (int i = 0; i < THREADS; i++) {
            if (!responses.get(i).success()) {
                assertThat(count("""
                        SELECT COUNT(*) FROM cart_item i JOIN cart c ON c.id = i.cart_id WHERE c.client_id = ?""",
                        buyers.get(i).id())).as("carrinho de quem perdeu a disputa").isEqualTo(1);
            }
        }
        // Respostas: um vencedor, e os outros recusados pelo motivo certo
        assertThat(successes(responses)).as("checkouts aceitos: %s", statusCount(responses)).isEqualTo(1);
        assertLosers(responses, "coupon.usage-exhausted");
    }
}
