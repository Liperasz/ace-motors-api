package io.github.liperasz.acemotors.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// Liga as tarefas agendadas (@Scheduled), como a anonimização das contas desativadas
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
