package io.github.liperasz.acemotors.repository.filter;

import io.github.liperasz.acemotors.enums.ProductStatus;

import java.math.BigDecimal;
import java.util.List;

// Parâmetros opcionais da pesquisa de produtos (vêm da URL: /products?name=&minPrice=...)
public class ProductFilter {

    private String name;

    private BigDecimal minPrice;

    private BigDecimal maxPrice;

    // Repetido na URL (?categoryId=5&categoryId=2): o produto precisa ter todas as categorias
    private List<Long> categoryId;

    private ProductStatus status;

    // Só produtos visíveis no catálogo (sem os INACTIVE). Não tem setter de propósito: não vem da URL,
    // quem liga é o service para quem não é administrador
    private boolean onlyVisible;

    public ProductFilter () {

    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public BigDecimal getMinPrice() {
        return minPrice;
    }

    public void setMinPrice(BigDecimal minPrice) {
        this.minPrice = minPrice;
    }

    public BigDecimal getMaxPrice() {
        return maxPrice;
    }

    public void setMaxPrice(BigDecimal maxPrice) {
        this.maxPrice = maxPrice;
    }

    public List<Long> getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(List<Long> categoryId) {
        this.categoryId = categoryId;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public void setStatus(ProductStatus status) {
        this.status = status;
    }

    public boolean isOnlyVisible() {
        return onlyVisible;
    }

    public void restrictToVisible() {
        this.onlyVisible = true;
    }
}
