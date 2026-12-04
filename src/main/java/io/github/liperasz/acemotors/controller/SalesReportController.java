package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.report.SalesByCategory;
import io.github.liperasz.acemotors.dto.report.SalesByDay;
import io.github.liperasz.acemotors.dto.report.SalesByProduct;
import io.github.liperasz.acemotors.dto.report.SalesReportFile;
import io.github.liperasz.acemotors.service.SalesReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

// Relatórios de vendas (área administrativa). from/to opcionais, formato yyyy-MM-dd
@Tag(name = "Admin - Relatórios", description = "Relatórios de vendas")
@PreAuthorize("hasAuthority('ROLE_VIEW_REPORTS')")
@RestController
@RequestMapping("/reports/sales")
public class SalesReportController {

    private final SalesReportService reportService;

    public SalesReportController (SalesReportService reportService) {
        this.reportService = reportService;
    }

    @Operation(summary = "Vendas por dia")
    @GetMapping("/by-day")
    public List<SalesByDay> byDay(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to) {
        return reportService.byDay(from, to);
    }

    @Operation(summary = "Vendas por produto")
    @GetMapping("/by-product")
    public List<SalesByProduct> byProduct(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to) {
        return reportService.byProduct(from, to);
    }

    // Download do relatório formatado: totais do período, vendas por categoria e por produto
    @Operation(summary = "Relatório de vendas em PDF")
    @GetMapping("/pdf")
    public ResponseEntity<byte[]> pdf(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to) {
        SalesReportFile file = reportService.pdf(from, to);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.content());
    }

    @Operation(summary = "Vendas por categoria")
    @GetMapping("/by-category")
    public List<SalesByCategory> byCategory(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to) {
        return reportService.byCategory(from, to);
    }
}
