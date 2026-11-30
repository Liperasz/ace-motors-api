-- Ciclo de vida da conta do cliente:
-- ACTIVE   = conta normal;
-- INACTIVE = o próprio cliente desativou; pode reativar dentro do prazo (30 dias). Depois disso o login é
--            recusado e os dados pessoais são anonimizados (LGPD), mantendo pedidos e relatórios;
-- BLOCKED  = bloqueada pelo administrador; não faz login até ser desbloqueada
ALTER TABLE client
    MODIFY status ENUM('ACTIVE', 'INACTIVE', 'BLOCKED') NOT NULL,
    ADD COLUMN deactivated_at DATETIME(6) NULL,
    ADD COLUMN anonymized_at  DATETIME(6) NULL;

ALTER TABLE client_status_history
    MODIFY previous_status ENUM('ACTIVE', 'INACTIVE', 'BLOCKED') NOT NULL,
    MODIFY new_status      ENUM('ACTIVE', 'INACTIVE', 'BLOCKED') NOT NULL;
