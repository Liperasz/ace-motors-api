package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.product.ProductRequest;
import io.github.liperasz.acemotors.dto.product.ProductStatusRequest;
import io.github.liperasz.acemotors.dto.product.ProductSummary;
import io.github.liperasz.acemotors.entity.Category;
import io.github.liperasz.acemotors.entity.OrderItem;
import io.github.liperasz.acemotors.entity.Orders;
import io.github.liperasz.acemotors.entity.Product;
import io.github.liperasz.acemotors.entity.ProductImage;
import io.github.liperasz.acemotors.entity.ProductSpec;
import io.github.liperasz.acemotors.entity.ProductStatusHistory;
import io.github.liperasz.acemotors.enums.ProductStatus;
import io.github.liperasz.acemotors.repository.CategoryRepository;
import io.github.liperasz.acemotors.repository.ProductImageRepository;
import io.github.liperasz.acemotors.repository.ProductRepository;
import io.github.liperasz.acemotors.repository.ProductStatusHistoryRepository;
import io.github.liperasz.acemotors.repository.filter.ProductFilter;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import io.github.liperasz.acemotors.util.PageableUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Service
public class ProductService {

    // Tamanho máximo da galeria de cada produto
    private static final int MAX_IMAGES = 12;

    private final ProductRepository productRepository;

    private final CategoryRepository categoryRepository;

    private final ProductStatusHistoryRepository historyRepository;

    private final AdministratorService administratorService;

    private final ImageStorageService imageStorageService;

    private final ProductImageRepository imageRepository;

    public ProductService (ProductRepository productRepository, CategoryRepository categoryRepository,
                           ProductStatusHistoryRepository historyRepository,
                           AdministratorService administratorService, ImageStorageService imageStorageService,
                           ProductImageRepository imageRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.historyRepository = historyRepository;
        this.administratorService = administratorService;
        this.imageStorageService = imageStorageService;
        this.imageRepository = imageRepository;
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

    // Ordenar por uma lista do produto (categorias, imagens, ficha) faria um join que repete o produto
    private void validateSort(Pageable pageable) {
        boolean sortsByCollection = pageable.getSort().stream()
                .map(order -> order.getProperty())
                .anyMatch(property -> property.startsWith("categories") || property.startsWith("images")
                        || property.startsWith("specs"));

        if (sortsByCollection) {
            throw new BusinessException("parameter.invalid",
                    "Não é possível ordenar produtos por categoria, imagem ou especificação");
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
        List<String> imageUrls = product.getImages().stream().map(ProductImage::getUrl).toList();

        productRepository.delete(product);
        productRepository.flush();
        imageUrls.forEach(imageStorageService::deleteAfterCommit);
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
        return historyRepository.findByProductIdOrderByUpdateTimeDescIdDesc(id, PageableUtils.fixedOrder(pageable));
    }

    // Acrescenta uma imagem no fim da galeria. O produto fica travado até o commit, então dois envios ao mesmo
    // tempo não pegam a mesma posição nem passam juntos do limite. Se a transação falhar, o arquivo novo é apagado
    @Transactional
    public ProductImage addImage(Long id, MultipartFile file, String altText) {
        Product product = findByIdForUpdate(id);

        if (product.getImages().size() >= MAX_IMAGES) {
            throw new BusinessException("product.image-limit",
                    "Produto " + id + " já tem " + MAX_IMAGES + " imagens");
        }

        String url = imageStorageService.saveWebp(file, "products");
        imageStorageService.deleteOnRollback(url);

        ProductImage image = new ProductImage();
        image.setProduct(product);
        image.setUrl(url);
        image.setAltText(StringUtils.hasText(altText) ? altText.trim() : null);
        image.setPosition(product.getImages().size());
        product.getImages().add(image);

        return imageRepository.save(image);
    }

    // Tira a imagem da galeria e fecha o buraco nas posições; o arquivo só é apagado depois do commit
    @Transactional
    public void removeImage(Long id, Long imageId) {
        Product product = findByIdForUpdate(id);
        ProductImage image = findImage(product, imageId);

        product.getImages().remove(image);
        renumber(product.getImages());

        imageStorageService.deleteAfterCommit(image.getUrl());
    }

    // Nova ordem da galeria: a lista precisa ter todas as imagens do produto, cada uma uma vez
    @Transactional
    public void reorderImages(Long id, List<Long> imageIds) {
        Product product = findByIdForUpdate(id);
        Map<Long, ProductImage> images = new HashMap<>();
        product.getImages().forEach(image -> images.put(image.getId(), image));

        if (imageIds.size() != images.size() || !images.keySet().equals(new HashSet<>(imageIds))) {
            throw new BusinessException("product.image-order-invalid",
                    "Esperados os ids " + images.keySet() + " sem repetição; recebidos " + imageIds);
        }

        // Só as posições mudam; a lista do produto volta ordenada (@OrderBy) na próxima leitura
        renumber(imageIds.stream().map(images::get).toList());
    }

    // Imagem de outro produto responde como se não existisse
    private ProductImage findImage(Product product, Long imageId) {
        return product.getImages().stream()
                .filter(image -> image.getId().equals(imageId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Imagem", imageId));
    }

    private void renumber(List<ProductImage> images) {

        for (int position = 0; position < images.size(); position++) {
            images.get(position).setPosition(position);
        }
    }

    // Trava o produto (SELECT ... FOR UPDATE) como primeira leitura da transação
    private Product findByIdForUpdate(Long id) {
        return productRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Produto", id));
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
