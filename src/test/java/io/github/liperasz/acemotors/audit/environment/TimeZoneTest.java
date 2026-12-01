package io.github.liperasz.acemotors.audit.environment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// R-24: instantes gravados em UTC e "dia" de negócio no fuso de Brasília, independentes do fuso da JVM e do banco.
// Rode com fusos diferentes (ver EnvironmentTestSupport); com JVM e Brasília no mesmo dia, os testes de dia
// de negócio passam mesmo com o defeito: a diferença aparece com -DargLine=-Duser.timezone=Pacific/Kiritimati
// (UTC+14, outro dia a partir das 7h de Brasília) ou com UTC entre 21h e 24h de Brasília
class TimeZoneTest extends EnvironmentTestSupport {

    @Test
    @DisplayName("R-24: o instante gravado no banco é UTC, qualquer que seja o fuso da JVM")
    void shouldStoreInstantInUtc_regardlessOfJvmTimeZone() {
        String email = uniqueEmail("fuso");
        Instant before = Instant.now();
        expectStatus(register(email), 201, "cadastro");
        Instant after = Instant.now();

        // Texto cru da coluna (DATETIME/TIMESTAMP sem fuso), sem conversão do driver
        String raw = jdbc.queryForObject("SELECT created_at FROM person WHERE email = ?", String.class, email);
        Instant storedAsUtc = LocalDateTime.parse(raw.trim().replace(' ', 'T')).toInstant(ZoneOffset.UTC);

        assertThat(storedAsUtc)
                .as("%s, JVM em %s: created_at gravado como '%s' deveria ser o instante em UTC (entre %s e %s)",
                        engine(), java.util.TimeZone.getDefault().getID(), raw, before, after)
                .isBetween(before.minusSeconds(1), after.plusSeconds(1));
    }

    @Test
    @DisplayName("R-24: cupom vale até o fim do último dia de validade no horário de Brasília")
    void shouldAcceptCoupon_onItsLastDayInBusinessTimeZone() {
        String admin = adminToken();
        LocalDate today = businessToday();
        String code = "FIM" + unique().toUpperCase();
        expectStatus(createCoupon(admin, code, today.minusDays(5), today), 201, "cupom");
        Buyer buyer = newBuyer("fuso.fim");

        Response response = validateCoupon(buyer, code);

        assertThat(response.status())
                .as("JVM em %s, hoje em Brasília %s, cupom expira hoje: %s",
                        java.util.TimeZone.getDefault().getID(), today, response.body())
                .isEqualTo(200);
    }

    @Test
    @DisplayName("R-24: cupom vale desde o começo do primeiro dia de validade no horário de Brasília")
    void shouldAcceptCoupon_onItsFirstDayInBusinessTimeZone() {
        String admin = adminToken();
        LocalDate today = businessToday();
        String code = "INI" + unique().toUpperCase();
        expectStatus(createCoupon(admin, code, today, today.plusDays(5)), 201, "cupom");
        Buyer buyer = newBuyer("fuso.ini");

        Response response = validateCoupon(buyer, code);

        assertThat(response.status())
                .as("JVM em %s, hoje em Brasília %s, cupom começa hoje: %s",
                        java.util.TimeZone.getDefault().getID(), today, response.body())
                .isEqualTo(200);
    }

    @Test
    @DisplayName("R-24: venda de agora entra no relatório por produto do dia de hoje em Brasília")
    void shouldCountSaleInProductReport_forBusinessToday() {
        String admin = adminToken();
        long productId = newProduct(admin, new BigDecimal("1000.00"));
        paidOrder(newBuyer("fuso.rel"), productId);
        LocalDate today = businessToday();

        JsonNode report = expectStatus(call(HttpMethod.GET,
                "/reports/sales/by-product?from=" + today + "&to=" + today, admin, null), 200, "relatório").json();

        long quantity = 0;
        for (JsonNode row : report) {
            if (row.get("productId").asLong() == productId) {
                quantity = row.get("quantity").asLong();
            }
        }
        assertThat(quantity)
                .as("%s, JVM em %s: relatório de %s (hoje em Brasília) deveria ter 1 unidade do produto %d; veio %s",
                        engine(), java.util.TimeZone.getDefault().getID(), today, productId, report)
                .isEqualTo(1);
    }

    @Test
    @DisplayName("R-24: o relatório por dia agrupa a venda de agora no dia de hoje em Brasília")
    void shouldGroupSaleInDayReport_underBusinessToday() {
        String admin = adminToken();
        paidOrder(newBuyer("fuso.dia"), newProduct(admin, new BigDecimal("1000.00")));
        LocalDate today = businessToday();

        // Período folgado (ontem a amanhã): o que se confere é em que dia a venda é agrupada
        JsonNode report = expectStatus(call(HttpMethod.GET, "/reports/sales/by-day?from=" + today.minusDays(1)
                + "&to=" + today.plusDays(1), admin, null), 200, "relatório").json();

        List<String> days = new ArrayList<>();
        report.forEach(row -> days.add(row.get("day").asString()));
        assertThat(days)
                .as("%s, JVM em %s: todas as vendas desta execução são de agora (%s em Brasília)",
                        engine(), java.util.TimeZone.getDefault().getID(), today)
                .containsExactly(today.toString());
    }

    @Test
    @DisplayName("R-24: o filtro de pedidos por data usa o dia de Brasília")
    void shouldFindTodaysOrder_whenFilteringByBusinessToday() {
        String admin = adminToken();
        Buyer buyer = newBuyer("fuso.filtro");
        long orderId = paidOrder(buyer, newProduct(admin, new BigDecimal("1000.00")));
        LocalDate today = businessToday();

        JsonNode page = expectStatus(call(HttpMethod.GET, "/orders?clientId=" + buyer.id() + "&from=" + today
                + "&to=" + today, admin, null), 200, "filtro").json();

        List<Long> ids = new ArrayList<>();
        page.get("content").forEach(order -> ids.add(order.get("id").asLong()));
        assertThat(ids)
                .as("%s, JVM em %s: pedido de agora no filtro de %s (hoje em Brasília)",
                        engine(), java.util.TimeZone.getDefault().getID(), today)
                .containsExactly(orderId);
    }
}
