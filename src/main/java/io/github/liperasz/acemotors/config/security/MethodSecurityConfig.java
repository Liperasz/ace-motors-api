package io.github.liperasz.acemotors.config.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

// Liga o @PreAuthorize dos controllers: cada endpoint diz qual permissão exige (aulas 12 e 13)
@Configuration
@EnableMethodSecurity
public class MethodSecurityConfig {
}
