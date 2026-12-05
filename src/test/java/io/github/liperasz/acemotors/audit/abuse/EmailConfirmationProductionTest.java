package io.github.liperasz.acemotors.audit.abuse;

import io.github.liperasz.acemotors.repository.EmailConfirmationRepository;
import io.github.liperasz.acemotors.repository.PersonRepository;
import io.github.liperasz.acemotors.security.RequestLimiter;
import io.github.liperasz.acemotors.service.EmailConfirmationService;
import io.github.liperasz.acemotors.service.MailService;
import io.github.liperasz.acemotors.service.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

// Fora do desenvolvimento, com o e-mail desligado, o código de confirmação nunca vai para o log e o cadastro
// fica indisponível (teste de unidade, como o da recuperação de senha)
@Tag("audit")
@ExtendWith(OutputCaptureExtension.class)
class EmailConfirmationProductionTest {

    @SuppressWarnings("unchecked")
    private MailService mailService(boolean enabled, String environment) {
        return new MailService(mock(ObjectProvider.class), enabled, "", "Ace Motors", environment);
    }

    private EmailConfirmationService confirmationService(MailService mailService) {
        return new EmailConfirmationService(mock(PersonRepository.class), mock(EmailConfirmationRepository.class),
                mailService, new RequestLimiter(), 15, 5, 5, 10, 3, "");
    }

    @Test
    @DisplayName("Produção sem e-mail: o cadastro responde 503 e o código não vai para o log")
    void shouldRefuseRegistration_inProductionWithoutMail(CapturedOutput output) {
        MailService mail = mailService(false, "production");

        assertThatThrownBy(() -> confirmationService(mail).ensureAvailable())
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getMessageKey()).isEqualTo("email-confirmation.unavailable");
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });

        mail.sendEmailConfirmation(7L, "pessoa@email.com", "Pessoa", "918273", 15);
        assertThat(output.getOut()).doesNotContain("918273").doesNotContain("pessoa@email.com");
    }

    @Test
    @DisplayName("Desenvolvimento sem e-mail: o código simulado vai para o log (sem o endereço)")
    void shouldLogCode_inDevelopment(CapturedOutput output) {
        MailService mail = mailService(false, "development");

        confirmationService(mail).ensureAvailable();
        mail.sendEmailConfirmation(7L, "pessoa@email.com", "Pessoa", "564738", 15);

        assertThat(output.getOut()).contains("564738").doesNotContain("pessoa@email.com");
    }
}
