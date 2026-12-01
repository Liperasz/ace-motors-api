package io.github.liperasz.acemotors.config.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.expression.SecurityExpressionRoot;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// O Spring lê e valida o corpo (@Valid) antes de o @PreAuthorize rodar: sem isto, quem não tem a permissão
// recebia 400 com os erros do corpo (e descobria o formato esperado) em vez de 403.
// Este interceptor avalia a mesma expressão do @PreAuthorize do endpoint antes da leitura do corpo.
// O @PreAuthorize continua no controller, como segunda conferência
public class PermissionCheckInterceptor implements HandlerInterceptor {

    private final SpelExpressionParser parser = new SpelExpressionParser();

    // Expressões já interpretadas (são poucas e fixas: uma por endpoint)
    private final Map<String, Expression> expressions = new ConcurrentHashMap<>();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {

        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        // Anotação no método ou, se não houver, na classe do controller
        PreAuthorize preAuthorize = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), PreAuthorize.class);
        if (preAuthorize == null) {
            preAuthorize = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), PreAuthorize.class);
        }
        if (preAuthorize == null) {
            return true;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            throw new AccessDeniedException("Sem autenticação");
        }

        Expression expression = expressions.computeIfAbsent(preAuthorize.value(), parser::parseExpression);
        StandardEvaluationContext context = new StandardEvaluationContext(new SecurityExpressionRoot(authentication) {
        });

        if (!Boolean.TRUE.equals(expression.getValue(context, Boolean.class))) {
            throw new AccessDeniedException("Permissão exigida: " + preAuthorize.value());
        }

        return true;
    }
}
