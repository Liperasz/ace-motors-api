package io.github.liperasz.acemotors.enums;

public enum OrderStatus {

    AWAITING_PAYMENT,
    PAID,
    SHIPPED,
    DELIVERED,
    CANCELLED,
    // devolução: pedida pelo cliente e aprovada (RETURNED) ou recusada (volta a DELIVERED) pelo administrador
    RETURN_REQUESTED,
    RETURNED
}
