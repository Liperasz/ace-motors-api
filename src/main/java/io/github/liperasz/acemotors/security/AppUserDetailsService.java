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

import java.util.List;

// Busca no banco a pessoa (cliente ou administrador) que está fazendo login. O e-mail é o usuário
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final PersonRepository personRepository;

    public AppUserDetailsService (PersonRepository personRepository) {
        this.personRepository = personRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // Mesma mensagem para e-mail inexistente e senha errada: não revela quais e-mails têm conta
        Person person = personRepository.findByEmail(PersonService.normalizeEmail(username))
                .orElseThrow(() -> new UsernameNotFoundException("Usuário e/ou senha incorretos"));

        String role = person instanceof Administrator ? "ROLE_ADMINISTRATOR" : "ROLE_CLIENT";
        return new AppUser(person, List.of(new SimpleGrantedAuthority(role)));
    }
}
