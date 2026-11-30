package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.service.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Proteção contra quem tenta adivinhar senhas (RNF-A08): conta as senhas erradas por IP + e-mail.
// Depois de N erros dentro da janela, o login desse e-mail a partir desse IP fica travado até a janela acabar.
// Login certo zera a contagem. Fica em memória: reiniciar a API zera tudo (suficiente para uma instância só)
@Service
public class LoginAttemptService {

    // Acima disso, limpa as entradas vencidas para o mapa não crescer sem limite
    private static final int CLEANUP_SIZE = 10_000;

    private record Attempts(int failures, Instant windowStart) {
    }

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    private final int maxFailures;

    private final Duration window;

    public LoginAttemptService (@Value("${app.security.login.max-failures}") int maxFailures,
                                @Value("${app.security.login.lock-minutes}") long lockMinutes) {
        this.maxFailures = maxFailures;
        this.window = Duration.ofMinutes(lockMinutes);
    }

    // Chamado antes de conferir a senha: recusa com 429 se o limite já foi atingido
    public void checkAllowed(String ip, String username) {
        Attempts current = attempts.get(key(ip, username));
        if (current == null || expired(current)) {
            return;
        }

        if (current.failures() >= maxFailures) {
            long seconds = Duration.between(Instant.now(), current.windowStart().plus(window)).toSeconds() + 1;
            throw new TooManyRequestsException("auth.too-many-attempts",
                    "Login de " + username + " travado por excesso de senhas erradas", seconds);
        }
    }

    public void recordFailure(String ip, String username) {
        if (attempts.size() > CLEANUP_SIZE) {
            attempts.values().removeIf(this::expired);
        }

        attempts.compute(key(ip, username), (k, current) -> current == null || expired(current)
                ? new Attempts(1, Instant.now())
                : new Attempts(current.failures() + 1, current.windowStart()));
    }

    public void recordSuccess(String ip, String username) {
        attempts.remove(key(ip, username));
    }

    private boolean expired(Attempts current) {
        return current.windowStart().plus(window).isBefore(Instant.now());
    }

    private String key(String ip, String username) {
        return ip + "|" + username.trim().toLowerCase();
    }
}
