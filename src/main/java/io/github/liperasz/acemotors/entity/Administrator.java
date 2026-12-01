package io.github.liperasz.acemotors.entity;

import io.github.liperasz.acemotors.enums.AdministratorStatus;
import jakarta.persistence.*;

@Entity
public class Administrator extends Person {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AdministratorStatus status = AdministratorStatus.ACTIVE;

    // Só o super administrador cria, edita, desativa e reativa administradores
    @Column(nullable = false)
    private boolean superAdmin;

    public Administrator () {

    }

    public AdministratorStatus getStatus() {
        return status;
    }

    public void setStatus(AdministratorStatus status) {
        this.status = status;
    }

    public boolean isSuperAdmin() {
        return superAdmin;
    }

    public void setSuperAdmin(boolean superAdmin) {
        this.superAdmin = superAdmin;
    }
}
