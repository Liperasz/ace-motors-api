package io.github.liperasz.acemotors.config.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

// Aplicações (clients OAuth) cadastradas em app.oauth.clients[...]: o frontend Angular e um app mobile.
// Cada uma tem id, segredo e os escopos que o token dela recebe (read e/ou write)
@ConfigurationProperties(prefix = "app.oauth")
public record OAuthClientProperties(List<Client> clients) {

    public record Client(String id, String secret, List<String> scopes) {
    }
}
