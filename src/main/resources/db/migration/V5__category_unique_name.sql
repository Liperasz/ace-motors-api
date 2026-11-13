-- ---------------------------------------------------------------------
-- Nome de categoria passa a ser único (evita opções repetidas no filtro
-- do catálogo). A API já barra antes; o índice garante no banco
-- ---------------------------------------------------------------------
ALTER TABLE category ADD CONSTRAINT uk_category_name UNIQUE (name);
