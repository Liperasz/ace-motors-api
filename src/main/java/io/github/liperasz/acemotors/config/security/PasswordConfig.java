package io.github.liperasz.acemotors.config.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

// Senhas sempre com hash BCrypt, nos dois tipos de segurança. Custo 12 por padrão (cada login leva ~0,2 s:
// imperceptível para quem entra, caro para quem tenta milhões de senhas); os hashes antigos, de custo 10,
// continuam valendo
@Configuration
public class PasswordConfig {

    @Bean
    public PasswordEncoder passwordEncoder(@Value("${app.security.bcrypt-strength}") int strength) {
        return new BCryptPasswordEncoder(strength);
    }
}
