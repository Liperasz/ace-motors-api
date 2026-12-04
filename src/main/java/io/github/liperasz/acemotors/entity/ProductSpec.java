package io.github.liperasz.acemotors.entity;

import jakarta.persistence.*;

// Uma linha da ficha técnica (ex: "Potência" / "1.900 cv"). Não tem id próprio: vive dentro da lista do produto,
// e a posição na lista é a ordem de exibição
@Embeddable
public class ProductSpec {

    @Column(nullable = false, length = 60)
    private String label;

    @Column(nullable = false, length = 100)
    private String value;

    public ProductSpec () {

    }

    public ProductSpec (String label, String value) {
        this.label = label;
        this.value = value;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}
