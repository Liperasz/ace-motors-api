package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Category;
import io.github.liperasz.acemotors.enums.CategoryGroup;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    // Busca por parte do nome, sem diferenciar maiúsculas/minúsculas
    Page<Category> findByNameContainingIgnoreCase(String name, Pageable pageable);

    // A mesma busca, só dentro de um grupo (tipos de veículo ou tecnologias)
    Page<Category> findByNameContainingIgnoreCaseAndCategoryGroup(String name, CategoryGroup group, Pageable pageable);

    boolean existsByNameIgnoreCase(String name);

    // Mesmo nome, mas em outra categoria (usado na atualização)
    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
