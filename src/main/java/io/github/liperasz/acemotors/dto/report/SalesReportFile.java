package io.github.liperasz.acemotors.dto.report;

// Relatório de vendas pronto para download: o nome do arquivo e os bytes do PDF
public record SalesReportFile(String fileName, byte[] content) {
}
