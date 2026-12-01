-- Estoque opcional do produto: nulo = sem controle de quantidade
ALTER TABLE product
    ADD COLUMN stock_quantity INT NULL,
    ADD CONSTRAINT ck_product_stock_quantity CHECK (stock_quantity IS NULL OR stock_quantity >= 0);
