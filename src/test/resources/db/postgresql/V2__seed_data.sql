-- Dados de exemplo portados para PostgreSQL, SÓ PARA OS TESTES DE PORTABILIDADE.
-- Gerado de V4, V6, V7 e V9 de src/main/resources/db/migration trocando a função de data atual do MySQL por LOCALTIMESTAMP(6)
-- e 1/0 por TRUE/FALSE nas colunas booleanas; no fim, as sequências passam dos ids fixos.

-- ===== V4__seed_data.sql
-- ---------------------------------------------------------------------
-- Dados de exemplo para testar a API
-- A senha de todos é "senha12345"; a V7 troca o texto pelo hash BCrypt
-- ---------------------------------------------------------------------

-- Pessoas: 1 administrador e 2 clientes
INSERT INTO person (id, name, email, password_hash, created_at, updated_at) VALUES
    (1, 'Administrador Ace', 'admin@acemotors.com', 'senha12345', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (2, 'Ana Souza',         'ana@email.com',       'senha12345', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (3, 'Bruno Lima',        'bruno@email.com',     'senha12345', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6));

INSERT INTO administrator (id) VALUES (1);

INSERT INTO client (id, status) VALUES
    (2, 'ACTIVE'),
    (3, 'ACTIVE');

INSERT INTO address (person_id, street, number, complement, neighborhood, city, state, zip_code, active, created_at) VALUES
    (2, 'Av. Brasil',         '1500', 'Ap 12', 'Centro',       'Cascavel', 'PR', '85800-000', TRUE, LOCALTIMESTAMP(6)),
    (3, 'Rua Paraná',         '320',  NULL,    'Jardim Gramado', 'Toledo', 'PR', '85900-000', TRUE, LOCALTIMESTAMP(6));

INSERT INTO phone (person_id, number, created_at) VALUES
    (2, '45999998888', LOCALTIMESTAMP(6)),
    (3, '45988887777', LOCALTIMESTAMP(6));

-- Catálogo
INSERT INTO category (id, name, description) VALUES
    (1, 'Hipercarros', 'Carros de altíssimo desempenho e produção limitada'),
    (2, 'Elétricos',   'Veículos 100% elétricos'),
    (3, 'Esportivos',  'Carros esportivos de alta performance'),
    (4, 'Conceito',    'Protótipos e modelos futuristas');

INSERT INTO product (id, name, description, price, image_url, status, created_at, updated_at) VALUES
    (1, 'Ace Phantom X',   'Hipercarro elétrico de 1.500 cv',          3500000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (2, 'Ace Volt S',      'Sedã esportivo elétrico',                   890000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (3, 'Ace Thunder V12', 'Esportivo a combustão com motor V12',      1500000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (4, 'Ace Nebula',      'Conceito autônomo com cabine panorâmica',  5200000.00, NULL, 'OUT_OF_STOCK', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (5, 'Ace Spark GT',    'Esportivo elétrico de entrada',             450000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (6, 'Ace Legacy 1999', 'Edição clássica fora de linha',             780000.00, NULL, 'INACTIVE',     LOCALTIMESTAMP(6), LOCALTIMESTAMP(6));

INSERT INTO product_category (product_id, category_id) VALUES
    (1, 1), (1, 2),
    (2, 2), (2, 3),
    (3, 1), (3, 3),
    (4, 2), (4, 4),
    (5, 2), (5, 3),
    (6, 3);

-- Cupons
INSERT INTO coupon (code, type, value, start_date, expiration_date, max_usage, current_usage, active) VALUES
    ('ACE10',     'PERCENTAGE',  10.00,    '2026-01-01', '2027-12-31', 100, 0, TRUE),
    ('MENOS5000', 'FIXED_VALUE', 5000.00,  '2026-01-01', '2027-12-31', 20, 0, TRUE),
    ('BLACK2025', 'PERCENTAGE',  15.00,    '2025-11-01', '2025-11-30', 50, 0, TRUE);

-- ===== V6__technology_seed_data.sql
-- ---------------------------------------------------------------------
-- Dados de exemplo: tipos de tecnologia
-- O "tipo de tecnologia" do catálogo é uma categoria; o filtro é o mesmo
-- (?categoryId=). Aqui entram as categorias e os produtos do conceito da
-- Ace Motors que faltavam na V4
-- ---------------------------------------------------------------------

INSERT INTO category (id, name, description) VALUES
    (5, 'Autônomos',  'Veículos que dirigem sozinhos, sem motorista'),
    (6, 'Voadores',   'Veículos para deslocamento urbano vertical'),
    (7, 'Flutuantes', 'Veículos que dispensam contato com o chão');

INSERT INTO product (id, name, description, price, image_url, status, created_at, updated_at) VALUES
    (7, 'Ace Skyline', 'Carro voador elétrico para quatro passageiros', 4800000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (8, 'Ace Glide',   'Skate flutuante com estabilização automática',   95000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6));

-- O Ace Nebula (produto 4) já era descrito como autônomo
INSERT INTO product_category (product_id, category_id) VALUES
    (4, 5),
    (7, 2), (7, 6),
    (8, 2), (8, 7);

-- ===== V7__password_hash_seed_data.sql
-- Senhas dos dados de exemplo (V4) passam a ser guardadas com hash BCrypt.
-- A senha continua "senha12345"; o hash foi gerado pelo security/util/PasswordGenerator.
-- Só troca quem ainda está com a senha em texto puro
UPDATE person
SET password_hash = '$2a$10$/r4NBn.eMyGMY3ZzuXCEf.28Ax7zvMlAJybXnEJQTYVSc7VqaJIES'
WHERE id IN (1, 2, 3)
  AND password_hash = 'senha12345';

-- ===== V9__permission_seed_data.sql
-- Permissões do sistema e de quem são por padrão
INSERT INTO permission (id, description, profile) VALUES
    (1,  'ROLE_REGISTER_PRODUCT',       'ADMINISTRATOR'),
    (2,  'ROLE_REMOVE_PRODUCT',         'ADMINISTRATOR'),
    (3,  'ROLE_REGISTER_CATEGORY',      'ADMINISTRATOR'),
    (4,  'ROLE_REMOVE_CATEGORY',        'ADMINISTRATOR'),
    (5,  'ROLE_SEARCH_CLIENT',          'ADMINISTRATOR'),
    (6,  'ROLE_BLOCK_CLIENT',           'ADMINISTRATOR'),
    (7,  'ROLE_SEARCH_ORDER',           'ADMINISTRATOR'),
    (8,  'ROLE_UPDATE_ORDER_STATUS',    'ADMINISTRATOR'),
    (9,  'ROLE_SEARCH_PAYMENT',         'ADMINISTRATOR'),
    (10, 'ROLE_REGISTER_COUPON',        'ADMINISTRATOR'),
    (11, 'ROLE_SEARCH_COUPON',          'ADMINISTRATOR'),
    (12, 'ROLE_REMOVE_COUPON',          'ADMINISTRATOR'),
    (13, 'ROLE_VIEW_REPORTS',           'ADMINISTRATOR'),
    (14, 'ROLE_REGISTER_ADMINISTRATOR', 'ADMINISTRATOR'),
    (15, 'ROLE_SEARCH_ADMINISTRATOR',   'ADMINISTRATOR'),
    (16, 'ROLE_REMOVE_ADMINISTRATOR',   'ADMINISTRATOR'),
    (17, 'ROLE_MODERATE_REVIEW',        'ADMINISTRATOR'),
    (18, 'ROLE_MANAGE_ACCOUNT',         'CLIENT'),
    (19, 'ROLE_MANAGE_CART',            'CLIENT'),
    (20, 'ROLE_MANAGE_FAVORITES',       'CLIENT'),
    (21, 'ROLE_PLACE_ORDER',            'CLIENT'),
    (22, 'ROLE_PAY_ORDER',              'CLIENT'),
    (23, 'ROLE_REVIEW_PRODUCT',         'CLIENT');

-- Pessoas dos dados de exemplo (V4): o administrador recebe as de administrador e os clientes as de cliente
INSERT INTO person_permission (person_id, permission_id)
SELECT a.id, p.id FROM administrator a JOIN permission p ON p.profile = 'ADMINISTRATOR';

INSERT INTO person_permission (person_id, permission_id)
SELECT c.id, p.id FROM client c JOIN permission p ON p.profile = 'CLIENT';

-- Os ids fixos acima não avançam a identidade (no MySQL o AUTO_INCREMENT avança sozinho)
SELECT setval(pg_get_serial_sequence('person', 'id'), (SELECT MAX(id) FROM person));
SELECT setval(pg_get_serial_sequence('category', 'id'), (SELECT MAX(id) FROM category));
SELECT setval(pg_get_serial_sequence('product', 'id'), (SELECT MAX(id) FROM product));
SELECT setval(pg_get_serial_sequence('permission', 'id'), (SELECT MAX(id) FROM permission));
SELECT setval(pg_get_serial_sequence('address', 'id'), (SELECT MAX(id) FROM address));
SELECT setval(pg_get_serial_sequence('phone', 'id'), (SELECT MAX(id) FROM phone));
SELECT setval(pg_get_serial_sequence('coupon', 'id'), (SELECT MAX(id) FROM coupon));
