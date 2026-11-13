package io.github.liperasz.acemotors.dto.review;

// Resumo das avaliações de um produto: média das notas e quantidade de avaliações
public record ProductRating(Long productId, Double average, Long count) {

    // Produto que ainda não foi avaliado
    public static ProductRating empty(Long productId) {
        return new ProductRating(productId, null, 0L);
    }
}
