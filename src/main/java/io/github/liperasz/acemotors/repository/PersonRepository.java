package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Person;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

// Usado para regras que valem para cliente e administrador (ex: e-mail único)
public interface PersonRepository extends JpaRepository<Person, Long> {

    // Login: o e-mail é o usuário
    Optional<Person> findByEmail(String email);

    // Trava a linha da pessoa: duas tentativas de código ao mesmo tempo não passam do limite de erros
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Person p where p.email = :email")
    Optional<Person> findByEmailForUpdate(String email);

    boolean existsByEmail(String email);

    // Mesmo e-mail, mas de outra pessoa (usado na atualização)
    boolean existsByEmailAndIdNot(String email, Long id);

    // Contas com um hash de senha específico (ex: a senha pública dos dados de exemplo)
    @Query("select p.id from Person p where p.passwordHash = :passwordHash")
    List<Long> findIdsByPasswordHash(String passwordHash);

    @Modifying
    @Query("update Person p set p.passwordHash = :newHash where p.passwordHash = :oldHash")
    int replacePasswordHash(String oldHash, String newHash);
}
