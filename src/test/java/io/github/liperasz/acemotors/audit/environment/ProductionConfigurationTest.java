package io.github.liperasz.acemotors.audit.environment;

import io.github.liperasz.acemotors.config.ProductionSetup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Configuração insegura impede a subida em produção (teste de unidade: a API inteira não chegaria a subir)
@Tag("audit")
class ProductionConfigurationTest {

    private MockEnvironment safe() {
        return new MockEnvironment()
                .withProperty("app.environment", "production")
                .withProperty("app.security.cookie.secure", "true")
                .withProperty("app.demo-data", "false")
                .withProperty("app.bootstrap.admin-email", "operador@acemotors.com")
                .withProperty("app.bootstrap.admin-password", "senha-de-producao-forte")
                .withProperty("app.email-confirmation.code-secret", "segredo-de-producao-dos-codigos-de-e-mail");
    }

    private ProductionSetup setup(MockEnvironment environment) {
        return new ProductionSetup(null, null, null, null, null, environment);
    }

    @Test
    @DisplayName("Produção: configuração segura passa na conferência")
    void shouldAcceptSafeConfiguration() {
        assertThatCode(() -> setup(safe()).checkConfiguration()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Produção: sem ADMIN_EMAIL/ADMIN_PASSWORD a API não sobe")
    void shouldRefuse_withoutAdministrator() {
        MockEnvironment environment = safe().withProperty("app.bootstrap.admin-password", "");

        assertThatThrownBy(() -> setup(environment).checkConfiguration()).hasMessageContaining("ADMIN_EMAIL");
    }

    @Test
    @DisplayName("Produção: senha curta do administrador inicial → a API não sobe")
    void shouldRefuse_withWeakAdministratorPassword() {
        MockEnvironment environment = safe().withProperty("app.bootstrap.admin-password", "curta");

        assertThatThrownBy(() -> setup(environment).checkConfiguration()).hasMessageContaining("ADMIN_PASSWORD");
    }

    @Test
    @DisplayName("Produção: sem EMAIL_CODE_SECRET (ou com menos de 32 caracteres) a API não sobe")
    void shouldRefuse_withoutEmailCodeSecret() {
        assertThatThrownBy(() -> setup(safe().withProperty("app.email-confirmation.code-secret", ""))
                .checkConfiguration()).hasMessageContaining("EMAIL_CODE_SECRET");
        assertThatThrownBy(() -> setup(safe().withProperty("app.email-confirmation.code-secret", "curto"))
                .checkConfiguration()).hasMessageContaining("EMAIL_CODE_SECRET");
    }

    @Test
    @DisplayName("Produção: DEMO_DATA=true → a API não sobe")
    void shouldRefuse_withDemoData() {
        MockEnvironment environment = safe().withProperty("app.demo-data", "true");

        assertThatThrownBy(() -> setup(environment).checkConfiguration()).hasMessageContaining("DEMO_DATA");
    }

    @Test
    @DisplayName("Produção: COOKIE_SECURE=false → a API não sobe")
    void shouldRefuse_withInsecureCookie() {
        MockEnvironment environment = safe().withProperty("app.security.cookie.secure", "false");

        assertThatThrownBy(() -> setup(environment).checkConfiguration()).hasMessageContaining("COOKIE_SECURE");
    }

    @Test
    @DisplayName("Produção: e-mail apontando para o Mailpit (capturador de desenvolvimento) → a API não sobe")
    void shouldRefuse_withMailpitAsMailServer() {
        MockEnvironment environment = safe()
                .withProperty("app.mail.enabled", "true")
                .withProperty("spring.mail.host", "mailpit");

        assertThatThrownBy(() -> setup(environment).checkConfiguration()).hasMessageContaining("MAIL_HOST");
    }

    @Test
    @DisplayName("Produção: e-mail com servidor SMTP de verdade passa na conferência")
    void shouldAccept_withRealMailServer() {
        MockEnvironment environment = safe()
                .withProperty("app.mail.enabled", "true")
                .withProperty("spring.mail.host", "smtp.gmail.com");

        assertThatCode(() -> setup(environment).checkConfiguration()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Produção: SECURITY_PROFILE=basic-security → a API não sobe")
    void shouldRefuse_withBasicSecurity() {
        MockEnvironment environment = safe();
        environment.setActiveProfiles("basic-security");

        assertThatThrownBy(() -> setup(environment).checkConfiguration()).hasMessageContaining("basic-security");
    }
}
