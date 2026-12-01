-- Devolução de pedido entregue: RETURN_REQUESTED (pedida pelo cliente) e RETURNED (aprovada, com estorno)
ALTER TABLE orders
    MODIFY status ENUM('AWAITING_PAYMENT', 'CANCELLED', 'DELIVERED', 'PAID', 'RETURN_REQUESTED', 'RETURNED',
                       'SHIPPED') NOT NULL;

ALTER TABLE order_status_history
    MODIFY previous_status ENUM('AWAITING_PAYMENT', 'CANCELLED', 'DELIVERED', 'PAID', 'RETURN_REQUESTED', 'RETURNED',
                                'SHIPPED') NULL,
    MODIFY new_status      ENUM('AWAITING_PAYMENT', 'CANCELLED', 'DELIVERED', 'PAID', 'RETURN_REQUESTED', 'RETURNED',
                                'SHIPPED') NOT NULL;
