package io.github.liperasz.acemotors.repository.report;

import java.math.BigDecimal;
import java.time.Instant;

// Uma venda ou um estorno de pedido: quando aconteceu e o total do pedido (com desconto)
public record OrderEvent(Instant at, BigDecimal total) {
}
