package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Período dos relatórios: fronteira de dia e de mês no fuso de negócio (R-24), período padrão,
// período invertido e período máximo (R-22). Cada teste usa dias só dele, porque o relatório por dia
// soma os pedidos de todos os testes
class SalesReportPeriodTest extends DerivedReadTestSupport {

    private static final String[] REPORTS = {"by-day", "by-product", "by-category"};

    @Test
    @DisplayName("R-24: o dia do relatório vai de 00:00 a 23:59:59 em America/Sao_Paulo, nos dois extremos")
    void shouldGroupByBusinessDay_inclusiveOnBothEnds() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        Buyer buyer = newBuyer("fronteira-dia");
        LocalDate day = LocalDate.of(2012, 8, 15);
        LocalDate nextDay = day.plusDays(1);

        // 00:00:00 e 23:59:59.999999 do dia, e 00:00:00 do dia seguinte (horário de São Paulo, gravado em UTC)
        setSoldAt(paidOrder(buyer, productId, 1), businessDayStartUtc(day));
        setSoldAt(paidOrder(buyer, productId, 2), businessDayStartUtc(nextDay).minusNanos(1000));
        setSoldAt(paidOrder(buyer, productId, 4), businessDayStartUtc(nextDay));

        List<JsonNode> first = dayRows(admin, day, nextDay, day);
        assertThat(sum(first, "orders")).as("pedidos em %s", day).isEqualByComparingTo("2");
        assertThat(sum(first, "total")).as("total de %s", day).isEqualByComparingTo("300.00");
        List<JsonNode> second = dayRows(admin, day, nextDay, nextDay);
        assertThat(sum(second, "orders")).as("pedidos em %s", nextDay).isEqualByComparingTo("1");
        assertThat(sum(second, "total")).as("total de %s", nextDay).isEqualByComparingTo("400.00");

        assertThat(sum(productRows(admin, day, day, productId), "quantity"))
                .as("unidades do produto filtrando só %s", day).isEqualByComparingTo("3");
    }

    @Test
    @DisplayName("R-24: o último instante do mês fica no mês; o primeiro do mês seguinte, no seguinte")
    void shouldSplitMonths_atBusinessMidnight() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        Buyer buyer = newBuyer("fronteira-mes");
        LocalDate lastOfNovember = LocalDate.of(2017, 11, 30);
        LocalDate firstOfDecember = LocalDate.of(2017, 12, 1);

        setSoldAt(paidOrder(buyer, productId, 1), businessDayStartUtc(firstOfDecember).minusSeconds(1));
        setSoldAt(paidOrder(buyer, productId, 5), businessDayStartUtc(firstOfDecember));

        assertThat(sum(productRows(admin, LocalDate.of(2017, 11, 1), lastOfNovember, productId), "quantity"))
                .as("unidades em novembro").isEqualByComparingTo("1");
        assertThat(sum(productRows(admin, firstOfDecember, LocalDate.of(2017, 12, 31), productId), "quantity"))
                .as("unidades em dezembro").isEqualByComparingTo("5");
    }

    @Test
    @DisplayName("Relatórios: sem período, vale do dia 1 do mês até hoje")
    void shouldUseCurrentMonthToToday_whenPeriodIsMissing() {
        String admin = adminToken();
        long productId = newProduct(admin, "100.00");
        Buyer buyer = newBuyer("periodo-padrao");
        LocalDate firstOfMonth = LocalDate.now().withDayOfMonth(1);

        setSoldAt(paidOrder(buyer, productId, 1), noonUtc(firstOfMonth));
        setSoldAt(paidOrder(buyer, productId, 10), noonUtc(firstOfMonth.minusDays(1)));
        paidOrder(buyer, productId, 50);

        assertThat(sum(productRows(admin, null, null, productId), "quantity"))
                .as("unidades no período padrão (dia 1 e hoje; o mês anterior fica de fora)")
                .isEqualByComparingTo("51");
    }

    @Test
    @Tag("proposed-rule")
    @DisplayName("Proposta: período invertido (de depois de até) é recusado com 400 nos três relatórios")
    void shouldRejectInvertedPeriod() {
        String admin = adminToken();
        LocalDate from = LocalDate.of(2020, 3, 10);
        LocalDate to = LocalDate.of(2020, 3, 1);
        for (String kind : REPORTS) {
            Response response = report(admin, kind, from, to);
            assertThat(response.status()).as("%s com from > to: %s", kind, response.body()).isEqualTo(400);
            assertThat(response.json().isArray() && !response.json().isEmpty())
                    .as("%s: corpo do erro na lista padrão: %s", kind, response.body()).isTrue();
        }
    }

    @Test
    @DisplayName("R-22: período de 367 dias é recusado com 400 nos três relatórios")
    void shouldRejectPeriod_longerThan366Days() {
        String admin = adminToken();
        LocalDate from = LocalDate.of(2024, 1, 1);
        LocalDate to = LocalDate.of(2025, 1, 1);
        for (String kind : REPORTS) {
            Response response = report(admin, kind, from, to);
            assertThat(response.status()).as("%s com 367 dias: %s", kind, response.body()).isEqualTo(400);
        }
    }

    @Test
    @DisplayName("R-22: período de exatamente 366 dias é aceito nos três relatórios")
    void shouldAcceptPeriod_ofExactly366Days() {
        String admin = adminToken();
        LocalDate from = LocalDate.of(2024, 1, 1);
        LocalDate to = LocalDate.of(2024, 12, 31);
        for (String kind : REPORTS) {
            Response response = report(admin, kind, from, to);
            assertThat(response.status()).as("%s com 366 dias: %s", kind, response.body()).isEqualTo(200);
        }
    }
}
