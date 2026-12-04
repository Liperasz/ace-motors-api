-- ---------------------------------------------------------------------
-- Dados de exemplo para testar a API
-- A senha de todos é "senha12345"; a V7 troca o texto pelo hash BCrypt
-- ---------------------------------------------------------------------

-- Pessoas: 1 administrador e 2 clientes
INSERT INTO person (id, name, email, password_hash, created_at, updated_at) VALUES
    (1, 'Administrador Ace', 'admin@acemotors.com', 'senha12345', NOW(6), NOW(6)),
    (2, 'Ana Souza',         'ana@email.com',       'senha12345', NOW(6), NOW(6)),
    (3, 'Bruno Lima',        'bruno@email.com',     'senha12345', NOW(6), NOW(6));

INSERT INTO administrator (id) VALUES (1);

INSERT INTO client (id, status) VALUES
    (2, 'ACTIVE'),
    (3, 'ACTIVE');

INSERT INTO address (person_id, street, number, complement, neighborhood, city, state, zip_code, active, created_at) VALUES
    (2, 'Av. Brasil',         '1500', 'Ap 12', 'Centro',       'Cascavel', 'PR', '85800-000', 1, NOW(6)),
    (3, 'Rua Paraná',         '320',  NULL,    'Jardim Gramado', 'Toledo', 'PR', '85900-000', 1, NOW(6));

INSERT INTO phone (person_id, number, created_at) VALUES
    (2, '45999998888', NOW(6)),
    (3, '45988887777', NOW(6));

-- Catálogo: veículos de luxo da marca Ace (fictícia, mas plausíveis), com preços em reais.
-- Cada produto tem uma categoria de tipo (Carros...) e uma de propulsão (Elétricos, Combustão, Híbridos)
INSERT INTO category (id, name, description, category_group, display_order) VALUES
    (1, 'Carros',    'Superesportivos, hipercarros e carros de luxo',      'VEHICLE_TYPE', 1),
    (2, 'Elétricos', 'Veículos 100% elétricos',                            'TECHNOLOGY',   1),
    (3, 'Combustão', 'Veículos com motor a combustão',                     'TECHNOLOGY',   3),
    (4, 'Híbridos',  'Veículos que combinam motor a combustão e elétrico', 'TECHNOLOGY',   2);

INSERT INTO product (id, name, description, price, image_url, status, created_at, updated_at) VALUES
    (1, 'Ace Voltage R',    'Hipercarro 100% elétrico com quatro motores e 2.150 cv',          15000000.00, NULL, 'ACTIVE',       NOW(6), NOW(6)),
    (2, 'Ace Silverline E', 'Sedã esportivo elétrico com tração integral',                      1400000.00, NULL, 'ACTIVE',       NOW(6), NOW(6)),
    (3, 'Ace Stormbreaker', 'Superesportivo híbrido plug-in com motor V12',                     5500000.00, NULL, 'ACTIVE',       NOW(6), NOW(6)),
    (4, 'Ace Monarch V16',  'Hipercarro híbrido com motor V16, série limitada a 250 unidades', 25000000.00, NULL, 'OUT_OF_STOCK', NOW(6), NOW(6)),
    (5, 'Ace Apex RS',      'Esportivo de pista com motor aspirado de 4.0 litros',              2300000.00, NULL, 'ACTIVE',       NOW(6), NOW(6)),
    (6, 'Ace Heritage V12', 'Gran turismo com motor V12 aspirado de 830 cv, fora de linha',     4200000.00, NULL, 'INACTIVE',     NOW(6), NOW(6));

INSERT INTO product_category (product_id, category_id) VALUES
    (1, 1), (1, 2),
    (2, 1), (2, 2),
    (3, 1), (3, 4),
    (4, 1), (4, 4),
    (5, 1), (5, 3),
    (6, 1), (6, 3);

-- Cupons
INSERT INTO coupon (code, type, value, start_date, expiration_date, max_usage, current_usage, active) VALUES
    ('ACE10',     'PERCENTAGE',  10.00,    '2026-01-01', '2027-12-31', 100, 0, 1),
    ('MENOS5000', 'FIXED_VALUE', 5000.00,  '2026-01-01', '2027-12-31', 20,  0, 1),
    ('BLACK2025', 'PERCENTAGE',  15.00,    '2025-11-01', '2025-11-30', 50,  0, 1);
