package io.github.liperasz.acemotors.service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Confere a mensagem montada pelo MailService (sem servidor SMTP): o banner embutido, o link e o código
class MailServiceTest {

    private final JavaMailSender sender = mock(JavaMailSender.class);

    @SuppressWarnings("unchecked")
    private MailService mailService() {
        when(sender.createMimeMessage()).thenAnswer(invocation -> new MimeMessage(Session.getInstance(new Properties())));
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(sender);
        return new MailService(provider, true, "noreply@acemotors.com", "Ace Motors", "development");
    }

    // A mensagem enviada, em texto (cabeçalhos, partes e anexos)
    private String sentMessage() throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(captor.capture());
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        captor.getValue().writeTo(raw);
        return raw.toString(StandardCharsets.UTF_8);
    }

    @Test
    void recoveryEmailEmbedsBannerAndLink() throws Exception {
        mailService().sendPasswordRecovery(1L, "pessoa@email.com", "Ana", "http://localhost/reset/tokenabc", 30);

        String mail = sentMessage();

        assertThat(mail).contains("Content-ID: <ace-banner>")
                .contains("Content-Type: image/png")
                .contains("cid:ace-banner")
                .contains("http://localhost/reset/tokenabc");
    }

    @Test
    void confirmationEmailEmbedsBannerAndCode() throws Exception {
        mailService().sendEmailConfirmation(1L, "pessoa@email.com", "Ana", "482915", 15);

        String mail = sentMessage();

        assertThat(mail).contains("Content-ID: <ace-banner>")
                .contains("Content-Type: image/png")
                .contains("cid:ace-banner")
                .contains("482915")
                .contains("Subject: Ace Motors - Confirme o seu e-mail");
    }
}
