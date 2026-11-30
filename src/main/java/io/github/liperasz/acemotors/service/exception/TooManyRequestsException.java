package io.github.liperasz.acemotors.service.exception;

import org.springframework.http.HttpStatus;

// Limite de tentativas atingido (RNF-A08): vira 429 com o cabeçalho Retry-After (segundos até liberar)
public class TooManyRequestsException extends BusinessException {

    private final long retryAfterSeconds;

    public TooManyRequestsException (String messageKey, String developerMessage, long retryAfterSeconds) {
        super(messageKey, developerMessage, HttpStatus.TOO_MANY_REQUESTS);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
