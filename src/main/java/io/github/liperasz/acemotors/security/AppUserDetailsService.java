package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.enums.AdministratorStatus;
import io.github.liperasz.acemotors.enums.ClientStatus;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.service.PersonService;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Set;

// Busca no banco a pessoa (cliente ou administrador) que está fazendo login. O e-mail é o usuário
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final PersonRepository personRepository;

    private final long gracePeriodDays;

    public AppUserDetailsService (PersonRepository personRepository,
                                  @Value("${app.account.deletion-grace-days}") long gracePeriodDays) {
        this.personRepository = personRepository;
        this.gracePeriodDays = gracePeriodDays;
    }

    // readOnly: só leitura; a transação permite carregar as permissões (LAZY) da pessoa
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // Mesma mensagem para e-mail inexistente e senha errada: não revela quais e-mails têm conta
        Person person = personRepository.findByEmail(PersonService.normalizeEmail(username))
                .orElseThrow(() -> new UsernameNotFoundException("Usuário e/ou senha incorretos"));

        return toAppUser(person);
    }

    // Usado na renovação do token: o refresh token guarda o id, que não muda se a pessoa trocar de e-mail
    @Transactional(readOnly = true)
    public AppUser loadUserById(Long personId) throws UsernameNotFoundException {
        Person person = personRepository.findById(personId)
                .orElseThrow(() -> new UsernameNotFoundException("Pessoa " + personId + " não existe mais"));

        return toAppUser(person);
    }

    // Situação da conta: cliente bloqueado não entra; cliente que desativou a conta entra só dentro do prazo
    // (para poder reativar); depois do prazo ou já anonimizado, a conta está encerrada
    private AppUser toAppUser(Person loaded) {
        // Na renovação, o refresh token já carregou a pessoa como proxy LAZY de Person, e o findById devolve esse
        // mesmo proxy, que não é instanceof Administrator nem Client: sem o unproxy o admin voltaria como cliente
        Person person = Hibernate.unproxy(loaded, Person.class);
        boolean enabled = true;
        boolean locked = false;

        if (person instanceof Client client) {
            locked = client.getStatus() == ClientStatus.BLOCKED;
            boolean deadlinePassed = client.getStatus() == ClientStatus.INACTIVE && client.getDeactivatedAt() != null
                    && client.getDeactivatedAt().plus(gracePeriodDays, ChronoUnit.DAYS).isBefore(Instant.now());
            enabled = client.getAnonymizedAt() == null && !deadlinePassed;
        }

        // Administrador desativado: login e renovação recusados
        if (person instanceof Administrator admin) {
            enabled = admin.getStatus() == AdministratorStatus.ACTIVE;
        }

        // Administrador é criado pela administração (já confirmado); cliente confirma pelo código do cadastro
        boolean emailConfirmed = person instanceof Administrator || person.getEmailConfirmedAt() != null;

        return new AppUser(person, enabled, locked, emailConfirmed, authoritiesOf(person));
    }

    // As permissões gravadas no banco + o perfil (ROLE_ADMINISTRATOR ou ROLE_CLIENT)
    private Set<SimpleGrantedAuthority> authoritiesOf(Person person) {
        Set<SimpleGrantedAuthority> authorities = new HashSet<>();
        person.getPermissions().forEach(permission ->
                authorities.add(new SimpleGrantedAuthority(permission.getDescription())));

        authorities.add(new SimpleGrantedAuthority(
                person instanceof Administrator ? "ROLE_ADMINISTRATOR" : "ROLE_CLIENT"));

        if (person instanceof Administrator admin && admin.isSuperAdmin()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_SUPER_ADMINISTRATOR"));
        }

        return authorities;
    }
}
