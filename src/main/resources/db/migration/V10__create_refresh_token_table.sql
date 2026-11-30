-- Refresh tokens emitidos (aulas 07 a 09 e 14). O token em si fica só no cookie do navegador;
-- aqui fica o registro dele (pelo jti), para poder revogar no logout, na troca de senha e quando um
-- token já usado aparece de novo (sinal de roubo)
CREATE TABLE refresh_token (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    jti        VARCHAR(36) NOT NULL,
    person_id  BIGINT      NOT NULL,
    client_id  VARCHAR(50) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6),
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_refresh_token_jti UNIQUE (jti),
    CONSTRAINT fk_refresh_token_person FOREIGN KEY (person_id) REFERENCES person (id) ON DELETE CASCADE
) ENGINE=InnoDB;
