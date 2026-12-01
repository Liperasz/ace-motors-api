-- Administrador desativado em vez de excluído, e o papel de super administrador (gerencia os administradores)
ALTER TABLE administrator
    ADD COLUMN status      ENUM('ACTIVE', 'DISABLED') NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN super_admin BIT                        NOT NULL DEFAULT 0;
