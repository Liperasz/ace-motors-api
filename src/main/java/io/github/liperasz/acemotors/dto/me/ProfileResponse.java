package io.github.liperasz.acemotors.dto.me;

import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.entity.Client;
import io.github.liperasz.acemotors.entity.Person;
import io.github.liperasz.acemotors.enums.ClientStatus;

import java.time.Instant;

// Dados de quem está logado (GET /me). userType diz se é CLIENT ou ADMINISTRATOR; status só existe para cliente
public record ProfileResponse(Long id, String name, String email, String userType, ClientStatus status,
                              Instant createdAt, Instant updatedAt) {

    public static ProfileResponse from(Person person) {
        String userType = person instanceof Administrator ? "ADMINISTRATOR" : "CLIENT";
        ClientStatus status = person instanceof Client client ? client.getStatus() : null;

        return new ProfileResponse(person.getId(), person.getName(), person.getEmail(), userType, status,
                person.getCreatedAt(), person.getUpdatedAt());
    }
}
