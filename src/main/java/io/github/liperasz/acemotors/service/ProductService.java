package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.product.ProductRequest;
import io.github.liperasz.acemotors.dto.product.ProductStatusRequest;
import io.github.liperasz.acemotors.dto.product.ProductSummary;
import io.github.liperasz.acemotors.entity.Category;
import io.github.liperasz.acemotors.entity.OrderItem;
import io.github.liperasz.acemotors.entity.Orders;
import io.github.liperasz.acemotors.entity.Product;
import io.github.liperasz.acemotors.entity.ProductSpec;
import io.github.liperasz.acemotors.entity.ProductStatusHistory;
import io.github.liperasz.acemotors.enums.ProductStatus;
import io.github.liperasz.acemotors.repository.CategoryRepository;
import io.github.liperasz.acemotors.repository.ProductRepository;
import io.github.liperasz.acemotors.repository.ProductStatusHistoryRepository;
import io.github.liperasz.acemotors.repository.filter.ProductFilter;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashSet;
import java.util.List;

@Service
public class ProductService {

    private final ProductRepository productRepository;

    private final CategoryRepository categoryRepository;

    private final ProductStatusHistoryRepository historyRepository;

    private final AdministratorService administratorService;

    private final ImageStorageService imageStorageService;

    public ProductService (ProductRepository productRepository, CategoryRepository categoryRepository,
                           ProductStatusHistoryRepository historyRepository,
                           AdministratorService administratorService, ImageStorageService imageStorageService) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.historyRepository = historyRepository;
        this.administratorService = administratorService;
        this.imageStorageService = imageStorageService;
    }

    // Catálogo: produto INACTIVE (fora de linha) só aparece para o administrador; OUT_OF_STOCK aparece para todos
    public Page<Product> filter(ProductFilter filter, Pageable pageable, boolean administrator) {
        validateSort(pageable);
        restrictToVisible(filter, administrator);
        return productRepository.filter(filter, pageable);
    }

    public Page<ProductSummary> summarize(ProductFilter filter, Pageable pageable, boolean administrator) {
        validateSort(pageable);
        restrictToVisible(filter, administrator);
        return productRepository.summarize(filter, pageable);
    }

    // Detalhe no catálogo: produto INACTIVE responde como se não existisse para quem não é administrador
    public Product findVisible(Long id, boolean administrator) {
        Product product = findById(id);

        if (!administrator && product.getStatus() == ProductStatus.INACTIVE) {
            throw new ResourceNotFoundException("Produto", id);
        }

        return product;
    }

    private void restrictToVisible(ProductFilter filter, boolean administrator) {

        if (!administrator) {
            filter.restrictToVisible();
        }
    }

    // Ordenar pelas categorias faria um join que repete o produto, uma vez para cada categoria dele
    private void validateSort(Pageable pageable) {
        boolean sortsByCategory = pageable.getSort().stream()
                .anyMatch(order -> order.getProperty().startsWith("categories"));

        if (sortsByCategory) {
            throw new BusinessException("parameter.invalid", "Não é possível ordenar produtos por categoria");
        }
    }

    public Product findById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Produto", id));
    }

    // Regra de negócio: só produto ACTIVE pode ir para o carrinho ou para um pedido
    public Product findAvailable(Long id) {
        Product product = findById(id);

        if (product.getStatus() != ProductStatus.ACTIVE) {
            throw new BusinessException("product.unavailable",
                    "Produto " + id + " está com status " + product.getStatus());
        }

        return product;
    }

    @Transactional
    public Product create(ProductRequest request) {
        Product product = new Product();
        product.setStatus(ProductStatus.ACTIVE);
        copyToEntity(request, product);
        return productRepository.save(product);
    }

    @Transactional
    public Product update(Long id, ProductRequest request) {
        Product product = findById(id);
        copyToEntity(request, product);
        return productRepository.save(product);
    }

    // Produto com histórico, pedidos, carrinho ou favoritos não pode ser excluído (o banco barra -> 400).
    // Nesses casos o certo é mudar o status para INACTIVE
    @Transactional
    public void delete(Long id) {
        Product product = findById(id);
        productRepository.delete(product);
        productRepository.flush();
        imageStorageService.deleteAfterCommit(product.getImageUrl());
    }

    // Atualização parcial: muda só o status e registra no histórico
    @Transactional
    public Product changeStatus(Long id, ProductStatusRequest request, Long adminId) {
        Product product = findById(id);

        if (product.getStatus() == request.status()) {
            throw new BusinessException("status.unchanged", "O produto já está com status " + request.status());
        }

        ProductStatusHistory history = new ProductStatusHistory();
        history.setProduct(product);
        history.setChangedBy(administratorService.findForAction(adminId));
        history.setPreviousStatus(product.getStatus());
        history.setNewStatus(request.status());
        history.setUpdateNotes(request.notes());
        historyRepository.save(history);

        product.setStatus(request.status());
        return productRepository.save(product);
    }

    public Page<ProductStatusHistory> findStatusHistory(Long id, Pageable pageable) {
        findById(id);
        return historyRepository.findByProductIdOrderByUpdateTimeDesc(id, pageable);
    }

    // Troca a imagem do produto. A antiga só é apagada depois do commit; a nova, se a transação falhar
    @Transactional
    public Product updateImage(Long id, MultipartFile file) {
        Product product = findById(id);
        String oldUrl = product.getImageUrl();
        String newUrl = imageStorageService.saveWebp(file, "products");
        imageStorageService.deleteOnRollback(newUrl);

        product.setImageUrl(newUrl);
        productRepository.save(product);

        imageStorageService.deleteAfterCommit(oldUrl);
        return product;
    }

    // Deixa o produto sem imagem (apaga o arquivo da pasta)
    @Transactional
    public void removeImage(Long id) {
        Product product = findById(id);
        String oldUrl = product.getImageUrl();

        product.setImageUrl(null);
        productRepository.save(product);

        imageStorageService.deleteAfterCommit(oldUrl);
    }

    // Pagamento aprovado: baixa das unidades de cada item (produtos com estoque controlado).
    // Se outro pedido levou as últimas unidades, a exceção desfaz a transação inteira (nenhuma cobrança fica)
    public void decreaseStock(Orders order) {

        for (OrderItem item : order.getItems()) {
            Product product = item.getProduct();
            if (product.getStockQuantity() == null) {
                continue;
            }

            if (productRepository.decreaseStock(product.getId(), item.getQuantity()) == 0) {
                throw new BusinessException("product.out-of-stock",
                        "Produto " + product.getId() + " não tem " + item.getQuantity() + " unidade(s) em estoque",
                        HttpStatus.CONFLICT);
            }

            // Última unidade vendida: o produto sai de venda sozinho
            if (productRepository.findStockQuantity(product.getId()) == 0
                    && product.getStatus() == ProductStatus.ACTIVE) {
                recordAutomaticStatus(product, ProductStatus.OUT_OF_STOCK, "Estoque esgotado");
            }
        }
    }

    // Pedido pago cancelado ou devolvido: as unidades voltam, e o produto esgotado volta a ser vendido
    public void increaseStock(Orders order) {

        for (OrderItem item : order.getItems()) {
            Product product = item.getProduct();
            if (productRepository.increaseStock(product.getId(), item.getQuantity()) == 0) {
                continue;
            }

            if (product.getStatus() == ProductStatus.OUT_OF_STOCK) {
                recordAutomaticStatus(product, ProductStatus.ACTIVE, "Estoque reposto");
            }
        }
    }

    // Mudança de status feita pelo sistema (sem administrador no histórico)
    private void recordAutomaticStatus(Product product, ProductStatus status, String notes) {
        ProductStatusHistory history = new ProductStatusHistory();
        history.setProduct(product);
        history.setPreviousStatus(product.getStatus());
        history.setNewStatus(status);
        history.setUpdateNotes(notes);
        historyRepository.save(history);

        product.setStatus(status);
        productRepository.save(product);
    }

    private void copyToEntity(ProductRequest request, Product product) {
        product.setName(request.name());
        product.setDescription(request.description());
        product.setLongDescription(request.longDescription());
        product.setPrice(request.price());
        product.setStockQuantity(request.stockQuantity());

        // Todas as categorias informadas precisam existir
        List<Category> categories = categoryRepository.findAllById(request.categoryIds());
        if (categories.size() != request.categoryIds().size()) {
            throw new BusinessException("product.category-not-found",
                    "Uma ou mais categorias não existem: " + request.categoryIds());
        }
        product.setCategories(new HashSet<>(categories));

        // A ficha enviada substitui a anterior, na ordem da lista
        product.getSpecs().clear();
        if (request.specs() != null) {
            request.specs().forEach(spec ->
                    product.getSpecs().add(new ProductSpec(spec.label().trim(), spec.value().trim())));
        }
    }
}
