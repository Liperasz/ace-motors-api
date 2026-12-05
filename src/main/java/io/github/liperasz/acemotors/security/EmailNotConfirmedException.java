package io.github.liperasz.acemotors.security;

import org.springframework.security.authentication.AccountStatusException;

// Login de cadastro ainda sem o código do e-mail. Só é lançada depois que a senha confere (como a conta bloqueada)
public class EmailNotConfirmedException extends AccountStatusException {

    public EmailNotConfirmedException (String msg) {
        super(msg);
    }
}
