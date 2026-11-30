package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.repository.RefreshTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

// Encerra as sessões (refresh tokens) de uma pessoa: bloqueio, desativação, anonimização e troca de senha.
// Fica fora do TokenService para funcionar também no profile basic-security (lá a tabela só fica vazia)
@Service
public class SessionService {

    private final RefreshTokenRepository refreshTokenRepository;

    public SessionService (RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    @Transactional
    public void revokeAll(Long personId) {
        refreshTokenRepository.revokeAllActive(personId, Instant.now());
    }
}
