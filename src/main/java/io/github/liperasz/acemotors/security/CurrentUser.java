package io.github.liperasz.acemotors.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

// Quem está fazendo a requisição. Os controllers usam isto em vez de receber o id da pessoa na URL ou no corpo
@Component
public class CurrentUser {

    public Long personId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication != null && authentication.getPrincipal() instanceof AppUser user) {
            return user.getPersonId();
        }

        // Só acontece se um endpoint protegido for liberado sem login por engano
        throw new IllegalStateException("Nenhum usuário autenticado na requisição");
    }
}
