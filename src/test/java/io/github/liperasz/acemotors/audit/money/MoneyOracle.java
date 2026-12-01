package io.github.liperasz.acemotors.audit.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Oráculo dos valores do pedido, escrito a partir das regras (nunca a partir do código da API):
//   item.subtotal = preço unitário × quantidade
//   subtotal      = soma dos itens
//   desconto      = percentual: subtotal × valor / 100, arredondado para centavos (HALF_UP, R-26)
//                   fixo: o valor do cupom, nunca acima do subtotal
//   total         = subtotal − desconto
final class MoneyOracle {

    static final BigDecimal HUNDRED = new BigDecimal("100");

    private MoneyOracle () {

    }

    static BigDecimal itemSubtotal(BigDecimal unitPrice, int quantity) {
        return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.UNNECESSARY);
    }

    static BigDecimal discount(String couponType, BigDecimal couponValue, BigDecimal subtotal) {
        if (couponType == null) {
            return new BigDecimal("0.00");
        }
        return switch (couponType) {
            case "PERCENTAGE" -> subtotal.multiply(couponValue).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            case "FIXED_VALUE" -> couponValue.min(subtotal).setScale(2, RoundingMode.UNNECESSARY);
            default -> throw new IllegalArgumentException(couponType);
        };
    }

    // Desconto exato, sem arredondar: o arredondamento real não pode se afastar dele mais de meio centavo
    static BigDecimal exactDiscount(String couponType, BigDecimal couponValue, BigDecimal subtotal) {
        if (couponType == null) {
            return BigDecimal.ZERO;
        }
        return couponType.equals("PERCENTAGE")
                ? subtotal.multiply(couponValue).divide(HUNDRED)
                : couponValue.min(subtotal);
    }
}
