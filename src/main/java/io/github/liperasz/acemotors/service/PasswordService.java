package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.dto.auth.PasswordResetRequest;
import io.github.liperasz.acemotors.dto.me.PasswordChangeRequest;
import io.github.liperasz.acemotors.entity.PasswordRecovery;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.repository.PasswordRecoveryRepository;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.security.AppUser;
import io.github.liperasz.acemotors.security.AppUserDetailsService;
import io.github.liperasz.acemotors.security.SessionService;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

// Troca de senha (logado) e recuperação de senha por e-mail
@Service
public class PasswordService {

    private static final Logger log = LoggerFactory.getLogger(PasswordService.class);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PersonRepository personRepository;

    private final PasswordRecoveryRepository recoveryRepository;

    private final AppUserDetailsService userDetailsService;

    private final PasswordEncoder passwordEncoder;

    private final SessionService sessionService;

    private final MailService mailService;

    private final long expirationMinutes;

    private final long maxPerHour;

    private final String frontendUrl;

    public PasswordService (PersonRepository personRepository, PasswordRecoveryRepository recoveryRepository,
                            AppUserDetailsService userDetailsService, PasswordEncoder passwordEncoder,
                            SessionService sessionService, MailService mailService,
                            @Value("${app.password-recovery.expiration-minutes}") long expirationMinutes,
                            @Value("${app.password-recovery.max-per-hour}") long maxPerHour,
                            @Value("${app.frontend-url}") String frontendUrl) {
        this.personRepository = personRepository;
        this.recoveryRepository = recoveryRepository;
        this.userDetailsService = userDetailsService;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
        this.mailService = mailService;
        this.expirationMinutes = expirationMinutes;
        this.maxPerHour = maxPerHour;
        this.frontendUrl = frontendUrl;
    }

    // Logado: confirma a senha atual e grava a nova. Todas as sessões terminam (o frontend faz login de novo),
    // assim quem tivesse a senha antiga e uma sessão aberta perde o acesso
    @Transactional
    public void change(Long personId, PasswordChangeRequest request) {
        Person person = personRepository.findById(personId)
                .orElseThrow(() -> new BusinessException("auth.invalid-grant", "Pessoa " + personId + " não existe"));

        if (!passwordEncoder.matches(request.currentPassword(), person.getPasswordHash())) {
            throw new BusinessException("password.current-invalid", "Senha atual não confere");
        }
        if (passwordEncoder.matches(request.newPassword(), person.getPasswordHash())) {
            throw new BusinessException("password.same", "A senha nova é igual à atual");
        }

        updatePassword(person, request.newPassword());
    }

    // Esqueci a senha: gera um link de uso único e manda por e-mail. Sempre termina sem erro, exista ou não a conta,
    // para a API não revelar quais e-mails estão cadastrados. Conta bloqueada ou encerrada não recebe o link
    @Transactional
    public void requestRecovery(String email) {

        // Em produção sem e-mail configurado não há como entregar o link com segurança
        if (!mailService.canDeliverAccessCodes()) {
            throw new BusinessException("password-recovery.unavailable", "E-mail desligado em produção",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }

        Optional<Person> found = personRepository.findByEmail(PersonService.normalizeEmail(email));
        if (found.isEmpty() || !canLogIn(found.get())) {
            return;
        }

        Person person = found.get();

        // Limite de pedidos por conta: impede usar a API para encher a caixa de e-mail de alguém.
        // A resposta continua 204, então quem pede não descobre nada
        Instant oneHourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
        if (recoveryRepository.countByPersonIdAndCreatedAtAfter(person.getId(), oneHourAgo) >= maxPerHour) {
            log.warn("Pedido de recuperação de senha ignorado: pessoa {} passou de {} pedidos por hora",
                    person.getId(), maxPerHour);
            return;
        }

        recoveryRepository.invalidateAll(person.getId());

        // O token vai só no link do e-mail; o banco guarda o hash, então quem ler o banco não consegue usá-lo
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        PasswordRecovery recovery = new PasswordRecovery();
        recovery.setPerson(person);
        recovery.setToken(hash(token));
        recovery.setExpiresAt(Instant.now().plus(expirationMinutes, ChronoUnit.MINUTES));
        recoveryRepository.save(recovery);

        String link = frontendUrl + "/reset-password?token=" + token;
        mailService.sendPasswordRecovery(person.getId(), person.getEmail(), person.getName(), link, expirationMinutes);
    }

    // Nova senha pelo link: o token precisa existir, não ter sido usado e estar no prazo
    @Transactional
    public void reset(PasswordResetRequest request) {
        PasswordRecovery recovery = recoveryRepository.findByToken(hash(request.token()))
                .orElseThrow(() -> invalidToken("Token não encontrado"));

        if (recovery.getUsed()) {
            throw invalidToken("Token já usado ou substituído por um pedido mais novo");
        }
        if (recovery.getExpiresAt().isBefore(Instant.now())) {
            throw invalidToken("Token venceu em " + recovery.getExpiresAt());
        }

        Person person = recovery.getPerson();
        if (!canLogIn(person)) {
            throw invalidToken("Conta bloqueada ou encerrada");
        }

        recovery.setUsed(true);
        // Quem recebeu o link no e-mail provou que tem a caixa de entrada: o e-mail também fica confirmado
        if (person.getEmailConfirmedAt() == null) {
            person.setEmailConfirmedAt(Instant.now());
        }
        updatePassword(person, request.newPassword());
    }

    private void updatePassword(Person person, String newPassword) {
        person.setPasswordHash(passwordEncoder.encode(newPassword));
        personRepository.save(person);

        recoveryRepository.invalidateAll(person.getId());
        sessionService.revokeAll(person.getId());
    }

    // Mesmas regras do login: conta bloqueada ou encerrada não recupera a senha
    private boolean canLogIn(Person person) {
        AppUser user = userDetailsService.loadUserById(person.getId());
        return user.isEnabled() && user.isAccountNonLocked();
    }

    private BusinessException invalidToken(String developerMessage) {
        return new BusinessException("password-recovery.invalid-token", developerMessage);
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            // SHA-256 existe em toda JVM; só chega aqui se a instalação do Java estiver quebrada
            throw new IllegalStateException(ex);
        }
    }
}
