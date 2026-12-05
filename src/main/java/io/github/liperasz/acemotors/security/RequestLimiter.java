package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.service.exception.TooManyRequestsException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

// Limite simples de requisições por chave numa janela fixa (ex: validações de cupom por cliente por minuto,
// códigos de e-mail errados por IP por hora).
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
        check(key, max, window, messageKey);
        record(key, window);
    }

    // Só confere: 429 se a chave já atingiu o máximo na janela (usado quando só o erro conta, como o código errado)
    public synchronized void check(String key, int max, Duration window, String messageKey) {
        Instant now = Instant.now();
        Window current = windows.get(key);

        if (current != null && !current.start().plus(window).isBefore(now) && current.count() >= max) {
            long seconds = Duration.between(now, current.start().plus(window)).toSeconds() + 1;
            throw new TooManyRequestsException(messageKey, "Limite de " + max + " requisições atingido", seconds);
        }
    }

    // Só conta mais uma ocorrência da chave; a janela começa na primeira
    public synchronized void record(String key, Duration window) {
        Instant now = Instant.now();
        Window current = windows.get(key);

        if (current == null || current.start().plus(window).isBefore(now)) {
            current = new Window(now, 0);
        }

        windows.put(key, new Window(current.start(), current.count() + 1));
    }
}
