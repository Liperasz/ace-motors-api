package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.entity.EmailConfirmation;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.repository.EmailConfirmationRepository;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.security.RequestLimiter;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;

// Confirmação do e-mail no cadastro: um código de 6 dígitos vai por e-mail e o cliente só entra depois de digitá-lo.
// Só o HMAC-SHA256 do código (com o segredo EMAIL_CODE_SECRET) fica no banco: com só um milhão de códigos possíveis,
// um SHA-256 puro seria revertido testando todos, e sem o segredo quem vazar o banco não descobre o código.
// Cada código aceita um número limitado de erros e vale por pouco tempo. Como esses limites são da conta, quem sabe
// o e-mail de outra pessoa poderia gastá-los: por isso também há limite por IP de códigos errados e de reenvios
@Service
public class EmailConfirmationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    // Só para desenvolvimento e testes sem EMAIL_CODE_SECRET; em produção a API não sobe sem ele (ProductionSetup)
    private static final String DEVELOPMENT_SECRET = "development-only-email-code-secret-not-for-production";

    private static final int MIN_SECRET_LENGTH = 32;

    private static final Duration IP_WINDOW = Duration.ofHours(1);

    private final PersonRepository personRepository;

    private final EmailConfirmationRepository confirmationRepository;

    private final MailService mailService;

    private final RequestLimiter requestLimiter;

    private final long expirationMinutes;

    private final int maxAttempts;

    private final long maxPerHour;

    private final int ipMaxFailuresPerHour;

    private final int ipMaxResendsPerHour;

    private final SecretKeySpec codeKey;

    public EmailConfirmationService (PersonRepository personRepository, EmailConfirmationRepository confirmationRepository,
                                     MailService mailService, RequestLimiter requestLimiter,
                                     @Value("${app.email-confirmation.expiration-minutes}") long expirationMinutes,
                                     @Value("${app.email-confirmation.max-attempts}") int maxAttempts,
                                     @Value("${app.email-confirmation.max-per-hour}") long maxPerHour,
                                     @Value("${app.email-confirmation.ip-max-failures-per-hour}")
                                     int ipMaxFailuresPerHour,
                                     @Value("${app.email-confirmation.ip-max-resends-per-hour}")
                                     int ipMaxResendsPerHour,
                                     @Value("${app.email-confirmation.code-secret:}") String codeSecret) {
        this.personRepository = personRepository;
        this.confirmationRepository = confirmationRepository;
        this.mailService = mailService;
        this.requestLimiter = requestLimiter;
        this.expirationMinutes = expirationMinutes;
        this.maxAttempts = maxAttempts;
        this.maxPerHour = maxPerHour;
        this.ipMaxFailuresPerHour = ipMaxFailuresPerHour;
        this.ipMaxResendsPerHour = ipMaxResendsPerHour;
        this.codeKey = new SecretKeySpec(secretOrDefault(codeSecret).getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    private static String secretOrDefault(String codeSecret) {
        if (codeSecret == null || codeSecret.isBlank()) {
            return DEVELOPMENT_SECRET;
        }
        if (codeSecret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException("EMAIL_CODE_SECRET precisa ter pelo menos " + MIN_SECRET_LENGTH
                    + " caracteres");
        }
        return codeSecret;
    }

    // Chamado antes de criar a conta: em produção sem e-mail, a conta nunca seria confirmada
    public void ensureAvailable() {
        if (!mailService.canDeliverAccessCodes()) {
            throw new BusinessException("email-confirmation.unavailable", "E-mail desligado em produção",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    // Gera um código novo e manda por e-mail (no cadastro). Os códigos anteriores da pessoa deixam de valer
    @Transactional
    public void sendCode(Person person) {
        confirmationRepository.invalidateAll(person.getId());

        String code = String.format("%06d", RANDOM.nextInt(1_000_000));

        EmailConfirmation confirmation = new EmailConfirmation();
        confirmation.setPerson(person);
        confirmation.setCodeHash(hash(code));
        confirmation.setAttempts(0);
        confirmation.setExpiresAt(Instant.now().plus(expirationMinutes, ChronoUnit.MINUTES));
        confirmationRepository.save(confirmation);

        mailService.sendEmailConfirmation(person.getId(), person.getEmail(), person.getName(), code,
                expirationMinutes);
    }

    // Reenvio pedido pela tela de confirmação. Termina sem erro (não revela quais e-mails têm conta);
    // conta inexistente, já confirmada ou acima do limite por hora não recebe nada.
    // Só o IP que pede reenvio demais (para qualquer e-mail) recebe 429
    @Transactional
    public void resend(String ip, String email) {
        ensureAvailable();
        requestLimiter.acquire("email-code-resend:" + ip, ipMaxResendsPerHour, IP_WINDOW,
                "email-confirmation.too-many-resends");

        Optional<Person> found = personRepository.findByEmail(PersonService.normalizeEmail(email));
        if (found.isEmpty() || found.get().getEmailConfirmedAt() != null) {
            return;
        }

        Person person = found.get();
        Instant oneHourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
        if (confirmationRepository.countByPersonIdAndCreatedAtAfter(person.getId(), oneHourAgo) >= maxPerHour) {
            return;
        }

        sendCode(person);
    }

    // Confere o código e confirma o e-mail. Erro de código não desfaz o contador de tentativas (noRollbackFor).
    // O IP com erros demais é recusado antes de qualquer conferência: assim não gasta as tentativas de ninguém
    @Transactional(noRollbackFor = BusinessException.class)
    public void confirm(String ip, String email, String code) {
        String failuresKey = "email-code-failures:" + ip;
        requestLimiter.check(failuresKey, ipMaxFailuresPerHour, IP_WINDOW, "email-confirmation.too-many-attempts");

        try {
            verify(email, code);
        } catch (BusinessException ex) {
            requestLimiter.record(failuresKey, IP_WINDOW);
            throw ex;
        }
    }

    private void verify(String email, String code) {
        Optional<Person> found = personRepository.findByEmailForUpdate(PersonService.normalizeEmail(email));
        if (found.isEmpty()) {
            throw invalidCode();
        }

        Person person = found.get();
        if (person.getEmailConfirmedAt() != null) {
            return;
        }

        EmailConfirmation confirmation = confirmationRepository
                .findFirstByPersonIdAndUsedFalseOrderByCreatedAtDesc(person.getId())
                .orElseThrow(EmailConfirmationService::invalidCode);

        if (confirmation.getExpiresAt().isBefore(Instant.now()) || confirmation.getAttempts() >= maxAttempts) {
            throw invalidCode();
        }

        if (!MessageDigest.isEqual(hash(code).getBytes(StandardCharsets.UTF_8),
                confirmation.getCodeHash().getBytes(StandardCharsets.UTF_8))) {
            confirmation.setAttempts(confirmation.getAttempts() + 1);
            throw invalidCode();
        }

        confirmation.setUsed(true);
        confirmationRepository.invalidateAll(person.getId());
        person.setEmailConfirmedAt(Instant.now());
    }

    // Mesma mensagem para código errado, vencido, sem tentativas e e-mail sem conta
    private static BusinessException invalidCode() {
        return new BusinessException("email-confirmation.invalid-code",
                "Código de confirmação inválido, vencido ou sem tentativas restantes");
    }

    private String hash(String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(codeKey);
            return HexFormat.of().formatHex(mac.doFinal(code.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            // HMAC-SHA256 existe em toda JVM; só chega aqui se a instalação do Java estiver quebrada
            throw new IllegalStateException(ex);
        }
    }
}
