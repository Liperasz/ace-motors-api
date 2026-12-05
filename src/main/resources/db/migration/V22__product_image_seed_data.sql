-- ---------------------------------------------------------------------
-- Dados de exemplo: galeria dos produtos que já têm renders.
-- Os arquivos ficam em src/main/resources/seed/products e são copiados para a pasta de uploads
-- na subida da API (config/SeedImagesConfig). Ordem: frente (capa), lateral, traseira e interior
-- (nas motos e na micromobilidade, a visão de quem pilota)
-- ---------------------------------------------------------------------

INSERT INTO product_image (product_id, url, alt_text, position, created_at) VALUES
    (1, '/uploads/products/ace-voltage-r-front.webp', 'Ace Voltage R: frente', 0, NOW(6)),
    (1, '/uploads/products/ace-voltage-r-side.webp', 'Ace Voltage R: lateral', 1, NOW(6)),
    (1, '/uploads/products/ace-voltage-r-back.webp', 'Ace Voltage R: traseira', 2, NOW(6)),
    (1, '/uploads/products/ace-voltage-r-in.webp', 'Ace Voltage R: interior', 3, NOW(6)),
    (2, '/uploads/products/ace-silverline-e-front.webp', 'Ace Silverline E: frente', 0, NOW(6)),
    (2, '/uploads/products/ace-silverline-e-side.webp', 'Ace Silverline E: lateral', 1, NOW(6)),
    (2, '/uploads/products/ace-silverline-e-back.webp', 'Ace Silverline E: traseira', 2, NOW(6)),
    (2, '/uploads/products/ace-silverline-e-in.webp', 'Ace Silverline E: interior', 3, NOW(6)),
    (3, '/uploads/products/ace-stormbreaker-front.webp', 'Ace Stormbreaker: frente', 0, NOW(6)),
    (3, '/uploads/products/ace-stormbreaker-side.webp', 'Ace Stormbreaker: lateral', 1, NOW(6)),
    (3, '/uploads/products/ace-stormbreaker-back.webp', 'Ace Stormbreaker: traseira', 2, NOW(6)),
    (3, '/uploads/products/ace-stormbreaker-in.webp', 'Ace Stormbreaker: interior', 3, NOW(6)),
    (4, '/uploads/products/ace-monarch-v16-front.webp', 'Ace Monarch V16: frente', 0, NOW(6)),
    (4, '/uploads/products/ace-monarch-v16-side.webp', 'Ace Monarch V16: lateral', 1, NOW(6)),
    (4, '/uploads/products/ace-monarch-v16-back.webp', 'Ace Monarch V16: traseira', 2, NOW(6)),
    (4, '/uploads/products/ace-monarch-v16-in.webp', 'Ace Monarch V16: interior', 3, NOW(6)),
    (5, '/uploads/products/ace-apex-rs-front.webp', 'Ace Apex RS: frente', 0, NOW(6)),
    (5, '/uploads/products/ace-apex-rs-side.webp', 'Ace Apex RS: lateral', 1, NOW(6)),
    (5, '/uploads/products/ace-apex-rs-back.webp', 'Ace Apex RS: traseira', 2, NOW(6)),
    (5, '/uploads/products/ace-apex-rs-in.webp', 'Ace Apex RS: interior', 3, NOW(6)),
    (6, '/uploads/products/ace-heritage-v12-front.webp', 'Ace Heritage V12: frente', 0, NOW(6)),
    (6, '/uploads/products/ace-heritage-v12-side.webp', 'Ace Heritage V12: lateral', 1, NOW(6)),
    (6, '/uploads/products/ace-heritage-v12-back.webp', 'Ace Heritage V12: traseira', 2, NOW(6)),
    (6, '/uploads/products/ace-heritage-v12-in.webp', 'Ace Heritage V12: interior', 3, NOW(6)),
    (7, '/uploads/products/ace-whirlwind-h6-front.webp', 'Ace Whirlwind H6: frente', 0, NOW(6)),
    (7, '/uploads/products/ace-whirlwind-h6-side.webp', 'Ace Whirlwind H6: lateral', 1, NOW(6)),
    (7, '/uploads/products/ace-whirlwind-h6-back.webp', 'Ace Whirlwind H6: traseira', 2, NOW(6)),
    (7, '/uploads/products/ace-whirlwind-h6-in.webp', 'Ace Whirlwind H6: interior', 3, NOW(6)),
    (8, '/uploads/products/ace-zipline-s-front.webp', 'Ace Zipline S: frente', 0, NOW(6)),
    (8, '/uploads/products/ace-zipline-s-side.webp', 'Ace Zipline S: lateral', 1, NOW(6)),
    (8, '/uploads/products/ace-zipline-s-back.webp', 'Ace Zipline S: traseira', 2, NOW(6)),
    (8, '/uploads/products/ace-zipline-s-on.webp', 'Ace Zipline S: painel e guidão', 3, NOW(6)),
    (9, '/uploads/products/ace-razor-v4-front.webp', 'Ace Razor V4: frente', 0, NOW(6)),
    (9, '/uploads/products/ace-razor-v4-side.webp', 'Ace Razor V4: lateral', 1, NOW(6)),
    (9, '/uploads/products/ace-razor-v4-back.webp', 'Ace Razor V4: traseira', 2, NOW(6)),
    (9, '/uploads/products/ace-razor-v4-on.webp', 'Ace Razor V4: painel e guidão', 3, NOW(6));
