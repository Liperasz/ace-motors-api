package io.github.liperasz.acemotors.config.security;

import io.github.liperasz.acemotors.security.AppUser;
import io.github.liperasz.acemotors.security.AppUserDetailsService;
import io.github.liperasz.acemotors.security.EmailNotConfirmedException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.crypto.password.PasswordEncoder;

// Como o e-mail e a senha são conferidos (nos dois tipos de segurança).
// O padrão do Spring confere se a conta está bloqueada ANTES da senha: assim qualquer pessoa descobriria o status
// de uma conta só pelo e-mail. Aqui a situação da conta só é revelada depois que a senha confere
@Configuration
public class AuthenticationConfig {

    @Bean
    public DaoAuthenticationProvider authenticationProvider(AppUserDetailsService userDetailsService,
                                                            PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);

        provider.setPreAuthenticationChecks(user -> {
        });
        provider.setPostAuthenticationChecks(user -> {
            if (!user.isAccountNonLocked()) {
                throw new LockedException("Conta bloqueada pela administração");
            }
            if (!user.isEnabled()) {
                throw new DisabledException("Conta encerrada");
            }
            if (user instanceof AppUser appUser && !appUser.isEmailConfirmed()) {
                throw new EmailNotConfirmedException("E-mail ainda não confirmado");
            }
        });

        return provider;
    }
}
