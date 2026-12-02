package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.service.PersonService;
import io.github.liperasz.acemotors.service.exception.TooManyRequestsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

// Proteção contra quem tenta adivinhar senhas, com dois limites:
// 1. por e-mail, venha de qualquer IP: depois de N senhas erradas o login daquele e-mail espera um tempo que
//    dobra a cada novo bloqueio (1 min, 2, 4... até LOGIN_LOCK_MINUTES). Trocar de IP não zera a contagem, e quem
//    erra a senha de outra pessoa de propósito só a trava por pouco tempo;
// 2. por IP: senhas erradas para muitos e-mails diferentes (pulverização) travam aquele IP.
// Fica em memória e com tamanho máximo: suficiente para uma instância só (reiniciar a API zera tudo)
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private static final Duration FIRST_LOCK = Duration.ofMinutes(1);

    // Teto de entradas guardadas: as mais antigas saem primeiro
    private static final int MAX_ENTRIES = 10_000;

    private static final class EmailAttempts {

        private int failures;

        private int locks;

        private Instant lastFailure;

        private Instant lockedUntil;
    }

    private static final class IpAttempts {

        private final Set<String> emails = new HashSet<>();

        private Instant windowStart = Instant.now();

        private Instant lockedUntil;
    }

    private final Map<String, EmailAttempts> emails = bounded();

    private final Map<String, IpAttempts> ips = bounded();

    private final int maxFailures;

    private final Duration maxLock;

    private final int ipMaxAccounts;

    public LoginAttemptService (@Value("${app.security.login.max-failures}") int maxFailures,
                                @Value("${app.security.login.lock-minutes}") long lockMinutes,
                                @Value("${app.security.login.ip-max-accounts}") int ipMaxAccounts) {
        this.maxFailures = maxFailures;
        this.maxLock = Duration.ofMinutes(lockMinutes);
        this.ipMaxAccounts = ipMaxAccounts;
    }

    // Chamado antes de conferir a senha: recusa com 429 se o e-mail ou o IP estão travados
    public synchronized void checkAllowed(String ip, String username) {

        IpAttempts ipAttempts = ips.get(ip);
        if (ipAttempts != null && isLocked(ipAttempts.lockedUntil)) {
            throw tooManyAttempts(ipAttempts.lockedUntil, "IP travado por senhas erradas em muitas contas");
        }

        EmailAttempts emailAttempts = emails.get(key(username));
        if (emailAttempts != null && isLocked(emailAttempts.lockedUntil)) {
            throw tooManyAttempts(emailAttempts.lockedUntil, "Login travado por excesso de senhas erradas");
        }
    }

    public synchronized void recordFailure(String ip, String username) {
        Instant now = Instant.now();
        String email = key(username);

        EmailAttempts emailAttempts = emails.computeIfAbsent(email, k -> new EmailAttempts());
        // Um erro antigo (mais velho que o bloqueio máximo) não soma com os novos
        if (emailAttempts.lastFailure != null && emailAttempts.lastFailure.plus(maxLock).isBefore(now)) {
            emailAttempts.failures = 0;
            emailAttempts.locks = 0;
        }
        emailAttempts.failures++;
        emailAttempts.lastFailure = now;

        if (emailAttempts.failures >= maxFailures) {
            emailAttempts.locks++;
            emailAttempts.failures = 0;
            emailAttempts.lockedUntil = now.plus(lockDuration(emailAttempts.locks));
            log.warn("Login travado até {} depois de {} senhas erradas (IP {})", emailAttempts.lockedUntil,
                    maxFailures, ip);
        }

        IpAttempts ipAttempts = ips.computeIfAbsent(ip, k -> new IpAttempts());
        if (ipAttempts.windowStart.plus(maxLock).isBefore(now)) {
            ipAttempts.emails.clear();
            ipAttempts.windowStart = now;
        }
        ipAttempts.emails.add(email);

        if (ipAttempts.emails.size() > ipMaxAccounts && !isLocked(ipAttempts.lockedUntil)) {
            ipAttempts.lockedUntil = now.plus(maxLock);
            log.warn("IP {} travado até {}: senhas erradas em {} contas diferentes", ip, ipAttempts.lockedUntil,
                    ipAttempts.emails.size());
        }
    }

    // Login certo zera a contagem do e-mail (a do IP continua: pulverização pode acertar uma senha fraca)
    public synchronized void recordSuccess(String ip, String username) {
        emails.remove(key(username));
    }

    // 1 min, 2, 4, 8... até o máximo configurado
    private Duration lockDuration(int locks) {
        Duration duration = FIRST_LOCK.multipliedBy(1L << Math.min(locks - 1, 20));
        return duration.compareTo(maxLock) > 0 ? maxLock : duration;
    }

    private TooManyRequestsException tooManyAttempts(Instant lockedUntil, String developerMessage) {
        long seconds = Duration.between(Instant.now(), lockedUntil).toSeconds() + 1;
        return new TooManyRequestsException("auth.too-many-attempts", developerMessage, seconds);
    }

    private boolean isLocked(Instant lockedUntil) {
        return lockedUntil != null && lockedUntil.isAfter(Instant.now());
    }

    // Mesma normalização do cadastro: variar maiúsculas ou espaços não cria uma contagem nova
    private String key(String username) {
        return PersonService.normalizeEmail(username);
    }

    private static <V> Map<String, V> bounded() {
        return new LinkedHashMap<>() {

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > MAX_ENTRIES;
            }
        };
    }
}
