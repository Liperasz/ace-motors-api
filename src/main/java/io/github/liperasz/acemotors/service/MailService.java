package io.github.liperasz.acemotors.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.io.UnsupportedEncodingException;

// Envio de e-mails da loja. Com app.mail.enabled=false (padrão) nada sai do servidor: o conteúdo vai para o log,
// simulando o envio. @Async: o envio roda em outra thread, então a resposta da API não espera o
// servidor de e-mail (e não demora mais quando o e-mail existe, o que denunciaria quem tem conta)
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    // O banner vai embutido na mensagem (anexo inline): o Gmail e o Outlook não carregam imagens de URL externa
    private static final String BANNER_CID = "ace-banner";

    private static final String BANNER_PATH = "mail/email-banner.png";

    private final ObjectProvider<JavaMailSender> mailSender;

    private final boolean enabled;

    private final String from;

    private final String fromName;

    private final boolean production;

    public MailService (ObjectProvider<JavaMailSender> mailSender, @Value("${app.mail.enabled}") boolean enabled,
                        @Value("${spring.mail.username}") String from, @Value("${app.mail.from-name}") String fromName,
                        @Value("${app.environment}") String environment) {
        this.mailSender = mailSender;
        this.enabled = enabled;
        this.from = from;
        this.fromName = fromName;
        this.production = "production".equals(environment);
    }

    // Em produção o link de recuperação só pode sair por e-mail de verdade (nunca pelo log)
    public boolean canDeliverAccessCodes() {
        return enabled || !production;
    }

    // O log identifica a pessoa pelo id, nunca pelo e-mail (dado pessoal que não pode sobrar depois da anonimização)
    @Async
    public void sendPasswordRecovery(Long personId, String to, String name, String link, long expirationMinutes) {
        if (!canDeliverAccessCodes()) {
            log.warn("Recuperação de senha da pessoa {} não enviada: e-mail desligado em produção", personId);
            return;
        }
        if (!enabled) {
            log.info("[E-mail simulado] Recuperação de senha da pessoa {}: {} (vale {} minutos)", personId, link,
                    expirationMinutes);
            return;
        }

        try {
            MimeMessage message = mailSender.getObject().createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from, fromName);
            helper.setTo(to);
            helper.setSubject("Ace Motors - Redefinição de senha");
            helper.setText(recoveryText(name, link, expirationMinutes), recoveryHtml(name, link, expirationMinutes));
            addBanner(helper);
            mailSender.getObject().send(message);

            // O link não vai para o log quando o e-mail é de verdade: só o dono da caixa de entrada deve vê-lo
            log.info("E-mail de recuperação de senha enviado para a pessoa {}", personId);
        } catch (MessagingException | UnsupportedEncodingException | MailException ex) {
            log.error("Falha ao enviar o e-mail de recuperação de senha para a pessoa {}", personId, ex);
        }
    }

    // Código de 6 dígitos do cadastro. Em desenvolvimento (simulado) o código vai para o log, como o link de recuperação
    @Async
    public void sendEmailConfirmation(Long personId, String to, String name, String code, long minutes) {
        if (!canDeliverAccessCodes()) {
            log.warn("Confirmação de e-mail da pessoa {} não enviada: e-mail desligado em produção", personId);
            return;
        }
        if (!enabled) {
            log.info("[E-mail simulado] Código de confirmação da pessoa {}: {} (vale {} minutos)", personId, code,
                    minutes);
            return;
        }

        try {
            MimeMessage message = mailSender.getObject().createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from, fromName);
            helper.setTo(to);
            helper.setSubject("Ace Motors - Confirme o seu e-mail");
            helper.setText(confirmationText(name, code, minutes), confirmationHtml(name, code, minutes));
            addBanner(helper);
            mailSender.getObject().send(message);

            // O código não vai para o log quando o e-mail é de verdade
            log.info("E-mail de confirmação enviado para a pessoa {}", personId);
        } catch (MessagingException | UnsupportedEncodingException | MailException ex) {
            log.error("Falha ao enviar o e-mail de confirmação para a pessoa {}", personId, ex);
        }
    }

    private String confirmationText(String name, String code, long minutes) {
        return """
                Olá, %s!

                Obrigado por criar sua conta na Ace Motors.
                Para confirmar o seu e-mail, digite o código abaixo na tela de confirmação:

                %s

                O código vale por %d minutos. Se não foi você que criou a conta, ignore este e-mail.

                Equipe Ace Motors
                """.formatted(name, code, minutes);
    }

    private String confirmationHtml(String name, String code, long minutes) {
        return page("""
                <p style="margin:0;font-size:18px;color:#ffffff;">Olá, %s!</p>
                <p style="margin:12px 0 0;font-size:15px;line-height:22px;color:#c3c7d2;">
                  Obrigado por criar sua conta. Para confirmar o seu e-mail, digite o código abaixo na tela de confirmação.
                </p>
                <p style="margin:28px 0;text-align:center;">
                  <span style="display:inline-block;background:#0b0d12;border:1px solid #3B82F6;border-radius:8px;
                     padding:16px 28px;font-size:30px;font-weight:bold;letter-spacing:10px;color:#ffffff;">%s</span>
                </p>
                <p style="margin:0;font-size:13px;line-height:20px;color:#8a90a0;">
                  O código vale por %d minutos. Se não foi você que criou a conta, ignore este e-mail.
                </p>
                """.formatted(HtmlUtils.htmlEscape(name), HtmlUtils.htmlEscape(code), minutes));
    }

    // Aviso para o endereço antigo depois de uma troca de e-mail: se não foi o dono, ele fica sabendo
    @Async
    public void sendEmailChangeNotice(Long personId, String to, String name) {
        if (!enabled) {
            log.info("[E-mail simulado] Aviso de troca de e-mail da pessoa {}: o endereço antigo deixou de ser o login",
                    personId);
            return;
        }

        try {
            MimeMessage message = mailSender.getObject().createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from, fromName);
            helper.setTo(to);
            helper.setSubject("Ace Motors - O e-mail da sua conta foi alterado");
            helper.setText("""
                    Olá, %s!

                    O e-mail de login da sua conta na Ace Motors foi alterado, e este endereço deixou de ser usado.
                    Se não foi você, entre em contato com o atendimento.

                    Equipe Ace Motors
                    """.formatted(name));
            mailSender.getObject().send(message);

            log.info("Aviso de troca de e-mail enviado para a pessoa {}", personId);
        } catch (MessagingException | UnsupportedEncodingException | MailException ex) {
            log.error("Falha ao enviar o aviso de troca de e-mail para a pessoa {}", personId, ex);
        }
    }

    // Versão em texto puro, para leitores de e-mail sem HTML
    private String recoveryText(String name, String link, long minutes) {
        return """
                Olá, %s!

                Recebemos um pedido para redefinir a senha da sua conta na Ace Motors.
                Para criar uma senha nova, acesse o link abaixo (ele vale por %d minutos e só pode ser usado uma vez):

                %s

                Se não foi você, ignore este e-mail: a sua senha continua a mesma.

                Equipe Ace Motors
                """.formatted(name, minutes, link);
    }

    private String recoveryHtml(String name, String link, long minutes) {
        String safeName = HtmlUtils.htmlEscape(name);
        String safeLink = HtmlUtils.htmlEscape(link);

        return page("""
                <p style="margin:0;font-size:18px;color:#ffffff;">Olá, %s!</p>
                <p style="margin:12px 0 0;font-size:15px;line-height:22px;color:#c3c7d2;">
                  Recebemos um pedido para redefinir a senha da sua conta. Clique no botão abaixo para criar uma senha nova.
                </p>
                <p style="margin:28px 0;">
                  <a href="%s" style="background:#3B82F6;color:#ffffff;text-decoration:none;font-weight:bold;
                     padding:14px 28px;border-radius:8px;display:inline-block;">Redefinir senha</a>
                </p>
                <p style="margin:0;font-size:13px;line-height:20px;color:#8a90a0;">
                  O link vale por %d minutos e só pode ser usado uma vez.<br>
                  Se não foi você, ignore este e-mail: a sua senha continua a mesma.
                </p>
                <p style="margin:28px 0 0;font-size:12px;line-height:18px;color:#5d6373;word-break:break-all;">
                  Se o botão não funcionar, copie este endereço no navegador:<br>%s
                </p>
                """.formatted(safeName, safeLink, minutes, safeLink));
    }

    // Moldura comum dos e-mails HTML: o banner da marca no topo e o conteúdo abaixo
    private String page(String content) {
        return """
                <!doctype html>
                <html lang="pt-BR">
                <body style="margin:0;padding:0;background:#0b0d12;font-family:Arial,Helvetica,sans-serif;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#0b0d12;padding:32px 0;">
                    <tr><td align="center">
                      <table role="presentation" width="560" cellpadding="0" cellspacing="0"
                             style="background:#151923;border-radius:12px;overflow:hidden;color:#e8eaf0;">
                        <tr><td>
                          <img src="cid:%s" width="560" height="168" alt="Ace Motors"
                               style="display:block;width:100%%;max-width:560px;height:auto;border:0;">
                        </td></tr>
                        <tr><td style="padding:36px 40px;">
                          %s
                        </td></tr>
                      </table>
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(BANNER_CID, content);
    }

    // Anexa o banner PNG (1200x360, exibido com 560 px de largura) embutido na mensagem, referenciado por cid:ace-banner
    private void addBanner(MimeMessageHelper helper) throws MessagingException {
        helper.addInline(BANNER_CID, new ClassPathResource(BANNER_PATH), "image/png");
    }
}
