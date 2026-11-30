-- Senhas dos dados de exemplo (V4) passam a ser guardadas com hash BCrypt (RNF-A02).
-- A senha continua "senha12345"; o hash foi gerado pelo security/util/PasswordGenerator.
-- Só troca quem ainda está com a senha em texto puro
UPDATE person
SET password_hash = '$2a$10$/r4NBn.eMyGMY3ZzuXCEf.28Ax7zvMlAJybXnEJQTYVSc7VqaJIES'
WHERE id IN (1, 2, 3)
  AND password_hash = 'senha12345';
