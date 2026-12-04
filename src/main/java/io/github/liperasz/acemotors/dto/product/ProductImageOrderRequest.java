package io.github.liperasz.acemotors.dto.product;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

// Corpo do PUT /products/{id}/images/order: os ids de todas as imagens do produto, na ordem nova (o primeiro é a capa)
public record ProductImageOrderRequest(

        @NotEmpty
        List<@NotNull Long> imageIds
) {
}
