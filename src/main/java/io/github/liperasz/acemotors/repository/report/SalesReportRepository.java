package io.github.liperasz.acemotors.repository.report;

import io.github.liperasz.acemotors.dto.report.SalesByCategory;
import io.github.liperasz.acemotors.dto.report.SalesByProduct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

// Consultas dos relatórios. A venda conta quando o pedido passa a PAID (pagamento aprovado ou checkout de total
// zero) e o estorno quando um pedido pago é cancelado ou devolvido, cada um na data do próprio registro no
// histórico: um estorno de hoje não muda o relatório de um mês que já fechou
@Repository
public class SalesReportRepository {

    // Registro do histórico que é uma venda
    private static final String SALE = "h.newStatus = io.github.liperasz.acemotors.enums.OrderStatus.PAID";

    // Registro do histórico que é um estorno (cancelamento de pedido pago ou enviado, ou devolução aprovada)
    private static final String REFUND = """
            (h.newStatus = io.github.liperasz.acemotors.enums.OrderStatus.RETURNED
             or (h.newStatus = io.github.liperasz.acemotors.enums.OrderStatus.CANCELLED
                 and h.previousStatus in (io.github.liperasz.acemotors.enums.OrderStatus.PAID,
                                          io.github.liperasz.acemotors.enums.OrderStatus.SHIPPED)))""";

    @PersistenceContext
    private EntityManager manager;

    // Instante e total (com desconto) de cada venda do período; o agrupamento por dia é feito no service
    public List<OrderEvent> sales(Instant start, Instant end) {
        return orderEvents(SALE, start, end);
    }

    public List<OrderEvent> refunds(Instant start, Instant end) {
        return orderEvents(REFUND, start, end);
    }

    // Itens vendidos (ou estornados) por produto, somados no banco
    public List<SalesByProduct> byProduct(boolean refunds, Instant start, Instant end) {
        return manager.createQuery("""
                        select new io.github.liperasz.acemotors.dto.report.SalesByProduct(
                            p.id, p.name, sum(i.quantity), sum(i.subtotal))
                        from OrderStatusHistory h join h.order o join o.items i join i.product p
                        where %s and h.updateTime >= :start and h.updateTime < :end
                        group by p.id, p.name""".formatted(refunds ? REFUND : SALE), SalesByProduct.class)
                .setParameter("start", start)
                .setParameter("end", end)
                .getResultList();
    }

    // Produto com várias categorias conta em cada uma delas
    public List<SalesByCategory> byCategory(boolean refunds, Instant start, Instant end) {
        return manager.createQuery("""
                        select new io.github.liperasz.acemotors.dto.report.SalesByCategory(
                            c.id, c.name, sum(i.quantity), sum(i.subtotal))
                        from OrderStatusHistory h join h.order o join o.items i join i.product p join p.categories c
                        where %s and h.updateTime >= :start and h.updateTime < :end
                        group by c.id, c.name""".formatted(refunds ? REFUND : SALE), SalesByCategory.class)
                .setParameter("start", start)
                .setParameter("end", end)
                .getResultList();
    }

    private List<OrderEvent> orderEvents(String condition, Instant start, Instant end) {
        return manager.createQuery("""
                        select new io.github.liperasz.acemotors.repository.report.OrderEvent(h.updateTime, o.total)
                        from OrderStatusHistory h join h.order o
                        where %s and h.updateTime >= :start and h.updateTime < :end""".formatted(condition),
                        OrderEvent.class)
                .setParameter("start", start)
                .setParameter("end", end)
                .getResultList();
    }
}
