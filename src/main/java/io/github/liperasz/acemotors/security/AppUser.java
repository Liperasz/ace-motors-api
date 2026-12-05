package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.entity.Person;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.util.Collection;

// Usuário autenticado: além do e-mail, da senha e das permissões, guarda quem ele é no sistema
public class AppUser extends User {

    private final Long personId;

    private final String name;

    private final boolean administrator;

    private final boolean emailConfirmed;

    // enabled = false: conta encerrada (desativada há mais do que o prazo, ou anonimizada).
    // locked = true: conta bloqueada pela administração
    // emailConfirmed = false: cadastro ainda sem o código do e-mail (o login é recusado depois da senha)
    public AppUser (Person person, boolean enabled, boolean locked, boolean emailConfirmed,
                    Collection<? extends GrantedAuthority> authorities) {
        super(person.getEmail(), person.getPasswordHash(), enabled, true, true, !locked, authorities);
        this.personId = person.getId();
        this.name = person.getName();
        this.administrator = person instanceof Administrator;
        this.emailConfirmed = emailConfirmed;
    }

    public boolean isEmailConfirmed() {
        return emailConfirmed;
    }

    public Long getPersonId() {
        return personId;
    }

    public String getName() {
        return name;
    }

    public boolean isAdministrator() {
        return administrator;
    }
}
