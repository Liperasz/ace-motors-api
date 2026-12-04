-- ---------------------------------------------------------------------
-- Galeria de imagens do produto (exterior, interior, detalhes), no lugar da imagem única.
-- A posição 0 é a capa, usada no catálogo e no carrinho
-- ---------------------------------------------------------------------

CREATE TABLE product_image (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    product_id BIGINT       NOT NULL,
    url        VARCHAR(255) NOT NULL,
    alt_text   VARCHAR(150),
    position   INT          NOT NULL,
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    -- Sem UNIQUE: ao reordenar, duas imagens trocam de posição no meio da gravação
    INDEX idx_product_image_position (product_id, position),
    CONSTRAINT fk_product_image_product FOREIGN KEY (product_id) REFERENCES product (id)
) ENGINE=InnoDB;
