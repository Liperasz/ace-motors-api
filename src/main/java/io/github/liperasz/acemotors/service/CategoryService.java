package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.category.CategoryRequest;
import io.github.liperasz.acemotors.entity.Category;
import io.github.liperasz.acemotors.enums.CategoryGroup;
import io.github.liperasz.acemotors.repository.CategoryRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;

    public CategoryService (CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    // group nulo = todas as categorias
    public Page<Category> findAll(String name, CategoryGroup group, Pageable pageable) {
        pageable = renameGroupSort(pageable);

        if (group == null) {
            return categoryRepository.findByNameContainingIgnoreCase(name, pageable);
        }
        return categoryRepository.findByNameContainingIgnoreCaseAndCategoryGroup(name, group, pageable);
    }

    // Na API o campo se chama "group" (como na resposta); na entidade, categoryGroup. Aceita os dois no sort
    private Pageable renameGroupSort(Pageable pageable) {
        Sort sort = Sort.by(pageable.getSort().stream()
                .map(order -> "group".equals(order.getProperty()) ? order.withProperty("categoryGroup") : order)
                .toList());
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    // Busca pelo id ou lança 404
    public Category findById(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Categoria", id));
    }

    @Transactional
    public Category create(CategoryRequest request) {
        validateUniqueName(request.name(), null);

        Category category = new Category();
        copyToEntity(request, category);
        return categoryRepository.save(category);
    }

    @Transactional
    public Category update(Long id, CategoryRequest request) {
        Category category = findById(id);
        validateUniqueName(request.name(), id);

        copyToEntity(request, category);
        return categoryRepository.save(category);
    }

    @Transactional
    public void delete(Long id) {
        // deleteById não avisa quando o id não existe, por isso busca antes
        Category category = findById(id);
        categoryRepository.delete(category);
        // flush força o banco a validar as FKs aqui (ex: categoria ainda ligada a produtos)
        categoryRepository.flush();
    }

    // Duas categorias com o mesmo nome virariam duas opções iguais no filtro do catálogo.
    // id = null na criação; na atualização é o id da categoria que está sendo alterada
    private void validateUniqueName(String name, Long id) {
        boolean inUse = id == null
                ? categoryRepository.existsByNameIgnoreCase(name)
                : categoryRepository.existsByNameIgnoreCaseAndIdNot(name, id);

        if (inUse) {
            throw new BusinessException("category.name-in-use", "Categoria " + name + " já existe",
                    HttpStatus.CONFLICT);
        }
    }

    private void copyToEntity(CategoryRequest request, Category category) {
        category.setName(request.name());
        category.setDescription(request.description());
        category.setCategoryGroup(request.group());
        category.setDisplayOrder(request.displayOrder());

        // O modelo enviado substitui o anterior
        category.getSpecTemplate().clear();
        if (request.specTemplate() != null) {
            request.specTemplate().forEach(label -> category.getSpecTemplate().add(label.trim()));
        }
    }
}
