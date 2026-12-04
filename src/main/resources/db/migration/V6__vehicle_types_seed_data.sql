-- ---------------------------------------------------------------------
-- Dados de exemplo: os demais tipos de veículo, além dos carros da V4
-- O "tipo de tecnologia" do catálogo também é uma categoria (Elétricos,
-- Combustão, Híbridos, do grupo TECHNOLOGY), filtrada pelo mesmo ?categoryId=
-- ---------------------------------------------------------------------

INSERT INTO category (id, name, description, category_group, display_order) VALUES
    (5, 'Motos',            'Superbikes e motocicletas de luxo',                   'VEHICLE_TYPE', 2),
    (6, 'Helicópteros',     'Helicópteros executivos e de uso pessoal',            'VEHICLE_TYPE', 4),
    (7, 'Micromobilidade',  'Patinetes e bicicletas elétricas de alto desempenho', 'VEHICLE_TYPE', 6),
    (8, 'Jatos executivos', 'Aviões a jato para viagens executivas',               'VEHICLE_TYPE', 5),
    (9, 'Embarcações',      'Lanchas e iates',                                     'VEHICLE_TYPE', 3);

INSERT INTO product (id, name, description, price, image_url, status, created_at, updated_at) VALUES
    (7,  'Ace Whirlwind H6', 'Helicóptero monomotor para até seis passageiros',           22000000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (8,  'Ace Zipline S',    'Patinete elétrico de alto desempenho com dois motores',        30000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (9,  'Ace Razor V4',     'Superbike com motor V4 de 1.100 cc',                          230000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (10, 'Ace Altitude 300', 'Jato executivo leve para até dez passageiros',              60000000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (11, 'Ace Wavecrest E8', 'Lancha elétrica com hidrofólios, que navega acima da água',  2200000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (12, 'Ace Oceanic 80',   'Iate de 80 pés com quatro suítes e flybridge',              45000000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (13, 'Ace Altitude 600', 'Jato executivo de longo alcance para voos intercontinentais', 95000000.00, NULL, 'ACTIVE', NOW(6), NOW(6)),
    (14, 'Ace Razor E',      'Moto elétrica esportiva com 300 km de autonomia',             180000.00, NULL, 'ACTIVE', NOW(6), NOW(6));

INSERT INTO product_category (product_id, category_id) VALUES
    (7, 6),  (7, 3),
    (8, 7),  (8, 2),
    (9, 5),  (9, 3),
    (10, 8), (10, 3),
    (11, 9), (11, 2),
    (12, 9), (12, 3),
    (13, 8), (13, 3),
    (14, 5), (14, 2);
