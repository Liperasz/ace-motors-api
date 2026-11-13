-- ---------------------------------------------------------------------
-- Dados de exemplo: tipos de tecnologia (RF01)
-- O "tipo de tecnologia" do catálogo é uma categoria; o filtro é o mesmo
-- (?categoryId=). Aqui entram as categorias e os produtos do conceito da
-- Ace Motors que faltavam na V4
-- ---------------------------------------------------------------------

INSERT INTO category (id, name, description) VALUES
    (5, 'Autônomos',  'Veículos que dirigem sozinhos, sem motorista'),
    (6, 'Voadores',   'Veículos para deslocamento urbano vertical'),
    (7, 'Flutuantes', 'Veículos que dispensam contato com o chão');

INSERT INTO product (id, name, description, price, image_url, status, created_at, updated_at) VALUES
    (7, 'Ace Skyline', 'Carro voador elétrico para quatro passageiros', 4800000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (8, 'Ace Glide',   'Skate flutuante com estabilização automática',   95000.00, NULL, 'ACTIVE', NOW(6), NOW(6));

-- O Ace Nebula (produto 4) já era descrito como autônomo
INSERT INTO product_category (product_id, category_id) VALUES
    (4, 5),
    (7, 2), (7, 6),
    (8, 2), (8, 7);
