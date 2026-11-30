package io.github.liperasz.acemotors.security.util;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

// Gera o hash BCrypt de uma senha, para colocar em uma migration (ex: senhas dos dados de exemplo).
// Uso: java -cp <classpath> io.github.liperasz.acemotors.security.util.PasswordGenerator <senha>
public class PasswordGenerator {

    public static void main(String[] args) {
        String password = args.length > 0 ? args[0] : "senha12345";
        System.out.println(new BCryptPasswordEncoder().encode(password));
    }
}
