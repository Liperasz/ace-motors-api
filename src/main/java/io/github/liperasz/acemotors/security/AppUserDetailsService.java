package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.service.PersonService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;

// Busca no banco a pessoa (cliente ou administrador) que está fazendo login. O e-mail é o usuário
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final PersonRepository personRepository;

    public AppUserDetailsService (PersonRepository personRepository) {
        this.personRepository = personRepository;
    }

    // readOnly: só leitura; a transação permite carregar as permissões (LAZY) da pessoa
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // Mesma mensagem para e-mail inexistente e senha errada: não revela quais e-mails têm conta
        Person person = personRepository.findByEmail(PersonService.normalizeEmail(username))
                .orElseThrow(() -> new UsernameNotFoundException("Usuário e/ou senha incorretos"));

        return new AppUser(person, authoritiesOf(person));
    }

    // Usado na renovação do token: o refresh token guarda o id, que não muda se a pessoa trocar de e-mail
    @Transactional(readOnly = true)
    public AppUser loadUserById(Long personId) throws UsernameNotFoundException {
        Person person = personRepository.findById(personId)
                .orElseThrow(() -> new UsernameNotFoundException("Pessoa " + personId + " não existe mais"));

        return new AppUser(person, authoritiesOf(person));
    }

    // As permissões gravadas no banco + o perfil (ROLE_ADMINISTRATOR ou ROLE_CLIENT)
    private Set<SimpleGrantedAuthority> authoritiesOf(Person person) {
        Set<SimpleGrantedAuthority> authorities = new HashSet<>();
        person.getPermissions().forEach(permission ->
                authorities.add(new SimpleGrantedAuthority(permission.getDescription())));

        authorities.add(new SimpleGrantedAuthority(
                person instanceof Administrator ? "ROLE_ADMINISTRATOR" : "ROLE_CLIENT"));
        return authorities;
    }
}
