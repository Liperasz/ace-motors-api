-- Permissões de acesso (aulas 11 a 13): cada pessoa tem um conjunto de permissões, checadas com @PreAuthorize.
-- profile diz a quem a permissão é dada por padrão no cadastro (ADMINISTRATOR ou CLIENT)
CREATE TABLE permission (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    description VARCHAR(50) NOT NULL,
    profile     ENUM('ADMINISTRATOR', 'CLIENT') NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_permission_description UNIQUE (description)
) ENGINE=InnoDB;

CREATE TABLE person_permission (
    person_id     BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    PRIMARY KEY (person_id, permission_id),
    CONSTRAINT fk_person_permission_person     FOREIGN KEY (person_id)     REFERENCES person (id) ON DELETE CASCADE,
    CONSTRAINT fk_person_permission_permission FOREIGN KEY (permission_id) REFERENCES permission (id)
) ENGINE=InnoDB;
