package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Person;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

// Usado para regras que valem para cliente e administrador (ex: e-mail único)
public interface PersonRepository extends JpaRepository<Person, Long> {

    // Login: o e-mail é o usuário
    Optional<Person> findByEmail(String email);

    boolean existsByEmail(String email);

    // Mesmo e-mail, mas de outra pessoa (usado na atualização)
    boolean existsByEmailAndIdNot(String email, Long id);
}
