package io.github.liperasz.acemotors.service;

import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Locale;

// Regras comuns a cliente e administrador
@Service
public class PersonService {

    private final PersonRepository personRepository;

    public PersonService (PersonRepository personRepository) {
        this.personRepository = personRepository;
    }

    // O e-mail é o login: guardado sempre sem espaços e em minúsculas, para "Ana@X.com" e "ana@x.com" serem a mesma conta
    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public Person findById(Long id) {
        return personRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pessoa", id));
    }

    // O e-mail é o login, então não pode repetir entre nenhuma pessoa do sistema.
    // personId = null no cadastro; no update é o id de quem está sendo alterado
    public void validateUniqueEmail(String email, Long personId) {
        boolean inUse = personId == null
                ? personRepository.existsByEmail(email)
                : personRepository.existsByEmailAndIdNot(email, personId);

        if (inUse) {
            throw new BusinessException("email.already-in-use", "E-mail " + email + " já cadastrado",
                    HttpStatus.CONFLICT);
        }
    }
}
