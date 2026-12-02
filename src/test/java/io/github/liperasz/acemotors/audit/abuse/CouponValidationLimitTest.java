package io.github.liperasz.acemotors.audit.abuse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// R-17: a simulação de cupom tem limite por cliente, para não servir de oráculo na adivinhação de códigos
class CouponValidationLimitTest extends AbuseTestSupport {

    @Test
    @DisplayName("R-17: mais de 20 simulações de cupom por minuto do mesmo cliente → 429 com Retry-After")
    void shouldLimitCouponValidations_perClient() {
        String token = login(newClient("coupon-limit"), PASSWORD);
        List<Response> responses = new ArrayList<>();

        for (int i = 0; i < 21; i++) {
            responses.add(call(HttpMethod.GET, "/me/coupons/validate?code=CHUTE" + i + "&subtotal=100", token, null));
        }

        assertThat(responses.subList(0, 20)).allMatch(response -> response.status() == 400);
        Response limited = responses.get(20);
        assertError(limited, 429, "coupon.too-many-validations");
        assertThat(limited.headers().getFirst("Retry-After")).matches("\\d+");
    }

    @Test
    @DisplayName("R-17: o limite é por cliente (outro cliente continua simulando)")
    void shouldKeepOtherClientsAllowed() {
        String first = login(newClient("coupon-limit-a"), PASSWORD);
        for (int i = 0; i < 21; i++) {
            call(HttpMethod.GET, "/me/coupons/validate?code=CHUTE" + i + "&subtotal=100", first, null);
        }
        String second = login(newClient("coupon-limit-b"), PASSWORD);

        assertThat(call(HttpMethod.GET, "/me/coupons/validate?code=ACE10&subtotal=100", second, null).status())
                .isEqualTo(200);
    }
}
