package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.category.CategoryRequest;
import io.github.liperasz.acemotors.dto.category.CategoryResponse;
import io.github.liperasz.acemotors.entity.Category;
import io.github.liperasz.acemotors.enums.CategoryGroup;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Catálogo - Categorias", description = "Leitura pública; escrita do administrador")
@RestController
@RequestMapping("/categories")
public class CategoryController {

    private final CategoryService categoryService;

    private final ApplicationEventPublisher publisher;

    public CategoryController (CategoryService categoryService, ApplicationEventPublisher publisher) {
        this.categoryService = categoryService;
        this.publisher = publisher;
    }

    // GET /categories?name=&group=VEHICLE_TYPE&page=0&size=10&sort=displayOrder
    @Operation(summary = "Listar categorias (todas ou de um grupo)")
    @GetMapping
    public Page<CategoryResponse> findAll(@RequestParam(defaultValue = "") String name,
                                          @RequestParam(required = false) CategoryGroup group, Pageable pageable) {
        return categoryService.findAll(name, group, pageable).map(CategoryResponse::from);
    }

    @Operation(summary = "Buscar categoria")
    @GetMapping("/{id}")
    public CategoryResponse findById(@PathVariable Long id) {
        return CategoryResponse.from(categoryService.findById(id));
    }

    // Rótulos de costume das especificações, para o formulário de produto já começar com eles
    @Operation(summary = "Modelo de especificações da categoria")
    @GetMapping("/{id}/spec-template")
    public List<String> findSpecTemplate(@PathVariable Long id) {
        return List.copyOf(categoryService.findById(id).getSpecTemplate());
    }

    // 201 Created + header Location (adicionado pelo ResourceCreatedListener)
    @PreAuthorize("hasAuthority('ROLE_REGISTER_CATEGORY')")
    @Operation(summary = "Cadastrar categoria")
    @PostMapping
    public ResponseEntity<CategoryResponse> create(@Valid @RequestBody CategoryRequest request,
                                                   HttpServletResponse response) {
        Category category = categoryService.create(request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, category.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(CategoryResponse.from(category));
    }

    @PreAuthorize("hasAuthority('ROLE_REGISTER_CATEGORY')")
    @Operation(summary = "Atualizar categoria")
    @PutMapping("/{id}")
    public CategoryResponse update(@PathVariable Long id, @Valid @RequestBody CategoryRequest request) {
        return CategoryResponse.from(categoryService.update(id, request));
    }

    // 204 No Content: deu certo, mas não há nada para devolver
    @PreAuthorize("hasAuthority('ROLE_REMOVE_CATEGORY')")
    @Operation(summary = "Excluir categoria")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        categoryService.delete(id);
    }
}
