-- Moderação lógica: a avaliação removida pelo administrador fica guardada (quem, quando e por quê), some do
-- catálogo e da média, e o item continua contando como avaliado
ALTER TABLE review
    ADD COLUMN removed_at     DATETIME(6)  NULL,
    ADD COLUMN removed_by_id  BIGINT       NULL,
    ADD COLUMN removal_reason VARCHAR(255) NULL,
    ADD CONSTRAINT fk_review_removed_by FOREIGN KEY (removed_by_id) REFERENCES administrator (id);
