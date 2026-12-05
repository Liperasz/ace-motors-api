package io.github.liperasz.acemotors.audit.abuse;

import io.github.liperasz.acemotors.service.MailService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

// R-18: fora do desenvolvimento, com o e-mail desligado, o link de recuperação nunca vai para o log
// (teste de unidade: subir a API inteira em produção exigiria a configuração completa de produção)
@Tag("audit")
@ExtendWith(OutputCaptureExtension.class)
class PasswordRecoveryProductionTest {

    @SuppressWarnings("unchecked")
    private MailService mailService(boolean enabled, String environment) {
        return new MailService(mock(ObjectProvider.class), enabled, "", "Ace Motors", environment);
    }

    @Test
    @DisplayName("R-18: em produção com o e-mail desligado a recuperação fica indisponível e o link não vai para o log")
    void shouldNotLogLink_inProductionWithoutMail(CapturedOutput output) {
        MailService mail = mailService(false, "production");

        mail.sendPasswordRecovery(7L, "pessoa@email.com", "Pessoa", "http://front/reset?token=SEGREDO", 30);

        assertThat(mail.canDeliverAccessCodes()).isFalse();
        assertThat(output.getOut()).doesNotContain("SEGREDO").doesNotContain("pessoa@email.com");
    }

    @Test
    @DisplayName("R-18: em desenvolvimento o link simulado continua no log (sem o e-mail)")
    void shouldLogLink_inDevelopment(CapturedOutput output) {
        MailService mail = mailService(false, "development");

        mail.sendPasswordRecovery(7L, "pessoa@email.com", "Pessoa", "http://front/reset?token=SIMULADO", 30);

        assertThat(mail.canDeliverAccessCodes()).isTrue();
        assertThat(output.getOut()).contains("SIMULADO").doesNotContain("pessoa@email.com");
    }
}
