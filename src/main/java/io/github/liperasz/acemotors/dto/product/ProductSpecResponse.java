package io.github.liperasz.acemotors.dto.product;

import io.github.liperasz.acemotors.entity.ProductSpec;

public record ProductSpecResponse(String label, String value) {

    public static ProductSpecResponse from(ProductSpec spec) {
        return new ProductSpecResponse(spec.getLabel(), spec.getValue());
    }
}
