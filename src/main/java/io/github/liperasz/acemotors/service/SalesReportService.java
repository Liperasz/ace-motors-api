package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.report.SalesByCategory;
import io.github.liperasz.acemotors.dto.report.SalesByDay;
import io.github.liperasz.acemotors.dto.report.SalesByProduct;
import io.github.liperasz.acemotors.repository.report.OrderEvent;
import io.github.liperasz.acemotors.repository.report.SalesReportRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

// Relatórios de vendas. Período padrão: do dia 1 do mês atual até hoje, no máximo 366 dias.
// A venda conta no dia da aprovação do pagamento; o estorno entra com valor negativo no dia em que aconteceu.
// Os dias são os do fuso de negócio (app.business-zone), não os do servidor
@Service
public class SalesReportService {

    private static final long MAX_PERIOD_DAYS = 366;

    private final SalesReportRepository reportRepository;

    private final ZoneId businessZone;

    public SalesReportService (SalesReportRepository reportRepository, ZoneId businessZone) {
        this.reportRepository = reportRepository;
        this.businessZone = businessZone;
    }

    // Pedidos e valor (com desconto) por dia: vendas menos estornos.
    // O agrupamento por dia fica aqui porque o dia depende do fuso de negócio, com as regras de horário de verão
    // de cada data, e o período já chega limitado a 366 dias
    public List<SalesByDay> byDay(LocalDate from, LocalDate to) {
        LocalDate start = startDate(from);
        LocalDate end = endDate(to);
        validatePeriod(start, end);

        Map<LocalDate, SalesByDay> days = new TreeMap<>();
        addEvents(days, reportRepository.sales(toInstant(start), toInstant(end.plusDays(1))), 1);
        addEvents(days, reportRepository.refunds(toInstant(start), toInstant(end.plusDays(1))), -1);

        return List.copyOf(days.values());
    }

    public List<SalesByProduct> byProduct(LocalDate from, LocalDate to) {
        LocalDate start = startDate(from);
        LocalDate end = endDate(to);
        validatePeriod(start, end);

        Instant startAt = toInstant(start);
        Instant endAt = toInstant(end.plusDays(1));
        return merge(reportRepository.byProduct(false, startAt, endAt), reportRepository.byProduct(true, startAt, endAt),
                SalesByProduct::productId,
                (sale, quantity, total) -> new SalesByProduct(sale.productId(), sale.productName(), quantity, total),
                SalesByProduct::quantity, SalesByProduct::total);
    }

    public List<SalesByCategory> byCategory(LocalDate from, LocalDate to) {
        LocalDate start = startDate(from);
        LocalDate end = endDate(to);
        validatePeriod(start, end);

        Instant startAt = toInstant(start);
        Instant endAt = toInstant(end.plusDays(1));
        return merge(reportRepository.byCategory(false, startAt, endAt),
                reportRepository.byCategory(true, startAt, endAt),
                SalesByCategory::categoryId,
                (sale, quantity, total) -> new SalesByCategory(sale.categoryId(), sale.categoryName(), quantity, total),
                SalesByCategory::quantity, SalesByCategory::total);
    }

    // Soma cada venda (sign = 1) ou estorno (sign = -1) no dia em que aconteceu
    private void addEvents(Map<LocalDate, SalesByDay> days, List<OrderEvent> events, int sign) {

        for (OrderEvent event : events) {
            LocalDate day = LocalDate.ofInstant(event.at(), businessZone);
            SalesByDay current = days.getOrDefault(day, new SalesByDay(day, 0L, BigDecimal.ZERO));

            days.put(day, new SalesByDay(day, current.orders() + sign,
                    current.total().add(event.total().multiply(BigDecimal.valueOf(sign)))));
        }
    }

    // Linhas de venda menos as de estorno do mesmo produto/categoria; o estorno sem venda no período
    // aparece sozinho, negativo. Ordem: maior valor primeiro
    private <T> List<T> merge(List<T> sales, List<T> refunds, Function<T, Long> id, RowFactory<T> factory,
                              Function<T, Long> quantity, Function<T, BigDecimal> total) {
        Map<Long, T> rows = new LinkedHashMap<>();
        sales.forEach(row -> rows.put(id.apply(row), row));

        for (T refund : refunds) {
            T sale = rows.get(id.apply(refund));
            long soldQuantity = sale == null ? 0 : quantity.apply(sale);
            BigDecimal soldTotal = sale == null ? BigDecimal.ZERO : total.apply(sale);

            rows.put(id.apply(refund), factory.create(sale == null ? refund : sale,
                    soldQuantity - quantity.apply(refund), soldTotal.subtract(total.apply(refund))));
        }

        return rows.values().stream()
                .sorted(Comparator.comparing(total).reversed())
                .toList();
    }

    private interface RowFactory<T> {

        T create(T base, long quantity, BigDecimal total);
    }

    private LocalDate startDate(LocalDate from) {
        return from != null ? from : LocalDate.now(businessZone).withDayOfMonth(1);
    }

    private LocalDate endDate(LocalDate to) {
        return to != null ? to : LocalDate.now(businessZone);
    }

    private void validatePeriod(LocalDate start, LocalDate end) {

        if (end.isBefore(start)) {
            throw new BusinessException("report.invalid-period", "Data final " + end + " antes da inicial " + start);
        }
        // Limite do período: um relatório de anos inteiros pesaria no banco sem necessidade
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_PERIOD_DAYS) {
            throw new BusinessException("report.period-too-long",
                    "Período de " + start + " a " + end + " passa de " + MAX_PERIOD_DAYS + " dias");
        }
    }

    private Instant toInstant(LocalDate day) {
        return day.atStartOfDay(businessZone).toInstant();
    }
}
