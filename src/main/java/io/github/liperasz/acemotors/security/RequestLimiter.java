package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.service.exception.TooManyRequestsException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

// Limite simples de requisições por chave numa janela fixa (ex: validações de cupom por cliente por minuto).
// Fica em memória, com tamanho máximo: suficiente para uma instância só
@Component
public class RequestLimiter {

    private static final int MAX_ENTRIES = 10_000;

    private record Window(Instant start, int count) {
    }

    private final Map<String, Window> windows = new LinkedHashMap<>() {

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Window> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    // Conta mais uma requisição da chave; acima do máximo dentro da janela → 429 com o tempo de espera
    public synchronized void acquire(String key, int max, Duration window, String messageKey) {
        Instant now = Instant.now();
        Window current = windows.get(key);

        if (current == null || current.start().plus(window).isBefore(now)) {
            current = new Window(now, 0);
        }
        if (current.count() >= max) {
            long seconds = Duration.between(now, current.start().plus(window)).toSeconds() + 1;
            throw new TooManyRequestsException(messageKey, "Limite de " + max + " requisições atingido", seconds);
        }

        windows.put(key, new Window(current.start(), current.count() + 1));
    }
}
