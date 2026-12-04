package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Relatório de vendas em PDF: as mesmas regras de período dos relatórios em JSON, baixado como anexo
class SalesReportPdfTest extends DerivedReadTestSupport {

    @Test
    @DisplayName("PDF: período com vendas → 200, application/pdf, anexo sales-<from>-<to>.pdf")
    void shouldDownloadPdf_withSales() {
        String admin = adminToken();
        LocalDate day = LocalDate.of(2013, 3, 10);
        setSoldAt(paidOrder(newBuyer("pdf"), newProduct(admin, "500.00"), 2), noonUtc(day));

        EntityExchangeResult<byte[]> result = pdf(admin, "?from=" + day + "&to=" + day, MediaType.ALL);

        assertThat(result.getStatus().value()).isEqualTo(200);
        assertThat(result.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(result.getResponseHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"sales-" + day + "-" + day + ".pdf\"");
        assertThat(new String(result.getResponseBody(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    @DisplayName("PDF: sem datas usa o mês atual e período sem vendas ainda gera o arquivo")
    void shouldUseDefaultPeriod_andAcceptEmptyPeriod() {
        String admin = adminToken();

        EntityExchangeResult<byte[]> empty = pdf(admin, "?from=1999-01-01&to=1999-01-31", MediaType.ALL);
        assertThat(empty.getStatus().value()).isEqualTo(200);
        assertThat(new String(empty.getResponseBody(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        EntityExchangeResult<byte[]> current = pdf(admin, "", MediaType.ALL);
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        assertThat(current.getResponseHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .contains("sales-" + today.withDayOfMonth(1) + "-" + today + ".pdf");
    }

    @Test
    @DisplayName("PDF: período longo → 400 em JSON, mesmo pedindo Accept: application/pdf")
    void shouldAnswerJsonError_whenPeriodIsTooLong() {
        String admin = adminToken();

        for (MediaType accept : new MediaType[]{MediaType.ALL, MediaType.APPLICATION_PDF}) {
            EntityExchangeResult<byte[]> result = pdf(admin, "?from=2020-01-01&to=2022-01-01", accept);

            assertThat(result.getStatus().value()).as("Accept %s", accept).isEqualTo(400);
            assertThat(new String(result.getResponseBody(), StandardCharsets.UTF_8)).as("Accept %s", accept)
                    .contains("userMessage").contains("366");
        }
    }

    private EntityExchangeResult<byte[]> pdf(String admin, String query, MediaType accept) {
        return client.get().uri("/reports/sales/pdf" + query)
                .headers(headers -> {
                    headers.setBearerAuth(admin);
                    headers.setAccept(List.of(accept));
                })
                .exchange()
                .returnResult(byte[].class);
    }
}
