package io.github.liperasz.acemotors.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

// Liga o @Async: métodos que rodam em outra thread, sem segurar a resposta (ex: envio de e-mail)
@Configuration
@EnableAsync
public class AsyncConfig {
}
