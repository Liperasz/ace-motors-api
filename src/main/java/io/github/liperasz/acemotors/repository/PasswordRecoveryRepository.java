package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.PasswordRecovery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface PasswordRecoveryRepository extends JpaRepository<PasswordRecovery, Long> {

    // O banco guarda só o hash do token; a busca é pelo hash do token recebido
    Optional<PasswordRecovery> findByToken(String tokenHash);

    // Um pedido novo (ou a senha trocada) invalida os links anteriores que ainda não foram usados
    @Modifying
    @Query("update PasswordRecovery r set r.used = true where r.person.id = :personId and r.used = false")
    int invalidateAll(Long personId);

    void deleteByPersonId(Long personId);

    // Quantos links a pessoa pediu desde um momento (limite de pedidos por hora)
    long countByPersonIdAndCreatedAtAfter(Long personId, Instant since);
}
