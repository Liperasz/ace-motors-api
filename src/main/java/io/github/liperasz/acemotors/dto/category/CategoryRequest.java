package io.github.liperasz.acemotors.dto.category;

import io.github.liperasz.acemotors.enums.CategoryGroup;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

// Dados recebidos no POST e no PUT de categoria
public record CategoryRequest(

        @NotBlank
        @Size(min = 2, max = 100)
        String name,

        @Size(max = 255)
        String description,

        // Tipo de veículo ou tecnologia: o catálogo filtra os dois separadamente
        @NotNull
        CategoryGroup group,

        // Opcional: posição da categoria dentro do grupo
        @PositiveOrZero
        Integer displayOrder,

        // Opcional: rótulos de costume das especificações dos produtos desta categoria, em ordem
        @Size(max = 30)
        List<@NotBlank @Size(max = 60) String> specTemplate
) {
}
