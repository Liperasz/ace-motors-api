-- Quando o refresh token foi trocado por um novo (rotação). Separa a troca do logout e do encerramento das
-- sessões: só um token trocado há poucos segundos pode ser reapresentado (várias abas renovando juntas)
ALTER TABLE refresh_token ADD COLUMN rotated_at DATETIME(6) NULL;
