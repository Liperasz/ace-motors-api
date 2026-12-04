package io.github.liperasz.acemotors.entity;

import io.github.liperasz.acemotors.enums.CategoryGroup;
import jakarta.persistence.*;

import java.util.Set;

@Entity
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String name;

    private String description;

    // "group" é palavra reservada no SQL, por isso a coluna se chama category_group
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CategoryGroup categoryGroup;

    // Ordem de exibição dentro do grupo (ex: a faixa de tipos de veículo da página inicial)
    private Integer displayOrder;

    @ManyToMany(mappedBy = "categories")
    private Set<Product> products;

    public Category () {

    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public CategoryGroup getCategoryGroup() {
        return categoryGroup;
    }

    public void setCategoryGroup(CategoryGroup categoryGroup) {
        this.categoryGroup = categoryGroup;
    }

    public Integer getDisplayOrder() {
        return displayOrder;
    }

    public void setDisplayOrder(Integer displayOrder) {
        this.displayOrder = displayOrder;
    }

    public Set<Product> getProducts() {
        return products;
    }

    public void setProducts(Set<Product> products) {
        this.products = products;
    }
}
