package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByJti(String jti);

    // Encerra todas as sessões de uma pessoa (troca de senha, bloqueio, token roubado)
    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.person.id = :personId and t.revokedAt is null")
    int revokeAllActive(Long personId, Instant now);
}
