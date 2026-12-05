package io.github.liperasz.acemotors.security;

import io.github.liperasz.acemotors.exceptionhandler.ApiExceptionHandler.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

// Erros barrados pelo Spring Security antes de chegar ao controller, no mesmo formato de ApiError da API:
// 401 = não está logado (ou o login é inválido); 403 = está logado, mas não tem permissão
@Component
public class ApiAuthErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final MessageSource messageSource;

    private final ObjectMapper objectMapper;

    public ApiAuthErrorHandler (MessageSource messageSource, ObjectMapper objectMapper) {
        this.messageSource = messageSource;
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        write(response, HttpStatus.UNAUTHORIZED, "auth.unauthorized", ex.getMessage());
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        write(response, HttpStatus.FORBIDDEN, "auth.forbidden", ex.getMessage());
    }

    private void write(HttpServletResponse response, HttpStatus status, String key, String developerMessage)
            throws IOException {
        String userMessage = messageSource.getMessage(key, null, LocaleContextHolder.getLocale());

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), List.of(new ApiError(key, userMessage, developerMessage)));
    }
}
