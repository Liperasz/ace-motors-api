package io.github.liperasz.acemotors.exceptionhandler;

import io.github.liperasz.acemotors.service.exception.BusinessException;
import io.github.liperasz.acemotors.service.exception.ResourceNotFoundException;
import io.github.liperasz.acemotors.service.exception.TooManyRequestsException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

// Trata as exceções de todos os controllers em um lugar só.
// Toda resposta de erro é uma lista de ApiError: um código estável (a chave da mensagem, para o frontend decidir o que
// fazer sem depender do texto), a mensagem para o usuário e a mensagem para o desenvolvedor.
// O developerMessage explica o erro sem detalhes internos: nada de nome de classe, SQL, tabela ou pilha
// (isso fica só no log)
@ControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    // Chaves únicas que já têm mensagem própria nos services
    private static final Map<String, String> UNIQUE_KEY_MESSAGES = Map.of(
            "uk_person_email", "email.already-in-use",
            "uk_review_order_item", "review.already-exists",
            "uk_favorite_client_product", "favorite.already-exists",
            "uk_category_name", "category.name-in-use",
            "uk_coupon_code", "coupon.code-in-use"
    );

    private final MessageSource messageSource;

    public ApiExceptionHandler (MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    // code: a chave da mensagem (ex: auth.email-not-confirmed); erro de campo do corpo usa field.invalid
    public record ApiError(String code, String userMessage, String developerMessage) {
    }

    // Código de erro de campo: cada campo tem a mensagem da anotação, mas o código é um só
    public static final String FIELD_INVALID = "field.invalid";

    // JSON mal formado ou com atributo desconhecido
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        List<ApiError> errors = List.of(error("message.invalid", unreadableBody(ex)));
        return handleExceptionInternal(ex, errors, headers, HttpStatus.BAD_REQUEST, request);
    }

    // Erros de Bean Validation (@Valid): um erro por campo inválido
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        List<ApiError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(this::toApiError)
                .toList();
        return handleExceptionInternal(ex, errors, headers, HttpStatus.BAD_REQUEST, request);
    }

    // Bean Validation em parâmetros da URL (ex: @Positive em ?subtotal=)
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        List<ApiError> errors = ex.getAllErrors().stream()
                .map(error -> new ApiError("parameter.invalid",
                        messageSource.getMessage(error, LocaleContextHolder.getLocale()), "Parâmetro inválido"))
                .toList();
        return handleExceptionInternal(ex, errors, headers, HttpStatus.BAD_REQUEST, request);
    }

    // Recurso não encontrado -> 404
    @ExceptionHandler({ResourceNotFoundException.class, EmptyResultDataAccessException.class})
    public ResponseEntity<Object> handleNotFound(RuntimeException ex, WebRequest request) {
        String developerMessage = ex instanceof ResourceNotFoundException
                ? ex.getMessage()
                : "Registro não encontrado";
        List<ApiError> errors = List.of(error("resource.not-found", developerMessage));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.NOT_FOUND, request);
    }

    // Violação de integridade no banco (ex: excluir categoria que ainda tem produtos).
    // Chave única violada é uma disputa: duas requisições iguais passaram juntas pela conferência do service
    // (ex: o mesmo e-mail cadastrado duas vezes ao mesmo tempo). A que chegou depois recebe o mesmo 409 que
    // receberia se tivesse chegado sozinha
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> handleDataIntegrityViolation(DataIntegrityViolationException ex, WebRequest request) {
        String constraint = constraintName(ex);

        if (constraint != null && constraint.contains("uk_")) {
            String key = UNIQUE_KEY_MESSAGES.entrySet().stream()
                    .filter(entry -> constraint.endsWith(entry.getKey()))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse("resource.conflict");

            List<ApiError> errors = List.of(error(key, "Registro duplicado"));
            return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.CONFLICT, request);
        }

        // Ex: excluir um registro que outros ainda usam. A mensagem do banco (tabela, constraint) fica só no log
        logger.warn("Violação de integridade: " + rootCause(ex));
        List<ApiError> errors = List.of(error("resource.operation-not-allowed",
                "O registro é usado por outros dados"));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    // Parâmetro com tipo errado na URL (ex: /categories/abc)
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Object> handleTypeMismatch(MethodArgumentTypeMismatchException ex, WebRequest request) {
        List<ApiError> errors = List.of(error("parameter.invalid",
                "Valor inválido para o parâmetro " + ex.getName()));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    // Ordenação por um campo que não existe (ex: ?sort=abc)
    @ExceptionHandler(PropertyReferenceException.class)
    public ResponseEntity<Object> handlePropertyReference(PropertyReferenceException ex, WebRequest request) {
        List<ApiError> errors = List.of(error("parameter.invalid",
                "Não é possível ordenar por " + ex.getPropertyName()));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    // Ordenação com caracteres que não são nome de campo (ex: ?sort=id' OR 1=1) ou página tão alta que o
    // deslocamento não cabe no banco (ex: ?page=2147483647): o Spring Data recusa antes de consultar
    @ExceptionHandler(InvalidDataAccessApiUsageException.class)
    public ResponseEntity<Object> handleInvalidDataAccess(InvalidDataAccessApiUsageException ex, WebRequest request) {
        List<ApiError> errors = List.of(error("parameter.invalid", "Paginação ou ordenação inválida"));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    // Limite de tentativas: 429 + Retry-After, para o frontend saber quanto esperar
    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<Object> handleTooManyRequests(TooManyRequestsException ex, WebRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()));

        List<ApiError> errors = List.of(error(ex.getMessageKey(), ex.getMessage()));
        return handleExceptionInternal(ex, errors, headers, HttpStatus.TOO_MANY_REQUESTS, request);
    }

    // Regras de negócio (ex: cliente inativo, cupom expirado)
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Object> handleBusiness(BusinessException ex, WebRequest request) {
        List<ApiError> errors = List.of(error(ex.getMessageKey(), ex.getMessage()));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), ex.getStatus(), request);
    }

    // Duas requisições disputando o mesmo registro (ex: dois pedidos usando o mesmo cupom ao mesmo tempo).
    // A que perde a disputa não grava nada; basta tentar de novo
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<Object> handleConcurrencyFailure(ConcurrencyFailureException ex, WebRequest request) {
        logger.warn("Disputa pelo mesmo registro: " + rootCause(ex));
        List<ApiError> errors = List.of(error("resource.conflict", "Disputa pelo mesmo registro"));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.CONFLICT, request);
    }

    // @PreAuthorize negou o acesso dentro do controller. Sem este tratamento, o handler genérico abaixo daria 500.
    // Quem não está logado recebe 401; quem está logado, mas não tem a permissão, recebe 403
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean loggedIn = authentication != null && !(authentication instanceof AnonymousAuthenticationToken);

        HttpStatus status = loggedIn ? HttpStatus.FORBIDDEN : HttpStatus.UNAUTHORIZED;
        String key = loggedIn ? "auth.forbidden" : "auth.unauthorized";
        List<ApiError> errors = List.of(error(key, "Acesso negado"));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), status, request);
    }

    // Qualquer erro não previsto: responde 500 no mesmo formato dos outros erros.
    // A resposta leva só um código; a exceção e a pilha vão para o log com o mesmo código, para achar o erro
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        String errorId = UUID.randomUUID().toString();
        logger.error("Erro inesperado (código " + errorId + ")", ex);

        List<ApiError> errors = List.of(error("error.unexpected", "Código do erro: " + errorId));
        return handleExceptionInternal(ex, errors, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    // Demais erros que o próprio Spring trata (parâmetro faltando, método HTTP errado, URL inexistente...)
    // vêm com corpo no formato ProblemDetail; aqui ele é convertido para o mesmo formato de ApiError
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {

        if (body == null || body instanceof ProblemDetail) {
            String key = statusCode.value() == 404 ? "resource.not-found" : "request.invalid";
            String developerMessage = body instanceof ProblemDetail problem ? problem.getDetail() : ex.getMessage();
            body = List.of(error(key, developerMessage));
        }

        // O erro sai sempre em JSON, mesmo quando o cliente pediu outro formato (ex: Accept: application/pdf no
        // relatório): com o tipo já definido, o Spring não tenta casar o corpo com o Accept (o que daria 500)
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.putAll(headers);
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);

        return super.handleExceptionInternal(ex, body, jsonHeaders, statusCode, request);
    }

    private ApiError error(String key, String developerMessage) {
        return new ApiError(key, message(key), developerMessage);
    }

    private ApiError toApiError(FieldError fieldError) {
        String userMessage = messageSource.getMessage(withSimpleFieldName(fieldError), LocaleContextHolder.getLocale());
        return new ApiError(FIELD_INVALID, userMessage, "Campo inválido: " + fieldError.getField());
    }

    // Campo dentro de uma lista (specs[0].label, specTemplate[2]): o nome em português é o do último trecho,
    // sem o índice, para a mensagem dizer "Rótulo" e não "specs[0].label"
    private FieldError withSimpleFieldName(FieldError error) {
        String field = error.getField();
        String simple = field.substring(field.lastIndexOf('.') + 1).replaceAll("\\[\\d*]$", "");
        Object[] arguments = error.getArguments();

        if (simple.equals(field) || arguments == null || arguments.length == 0
                || !(arguments[0] instanceof MessageSourceResolvable)) {
            return error;
        }

        Object[] renamed = arguments.clone();
        renamed[0] = new DefaultMessageSourceResolvable(new String[]{simple}, simple);
        return new FieldError(error.getObjectName(), field, error.getRejectedValue(), error.isBindingFailure(),
                error.getCodes(), renamed, error.getDefaultMessage());
    }

    // JSON malformado, campo desconhecido ou valor de tipo errado, sem o texto interno do Jackson
    private String unreadableBody(HttpMessageNotReadableException ex) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);

        if (cause instanceof UnrecognizedPropertyException unknown) {
            return "Campo desconhecido: " + unknown.getPropertyName();
        }
        if (cause instanceof MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
            String field = mismatch.getPath().get(mismatch.getPath().size() - 1).getPropertyName();
            return "Valor inválido para o campo " + field;
        }

        return "Corpo da requisição inválido (JSON malformado)";
    }

    private String message(String key) {
        return messageSource.getMessage(key, null, LocaleContextHolder.getLocale());
    }

    // Nome da constraint violada, como o Hibernate extraiu da mensagem do banco (ex: "person.uk_person_email")
    private String constraintName(Exception ex) {

        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return violation.getConstraintName().toLowerCase();
            }
            cause = cause.getCause();
        }

        return null;
    }

    private String rootCause(Exception ex) {
        return NestedExceptionUtils.getMostSpecificCause(ex).toString();
    }
}
