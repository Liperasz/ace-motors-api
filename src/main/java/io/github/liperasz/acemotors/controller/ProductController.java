package io.github.liperasz.acemotors.controller;

import io.github.liperasz.acemotors.dto.product.*;
import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.entity.Product;
import io.github.liperasz.acemotors.event.ResourceCreatedEvent;
import io.github.liperasz.acemotors.repository.filter.ProductFilter;
import io.github.liperasz.acemotors.security.CurrentUser;
import io.github.liperasz.acemotors.service.ProductService;
import io.github.liperasz.acemotors.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@Tag(name = "Catálogo - Produtos", description = "Leitura pública; escrita do administrador")
@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService productService;

    private final ReviewService reviewService;

    private final ApplicationEventPublisher publisher;

    private final CurrentUser currentUser;

    public ProductController (ProductService productService, ReviewService reviewService,
                              ApplicationEventPublisher publisher, CurrentUser currentUser) {
        this.productService = productService;
        this.reviewService = reviewService;
        this.publisher = publisher;
        this.currentUser = currentUser;
    }

    // GET /products?name=&minPrice=&maxPrice=&categoryId=&status=&page=&size=&sort=
    @Operation(summary = "Listar produtos com filtros")
    @GetMapping
    public Page<ProductResponse> filter(ProductFilter filter, Pageable pageable) {
        Page<Product> products = productService.filter(filter, pageable, currentUser.isAdministrator());

        // As avaliações dos produtos da página vêm em uma consulta só
        Map<Long, ProductRating> ratings = reviewService.ratingsOf(products.map(Product::getId).getContent());

        return products.map(product -> ProductResponse.from(product, ratings.get(product.getId())));
    }

    // GET /products?summary -> mesmos filtros, resposta resumida para o catálogo
    @Operation(summary = "Listar produtos em formato resumido (?summary)")
    @GetMapping(params = "summary")
    public Page<ProductSummary> summarize(ProductFilter filter, Pageable pageable) {
        Page<ProductSummary> products = productService.summarize(filter, pageable, currentUser.isAdministrator());
        Map<Long, ProductRating> ratings = reviewService.ratingsOf(products.map(ProductSummary::id).getContent());

        return products.map(product -> product.withRating(ratings.get(product.id())));
    }

    @Operation(summary = "Buscar produto")
    @GetMapping("/{id}")
    public ProductResponse findById(@PathVariable Long id) {
        return toResponse(productService.findVisible(id, currentUser.isAdministrator()));
    }

    @PreAuthorize("hasAuthority('ROLE_REGISTER_PRODUCT')")
    @Operation(summary = "Cadastrar produto")
    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductRequest request,
                                                  HttpServletResponse response) {
        Product product = productService.create(request);
        publisher.publishEvent(new ResourceCreatedEvent(this, response, product.getId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(product));
    }

    @PreAuthorize("hasAuthority('ROLE_REGISTER_PRODUCT')")
    @Operation(summary = "Atualizar produto")
    @PutMapping("/{id}")
    public ProductResponse update(@PathVariable Long id, @Valid @RequestBody ProductRequest request) {
        return toResponse(productService.update(id, request));
    }

    @PreAuthorize("hasAuthority('ROLE_REMOVE_PRODUCT')")
    @Operation(summary = "Excluir produto")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        productService.delete(id);
    }

    // Atualização parcial: só o status
    @PreAuthorize("hasAuthority('ROLE_REGISTER_PRODUCT')")
    @Operation(summary = "Mudar o status do produto")
    @PutMapping("/{id}/status")
    public ProductResponse changeStatus(@PathVariable Long id, @Valid @RequestBody ProductStatusRequest request) {
        return toResponse(productService.changeStatus(id, request, currentUser.personId()));
    }

    @PreAuthorize("hasAuthority('ROLE_REGISTER_PRODUCT')")
    @Operation(summary = "Histórico de status do produto")
    @GetMapping("/{id}/status-history")
    public Page<ProductStatusHistoryResponse> findStatusHistory(@PathVariable Long id, Pageable pageable) {
        return productService.findStatusHistory(id, pageable).map(ProductStatusHistoryResponse::from);
    }

    // Upload da imagem (multipart/form-data, campo "file", só WebP)
    @PreAuthorize("hasAuthority('ROLE_REGISTER_PRODUCT')")
    @Operation(summary = "Enviar ou trocar a imagem (WebP)")
    @PostMapping(path = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProductResponse updateImage(@PathVariable Long id, @RequestParam MultipartFile file) {
        return toResponse(productService.updateImage(id, file));
    }

    @PreAuthorize("hasAuthority('ROLE_REGISTER_PRODUCT')")
    @Operation(summary = "Remover a imagem")
    @DeleteMapping("/{id}/image")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeImage(@PathVariable Long id) {
        productService.removeImage(id);
    }

    // Produto com a média e a quantidade das avaliações
    private ProductResponse toResponse(Product product) {
        return ProductResponse.from(product, reviewService.ratingOf(product.getId()));
    }
}
