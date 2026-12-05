package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.entity.EmailConfirmation;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.repository.EmailConfirmationRepository;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;

// Confirmação do e-mail no cadastro: um código de 6 dígitos vai por e-mail e o cliente só entra depois de digitá-lo.
// Só o SHA-256 do código fica no banco; cada código aceita um número limitado de erros e vale por pouco tempo
@Service
public class EmailConfirmationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PersonRepository personRepository;

    private final EmailConfirmationRepository confirmationRepository;

    private final MailService mailService;

    private final long expirationMinutes;

    private final int maxAttempts;

    private final long maxPerHour;

    public EmailConfirmationService (PersonRepository personRepository, EmailConfirmationRepository confirmationRepository,
                                     MailService mailService,
                                     @Value("${app.email-confirmation.expiration-minutes}") long expirationMinutes,
                                     @Value("${app.email-confirmation.max-attempts}") int maxAttempts,
                                     @Value("${app.email-confirmation.max-per-hour}") long maxPerHour) {
        this.personRepository = personRepository;
        this.confirmationRepository = confirmationRepository;
        this.mailService = mailService;
        this.expirationMinutes = expirationMinutes;
        this.maxAttempts = maxAttempts;
        this.maxPerHour = maxPerHour;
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

    // Reenvio pedido pela tela de confirmação. Sempre termina sem erro (não revela quais e-mails têm conta);
    // conta inexistente, já confirmada ou acima do limite por hora não recebe nada
    @Transactional
    public void resend(String email) {
        ensureAvailable();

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

    // Confere o código e confirma o e-mail. Erro de código não desfaz o contador de tentativas (noRollbackFor)
    @Transactional(noRollbackFor = BusinessException.class)
    public void confirm(String email, String code) {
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

    private static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            // SHA-256 existe em toda JVM; só chega aqui se a instalação do Java estiver quebrada
            throw new IllegalStateException(ex);
        }
    }
}
