package io.github.liperasz.acemotors.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// Tamanho máximo em bytes (UTF-8), não em caracteres: o BCrypt só aceita senhas de até 72 bytes,
// e cada letra acentuada ocupa 2 bytes
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = MaxBytesValidator.class)
public @interface MaxBytes {

    int value();

    String message() default "{MaxBytes}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
