package io.github.liperasz.acemotors.dto.category;

import io.github.liperasz.acemotors.entity.Category;
import io.github.liperasz.acemotors.enums.CategoryGroup;

// Dados devolvidos pela API (nunca a entidade direto)
public record CategoryResponse(Long id, String name, String description, CategoryGroup group, Integer displayOrder) {

    public static CategoryResponse from(Category category) {
        return new CategoryResponse(category.getId(), category.getName(), category.getDescription(),
                category.getCategoryGroup(), category.getDisplayOrder());
    }
}
