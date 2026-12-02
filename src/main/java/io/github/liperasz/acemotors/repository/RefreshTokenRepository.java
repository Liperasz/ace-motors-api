package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByJti(String jti);

    // Encerra todas as sessões de uma pessoa (troca de senha, bloqueio, token roubado). Também tira a tolerância
    // dos tokens trocados há pouco: depois disso, nenhum token antigo da pessoa gera sessão nova
    @Modifying
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.rotatedAt = null
            where t.person.id = :personId and (t.revokedAt is null or t.rotatedAt is not null)""")
    int revokeAllActive(Long personId, Instant now);

    // Rotação numa única instrução: só uma requisição troca o token; as outras com o mesmo token recebem 0
    @Modifying
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.rotatedAt = :now
            where t.jti = :jti and t.revokedAt is null""")
    int rotate(String jti, Instant now);
}
