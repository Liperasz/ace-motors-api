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
