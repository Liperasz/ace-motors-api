package io.github.liperasz.acemotors.entity;

import io.github.liperasz.acemotors.enums.ClientStatus;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
public class Client extends Person{

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ClientStatus status = ClientStatus.ACTIVE;

    // Quando o próprio cliente desativou a conta (começa a contar o prazo para reativar)
    private Instant deactivatedAt;

    // Quando os dados pessoais foram trocados por dados anônimos (conta encerrada de vez)
    private Instant anonymizedAt;

    public Client () {

    }

    public ClientStatus getStatus() {
        return status;
    }

    public void setStatus(ClientStatus status) {
        this.status = status;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }

    public void setDeactivatedAt(Instant deactivatedAt) {
        this.deactivatedAt = deactivatedAt;
    }

    public Instant getAnonymizedAt() {
        return anonymizedAt;
    }

    public void setAnonymizedAt(Instant anonymizedAt) {
        this.anonymizedAt = anonymizedAt;
    }
}
