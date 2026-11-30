package io.github.liperasz.acemotors.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

// Quem está fazendo a requisição. Os controllers usam isto em vez de receber o id da pessoa na URL ou no corpo
@Component
public class CurrentUser {

    public Long personId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        // Basic Auth: o usuário carregado do banco
        if (authentication != null && authentication.getPrincipal() instanceof AppUser user) {
            return user.getPersonId();
        }

        // JWT: o id da pessoa vai dentro do token, na claim person_id
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            return ((Number) jwt.getClaim("person_id")).longValue();
        }

        // Só acontece se um endpoint protegido for liberado sem login por engano
        throw new IllegalStateException("Nenhum usuário autenticado na requisição");
    }

    // Perfil do usuário logado, gravado como permissão (ROLE_ADMINISTRATOR) no login e no token
    public boolean isAdministrator() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMINISTRATOR".equals(authority.getAuthority()));
    }
}
