package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.report.SalesByCategory;
import io.github.liperasz.acemotors.dto.report.SalesByDay;
import io.github.liperasz.acemotors.dto.report.SalesByProduct;
import io.github.liperasz.acemotors.dto.report.SalesReportFile;
import io.github.liperasz.acemotors.repository.report.OrderEvent;
import io.github.liperasz.acemotors.repository.report.SalesReportRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

// Relatórios de vendas. Período padrão: do dia 1 do mês atual até hoje, no máximo 366 dias.
// A venda conta no dia da aprovação do pagamento; o estorno entra com valor negativo no dia em que aconteceu.
// Os dias são os do fuso de negócio (app.business-zone), não os do servidor. Também sai em PDF (JasperReports)
@Service
public class SalesReportService {

    private static final long MAX_PERIOD_DAYS = 366;

    private static final String PDF_TEMPLATE = "reports/sales.jrxml";

    private static final Locale BRAZIL = Locale.forLanguageTag("pt-BR");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final SalesReportRepository reportRepository;

    private final ZoneId businessZone;

    // Modelo do PDF compilado na primeira vez que alguém pede o relatório (compilar leva alguns segundos)
    private volatile JasperReport pdfTemplate;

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

    // O mesmo período dos relatórios em JSON, num PDF: totais (do relatório por dia), vendas por categoria e por produto
    public SalesReportFile pdf(LocalDate from, LocalDate to) {
        LocalDate start = startDate(from);
        LocalDate end = endDate(to);
        validatePeriod(start, end);

        List<SalesByDay> days = byDay(start, end);
        long orders = days.stream().mapToLong(SalesByDay::orders).sum();
        BigDecimal netTotal = days.stream().map(SalesByDay::total).reduce(BigDecimal.ZERO, BigDecimal::add);

        // Cada linha do PDF diz a seção a que pertence; o modelo agrupa pelas seções, na ordem da lista
        List<Map<String, ?>> rows = new ArrayList<>();
        byCategory(start, end).forEach(row ->
                rows.add(pdfRow("Vendas por categoria", row.categoryName(), row.quantity(), row.total())));
        byProduct(start, end).forEach(row ->
                rows.add(pdfRow("Vendas por produto", row.productName(), row.quantity(), row.total())));

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("PERIOD", start.format(DATE) + " a " + end.format(DATE));
        parameters.put("ISSUED_AT", ZonedDateTime.now(businessZone).format(DATE_TIME));
        parameters.put("ORDERS", orders);
        parameters.put("NET_TOTAL", netTotal);
        parameters.put(JRParameter.REPORT_LOCALE, BRAZIL);

        try {
            JasperPrint print = JasperFillManager.fillReport(pdfTemplate(), parameters,
                    new JRMapCollectionDataSource(rows));
            return new SalesReportFile("sales-" + start + "-" + end + ".pdf", JasperExportManager.exportReportToPdf(print));
        } catch (JRException e) {
            throw new IllegalStateException("Falha ao gerar o relatório de vendas em PDF", e);
        }
    }

    private static Map<String, ?> pdfRow(String section, String name, Long quantity, BigDecimal total) {
        return Map.of("section", section, "name", name, "quantity", quantity, "total", total);
    }

    private JasperReport pdfTemplate() throws JRException {
        JasperReport template = pdfTemplate;

        if (template == null) {
            try (InputStream jrxml = new ClassPathResource(PDF_TEMPLATE).getInputStream()) {
                template = JasperCompileManager.compileReport(jrxml);
            } catch (IOException e) {
                throw new UncheckedIOException("Modelo do relatório não encontrado: " + PDF_TEMPLATE, e);
            }
            pdfTemplate = template;
        }

        return template;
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
