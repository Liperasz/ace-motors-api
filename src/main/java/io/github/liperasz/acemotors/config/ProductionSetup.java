package io.github.liperasz.acemotors.config;

import io.github.liperasz.acemotors.dto.administrator.AdministratorCreateRequest;
import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.enums.AdministratorStatus;
import io.github.liperasz.acemotors.repository.AdministratorRepository;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.security.SessionService;
import io.github.liperasz.acemotors.service.AdministratorService;
import io.github.liperasz.acemotors.service.PersonService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Subida em produção (APP_ENV=production). Os dados de exemplo das migrations trazem contas com uma senha
// pública (está no README de um repositório aberto), então aqui:
// 1. a configuração insegura impede a subida (basic-security, DEMO_DATA, cookie sem Secure, sem ADMIN_*
//    sem EMAIL_CODE_SECRET ou com o e-mail apontando para o Mailpit);
// 2. o primeiro super administrador vem de ADMIN_EMAIL/ADMIN_PASSWORD;
// 3. toda conta com a senha de exemplo fica com uma senha que ninguém conhece (e perde as sessões).
// Se depois disso ainda sobrar alguma, a API não sobe. Em desenvolvimento nada disso roda
@Component
public class ProductionSetup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductionSetup.class);

    // Hash da senha dos dados de exemplo (V7 e db/demo)
    static final String SAMPLE_PASSWORD_HASH = "$2a$10$/r4NBn.eMyGMY3ZzuXCEf.28Ax7zvMlAJybXnEJQTYVSc7VqaJIES";

    private final PersonRepository personRepository;

    private final AdministratorRepository administratorRepository;

    private final AdministratorService administratorService;

    private final SessionService sessionService;

    private final PasswordEncoder passwordEncoder;

    private final Environment environment;

    public ProductionSetup (PersonRepository personRepository, AdministratorRepository administratorRepository,
                            AdministratorService administratorService, SessionService sessionService,
                            PasswordEncoder passwordEncoder, Environment environment) {
        this.personRepository = personRepository;
        this.administratorRepository = administratorRepository;
        this.administratorService = administratorService;
        this.sessionService = sessionService;
        this.passwordEncoder = passwordEncoder;
        this.environment = environment;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {

        if (!"production".equals(environment.getProperty("app.environment"))) {
            return;
        }

        checkConfiguration();
        ensureAdministrator(environment.getProperty("app.bootstrap.admin-email"),
                environment.getProperty("app.bootstrap.admin-password"));
        disableSamplePasswords();

        if (!personRepository.findIdsByPasswordHash(SAMPLE_PASSWORD_HASH).isEmpty()) {
            throw new IllegalStateException("Ainda há contas com a senha de exemplo: a API não sobe em produção");
        }
    }

    // Todas as configurações inseguras de uma vez, para o operador corrigir tudo numa rodada só
    public void checkConfiguration() {
        List<String> problems = new ArrayList<>();

        if (Arrays.asList(environment.getActiveProfiles()).contains("basic-security")) {
            problems.add("SECURITY_PROFILE=basic-security (sem limite de tentativas de senha) não é para produção");
        }
        if (environment.getProperty("app.demo-data", Boolean.class, false)) {
            problems.add("DEMO_DATA=true criaria clientes fictícios com senha pública");
        }
        if (!environment.getProperty("app.security.cookie.secure", Boolean.class, false)) {
            problems.add("COOKIE_SECURE=true é obrigatório (o cookie da sessão só pode trafegar por HTTPS)");
        }

        if (environment.getProperty("app.email-confirmation.code-secret", "").length() < 32) {
            problems.add("EMAIL_CODE_SECRET é obrigatório (mínimo 32 caracteres): sem ele os códigos de e-mail "
                    + "do banco usariam o segredo público de desenvolvimento");
        }

        // O Mailpit do compose só captura as mensagens: em produção os clientes nunca receberiam os códigos
        if (environment.getProperty("app.mail.enabled", Boolean.class, false)
                && "mailpit".equalsIgnoreCase(environment.getProperty("spring.mail.host", "").trim())) {
            problems.add("MAIL_HOST=mailpit é o capturador de e-mails de desenvolvimento: configure um servidor "
                    + "SMTP de verdade");
        }

        String email = environment.getProperty("app.bootstrap.admin-email", "");
        String password = environment.getProperty("app.bootstrap.admin-password", "");
        if (email.isBlank() || password.isBlank()) {
            problems.add("ADMIN_EMAIL e ADMIN_PASSWORD são obrigatórios (primeiro super administrador)");
        } else if (password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            problems.add("ADMIN_PASSWORD precisa ter de 12 caracteres a 72 bytes");
        }

        if (!problems.isEmpty()) {
            throw new IllegalStateException("Configuração de produção insegura: " + String.join("; ", problems));
        }

        if (environment.getProperty("springdoc.swagger-ui.enabled", Boolean.class, true)) {
            log.warn("Swagger ligado em produção: use SWAGGER_ENABLED=false se a documentação não deve ser pública");
        }
    }

    // Cria o super administrador inicial; se o e-mail já é de um administrador, garante que ele é super e ativo
    // (a senha dele não é trocada: depois da primeira subida ela muda pela própria API)
    private void ensureAdministrator(String email, String password) {
        String normalized = PersonService.normalizeEmail(email);
        Optional<Person> existing = personRepository.findByEmail(normalized);

        if (existing.isEmpty()) {
            administratorService.create(new AdministratorCreateRequest("Administrador", normalized, password, true));
            log.info("Super administrador inicial criado a partir de ADMIN_EMAIL");
            return;
        }

        if (!(existing.get() instanceof Administrator admin)) {
            throw new IllegalStateException("ADMIN_EMAIL pertence a um cliente; use outro e-mail");
        }
        admin.setSuperAdmin(true);
        admin.setStatus(AdministratorStatus.ACTIVE);
        administratorRepository.save(admin);
    }

    private void disableSamplePasswords() {
        List<Long> ids = personRepository.findIdsByPasswordHash(SAMPLE_PASSWORD_HASH);

        if (ids.isEmpty()) {
            return;
        }

        String unusable = passwordEncoder.encode(UUID.randomUUID().toString());
        personRepository.replacePasswordHash(SAMPLE_PASSWORD_HASH, unusable);
        ids.forEach(sessionService::revokeAll);
        log.warn("Contas com a senha de exemplo ficaram sem senha utilizável (ids {})", ids);
    }
}
