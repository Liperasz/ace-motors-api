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

-- Catálogo: veículos de luxo da marca Ace (fictícia, mas plausíveis), com preços em reais.
-- Cada produto tem uma categoria de tipo (Carros...) e uma de propulsão (Elétricos, Combustão, Híbridos)
INSERT INTO category (id, name, description) VALUES
    (1, 'Carros',    'Superesportivos, hipercarros e carros de luxo'),
    (2, 'Elétricos', 'Veículos 100% elétricos'),
    (3, 'Combustão', 'Veículos com motor a combustão'),
    (4, 'Híbridos',  'Veículos que combinam motor a combustão e elétrico');

INSERT INTO product (id, name, description, price, image_url, status, created_at, updated_at) VALUES
    (1, 'Ace Voltage R',    'Hipercarro 100% elétrico com quatro motores e 1.900 cv',          15000000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (2, 'Ace Silverline E', 'Sedã esportivo elétrico com tração integral',                      1400000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (3, 'Ace Stormbreaker', 'Superesportivo híbrido plug-in com motor V12',                     5500000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (4, 'Ace Monarch V16',  'Hipercarro híbrido com motor V16, série limitada a 250 unidades', 25000000.00, NULL, 'OUT_OF_STOCK', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (5, 'Ace Apex RS',      'Esportivo de pista com motor aspirado de 4.0 litros',              2300000.00, NULL, 'ACTIVE',       LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (6, 'Ace Heritage V12', 'Gran turismo com motor V12 aspirado de 800 cv, fora de linha',     4200000.00, NULL, 'INACTIVE',     LOCALTIMESTAMP(6), LOCALTIMESTAMP(6));

INSERT INTO product_category (product_id, category_id) VALUES
    (1, 1), (1, 2),
    (2, 1), (2, 2),
    (3, 1), (3, 4),
    (4, 1), (4, 4),
    (5, 1), (5, 3),
    (6, 1), (6, 3);

-- Cupons
INSERT INTO coupon (code, type, value, start_date, expiration_date, max_usage, current_usage, active) VALUES
    ('ACE10',     'PERCENTAGE',  10.00,    '2026-01-01', '2027-12-31', 100, 0, TRUE),
    ('MENOS5000', 'FIXED_VALUE', 5000.00,  '2026-01-01', '2027-12-31', 20, 0, TRUE),
    ('BLACK2025', 'PERCENTAGE',  15.00,    '2025-11-01', '2025-11-30', 50, 0, TRUE);

-- ===== V6__vehicle_types_seed_data.sql
-- ---------------------------------------------------------------------
-- Dados de exemplo: os demais tipos de veículo, além dos carros da V4
-- O "tipo de tecnologia" do catálogo também é uma categoria (Elétricos,
-- Combustão, Híbridos), filtrada pelo mesmo ?categoryId=
-- ---------------------------------------------------------------------

INSERT INTO category (id, name, description) VALUES
    (5, 'Motos',            'Superbikes e motocicletas de luxo'),
    (6, 'Helicópteros',     'Helicópteros executivos e de uso pessoal'),
    (7, 'Micromobilidade',  'Patinetes e bicicletas elétricas de alto desempenho'),
    (8, 'Jatos executivos', 'Aviões a jato para viagens executivas'),
    (9, 'Embarcações',      'Lanchas e iates');

INSERT INTO product (id, name, description, price, image_url, status, created_at, updated_at) VALUES
    (7,  'Ace Whirlwind H6', 'Helicóptero monomotor para até seis passageiros',           22000000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (8,  'Ace Zipline S',    'Patinete elétrico de alto desempenho com dois motores',        30000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (9,  'Ace Razor V4',     'Superbike com motor V4 de 1.100 cc',                          230000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (10, 'Ace Altitude 300', 'Jato executivo leve para até dez passageiros',              60000000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (11, 'Ace Wavecrest E8', 'Lancha elétrica com hidrofólios, que navega acima da água',  2200000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (12, 'Ace Oceanic 80',   'Iate de 80 pés com quatro suítes e flybridge',              45000000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (13, 'Ace Altitude 600', 'Jato executivo de médio porte para voos intercontinentais', 95000000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6)),
    (14, 'Ace Razor E',      'Moto elétrica esportiva com 200 km de autonomia',             180000.00, NULL, 'ACTIVE', LOCALTIMESTAMP(6), LOCALTIMESTAMP(6));

INSERT INTO product_category (product_id, category_id) VALUES
    (7, 6),  (7, 3),
    (8, 7),  (8, 2),
    (9, 5),  (9, 3),
    (10, 8), (10, 3),
    (11, 9), (11, 2),
    (12, 9), (12, 3),
    (13, 8), (13, 3),
    (14, 5), (14, 2);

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
