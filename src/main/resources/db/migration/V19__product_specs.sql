-- ---------------------------------------------------------------------
-- Ficha técnica do produto: descrição longa e especificações por tipo de veículo
-- ---------------------------------------------------------------------

-- Texto editorial da página do veículo; a description continua sendo a frase curta
ALTER TABLE product ADD COLUMN long_description VARCHAR(5000);

-- Especificações como lista ordenada de rótulo e valor: as de um carro não são as de um helicóptero,
-- então não cabem em colunas fixas
CREATE TABLE product_spec (
    product_id BIGINT       NOT NULL,
    position   INT          NOT NULL,
    label      VARCHAR(60)  NOT NULL,
    value      VARCHAR(100) NOT NULL,
    PRIMARY KEY (product_id, position),
    CONSTRAINT fk_product_spec_product FOREIGN KEY (product_id) REFERENCES product (id)
) ENGINE=InnoDB;

-- Rótulos de costume de cada categoria, para o formulário do administrador já começar preenchido
CREATE TABLE category_spec_template (
    category_id BIGINT      NOT NULL,
    position    INT         NOT NULL,
    label       VARCHAR(60) NOT NULL,
    PRIMARY KEY (category_id, position),
    CONSTRAINT fk_category_spec_template_category FOREIGN KEY (category_id) REFERENCES category (id)
) ENGINE=InnoDB;
