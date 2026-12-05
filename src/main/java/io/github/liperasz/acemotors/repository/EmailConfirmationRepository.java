package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.EmailConfirmation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface EmailConfirmationRepository extends JpaRepository<EmailConfirmation, Long> {

    // Só vale o código mais novo que ainda não foi usado nem invalidado
    Optional<EmailConfirmation> findFirstByPersonIdAndUsedFalseOrderByCreatedAtDesc(Long personId);

    // Um código novo invalida os anteriores
    @Modifying
    @Query("update EmailConfirmation c set c.used = true where c.person.id = :personId and c.used = false")
    int invalidateAll(Long personId);

    void deleteByPersonId(Long personId);

    // Quantos códigos a pessoa pediu desde um momento (limite de reenvios por hora)
    long countByPersonIdAndCreatedAtAfter(Long personId, Instant since);
}
