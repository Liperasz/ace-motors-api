package io.github.liperasz.acemotors.job;

import io.github.liperasz.acemotors.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Tarefa agendada que cancela os pedidos com o prazo de pagamento vencido (app.order.expiration-cron, padrão
// todo minuto). Entre o vencimento e a execução, o pagamento já é recusado pelo próprio OrderService
@Component
public class ExpiredOrderJob {

    private static final Logger log = LoggerFactory.getLogger(ExpiredOrderJob.class);

    private final OrderService orderService;

    public ExpiredOrderJob (OrderService orderService) {
        this.orderService = orderService;
    }

    @Scheduled(cron = "${app.order.expiration-cron}")
    public void run() {

        for (Long orderId : orderService.findOverdueIds()) {
            try {
                orderService.expire(orderId);
            } catch (RuntimeException ex) {
                // Um pedido com problema não impede os outros; tenta de novo na próxima execução
                log.error("Falha ao cancelar o pedido vencido {}", orderId, ex);
            }
        }
    }
}
