# 6. Arquitetura

## 6.1 Visão em camadas

A API é um monólito Spring Boot organizado em camadas. Cada camada só conhece a de baixo, e as entidades JPA nunca saem da API: o JSON é sempre um DTO.

```mermaid
flowchart TB
    subgraph Entrada
        SEC[Spring Security<br/>JWT ou Basic, RouteRules, CORS]
        INT[PermissionCheckInterceptor<br/>@PreAuthorize antes do corpo]
    end
    CTRL[controller<br/>recebe, valida o DTO, converte para resposta]
    SRV[service<br/>regras de negócio, @Transactional]
    REPO[repository<br/>Spring Data JPA, Criteria API, relatórios]
    DB[(MySQL)]
    EXC[exceptionhandler<br/>ApiExceptionHandler]
    JOB[job<br/>tarefas agendadas]
    DISK[/uploads/]

    SEC --> INT --> CTRL --> SRV --> REPO --> DB
    JOB --> SRV
    SRV --> DISK
    CTRL -.->|exceções| EXC
    SRV -.->|exceções| EXC
```

| Camada | Pacote | Responsabilidade |
|---|---|---|
| Configuração | `config`, `config.security` | Segurança (dois profiles), CORS, OpenAPI, arquivos estáticos e cache, fuso de negócio, tarefas agendadas e assíncronas, dados de demonstração e conferências de produção. |
| Controller | `controller` | Mapeia a URL, recebe `Pageable` já com ordem total (`StablePageableResolver`: `id` como último desempate), valida o corpo (`@Valid`), confere a permissão (`@PreAuthorize`), chama o service e converte a entidade em DTO. Não tem regra de negócio. |
| DTO | `dto.<recurso>` | `record`s de entrada (`XxxRequest`, com Bean Validation) e de saída (`XxxResponse.from(entity)`, `XxxSummary`). |
| Service | `service` | Regras de negócio e transações. Lança `ResourceNotFoundException` (404), `BusinessException` (400/409 com a chave da mensagem) e `TooManyRequestsException` (429). |
| Repository | `repository` | Interfaces Spring Data; filtros e paginação com Criteria API (`repository.<recurso>`); consultas dos relatórios (`repository.report`); `UPDATE`s condicionais e travas (`SELECT ... FOR UPDATE`). |
| Entidade | `entity`, `enums` | Mapeamento JPA das tabelas (relacionamentos `LAZY`, status como `enum`). |
| Segurança | `security` | Usuário logado (`CurrentUser`), emissão de tokens, cookie do refresh token, sessões, limite de tentativas. |
| Erros | `exceptionhandler` | Traduz toda exceção para a lista `[{"code", "userMessage", "developerMessage"}]`. |
| Tarefas | `job` | `ExpiredOrderJob` (todo minuto) e `AccountAnonymizationJob` (todo dia às 3h). |
| Eventos | `event` | `ResourceCreatedEvent`: um listener monta o cabeçalho `Location` das respostas 201. |
| Utilitários | `util`, `validation` | Algoritmo de Luhn e máscaras (`CardUtils`); validação de tamanho em bytes (`@MaxBytes`). |

## 6.2 Caminho de uma requisição

Exemplo: o cliente finaliza a compra (`POST /me/orders`).

```mermaid
sequenceDiagram
    autonumber
    actor C as Aplicação (cliente)
    participant F as Filtros do Spring Security
    participant I as PermissionCheckInterceptor
    participant OC as ClientOrderController
    participant OS as OrderService
    participant R as Repositories
    participant DB as MySQL

    C->>F: POST /me/orders + Bearer JWT
    F->>F: valida assinatura, validade e tipo do JWT
    F->>F: RouteRules: /me/** exige ROLE_CLIENT e escopo write
    F->>I: autenticado
    I->>I: avalia o @PreAuthorize (ROLE_PLACE_ORDER) antes de ler o corpo
    I->>OC: permitido
    OC->>OC: @Valid CheckoutRequest (400 com um erro por campo)
    OC->>OS: checkout(personId do token, request)
    OS->>R: cliente ativo, endereço do cliente, itens, produtos
    OS->>R: incrementUsage do cupom (UPDATE condicional)
    OS->>R: grava pedido, itens, snapshot e histórico
    R->>DB: transação única
    OS-->>OC: Orders
    OC-->>C: 201 + Location /me/orders/{id} + OrderResponse
```

- A identidade **sempre** vem do token (`CurrentUser.personId()`): o cliente nunca envia o próprio id, e recurso de outro cliente é buscado com o id dele junto (`findByIdAndClientId`), resultando em 404.
- O **interceptor** existe porque o Spring valida o corpo (`@Valid`) antes do `@PreAuthorize`: sem ele, quem não tem permissão receberia os erros de validação (400) em vez de 403.
- **`open-in-view` ligado** (decisão consciente): os DTOs leem relacionamentos `LAZY` no controller, com o `EntityManager` ainda aberto, sem consultas especiais em cada service.

## 6.3 Fluxos de autenticação

### Login, renovação e logout

```mermaid
sequenceDiagram
    autonumber
    actor A as Aplicação (angular)
    participant T as TokenController
    participant AM as AuthenticationManager
    participant TS as TokenService
    participant DB as MySQL

    A->>T: POST /oauth/token (Basic angular:segredo)<br/>grant_type=password, e-mail, senha
    T->>T: confere a aplicação e o limite de tentativas
    T->>AM: autentica e-mail e senha (BCrypt)
    AM->>AM: só depois da senha: bloqueio e encerramento da conta
    T->>TS: emite access token (JWT 15 min) e refresh token (24 h)
    TS->>DB: registra o refresh token (jti)
    T-->>A: 200 {access_token} + Set-Cookie refreshToken (HttpOnly, Path=/oauth)

    Note over A,T: access token vencido ou 401
    A->>T: POST /oauth/token grant_type=refresh_token (cookie vai sozinho)
    T->>DB: rotate: UPDATE ... SET rotated_at WHERE jti = ? AND não revogado
    alt token válido e ainda não trocado (ou trocado há até 10 s)
        T-->>A: 200 {novo access_token} + novo cookie
    else token reutilizado ou revogado
        T->>DB: revoga todas as sessões da pessoa
        T-->>A: 400/401, volta para o login
    end

    A->>T: POST /oauth/revoke (Basic da aplicação + cookie)
    T->>DB: revoked_at = agora
    T-->>A: 204 + cookie apagado
```

O servidor de autorização OAuth antigo do Spring não existe mais nas versões atuais; por isso o `POST /oauth/token` é escrito à mão com o `AuthenticationManager` do Spring Security e o `NimbusJwtEncoder`. Há dois `JwtDecoder`: o de access token (padrão, usado em toda requisição) e o de refresh token (só para o cookie), que conferem o claim `token_use` para um tipo nunca ser aceito no lugar do outro.

### Pagamento com cartão

```mermaid
sequenceDiagram
    autonumber
    actor C as Cliente
    participant PS as PaymentService
    participant OS as OrderService
    participant DB as MySQL

    C->>PS: POST /me/orders/{id}/payments (cartão)
    PS->>DB: SELECT ... FOR UPDATE no pedido (primeira leitura da transação)
    PS->>PS: pedido aguardando? dentro do prazo? sem PIX pendente?
    PS->>PS: Luhn ou cartão salvo do cliente e do mesmo tipo
    alt aprovado
        PS->>DB: payment APPROVED + histórico
        PS->>OS: changeStatus(PAID)
        OS->>DB: decreaseStock (UPDATE condicional) para cada item
        OS->>DB: orders.status = PAID + histórico
        PS-->>C: 201 APPROVED
    else número inválido
        PS->>DB: payment DECLINED + histórico
        PS-->>C: 201 DECLINED
    end
```

A trava do pedido faz duas tentativas simultâneas (ou um pagamento e um cancelamento) acontecerem uma depois da outra: a segunda já encontra o pedido pago ou cancelado.

## 6.4 Configuração por ambiente

Toda configuração variável vem de variáveis de ambiente, lidas do `.env` na raiz (`spring.config.import=optional:file:.env[.properties]`), que fica fora do git. O modelo comentado é o `.env.example`, e o `README.md` tem a tabela de todas as variáveis.

| Item | Desenvolvimento | Produção (`APP_ENV=production`) |
|---|---|---|
| Profile de segurança | `oauth-security` (padrão) ou `basic-security` | Só `oauth-security` |
| Cookie do refresh token | `Secure` opcional | `Secure` obrigatório (HTTPS) |
| Dados de exemplo | Senha `senha12345` | Senha inutilizada na subida; super administrador criado por `ADMIN_EMAIL`/`ADMIN_PASSWORD` |
| Dados de demonstração (`DEMO_DATA`) | Opcionais | Recusados |
| Recuperação de senha sem e-mail | Link no log | 503, o link nunca vai para o log |
| Servidor de e-mail | Simulado (log) ou o Mailpit do compose, que só captura as mensagens (padrão da API em container) | SMTP de verdade; `MAIL_HOST=mailpit` é recusado |
| IP do cliente | Conexão direta | `FORWARD_HEADERS_STRATEGY=native` atrás do proxy reverso |

A classe `config/ProductionSetup` confere essas condições e impede a subida da API se algo estiver inseguro.

## 6.5 Implantação

```mermaid
flowchart LR
    subgraph Servidor
        subgraph Docker Compose
            API[Container api<br/>eclipse-temurin 17 JRE<br/>usuário app, porta 8080]
            DB[(Container mysql<br/>MySQL 8.4<br/>127.0.0.1:3306)]
            MP[Container mailpit<br/>só em desenvolvimento<br/>SMTP 1025, tela 8025]
            V1[(volume mysql_data)]
            V2[(volume uploads_data)]
        end
        WEB[Container web<br/>nginx com o frontend<br/>porta 80]
        NGINX[Proxy HTTPS<br/>Tailscale Funnel ou Nginx]
    end
    U[Navegador] -->|HTTPS| NGINX -->|HTTP| API
    NGINX -->|HTTP| WEB
    API --> DB
    API -.->|SMTP| MP
    DB --- V1
    API --- V2
```

- **Imagem da API** (`Dockerfile`): construção em duas etapas, uma com o JDK (compila e empacota o `.jar`) e outra só com o JRE, rodando como o usuário sem privilégios `app`.
- **Compose:** `docker compose up -d` sobe o MySQL e o Mailpit (desenvolvimento); `docker compose --profile full up -d --build` sobe também a API, que espera o banco ficar saudável (`healthcheck`). O banco só aceita conexões da própria máquina, e as imagens enviadas ficam num volume. O **Mailpit** (`axllent/mailpit`, portas `127.0.0.1:1025` para SMTP e `127.0.0.1:8025` para a tela e a API HTTP) captura os e-mails da API em desenvolvimento: sem variáveis `MAIL_*` no `.env`, a API em container envia para ele, e os testes do frontend leem o código do cadastro pela API HTTP dele. Em produção o e-mail vai para um SMTP de verdade.
- **Servidor** (`docker-compose.server.yml`): MySQL, API e frontend (o repositório `ace-motors-web` ao lado, com o endereço da API gravado no build), todos com `restart: unless-stopped`, sem o Mailpit e com as portas só na própria máquina (`127.0.0.1:8080` e `:8081`). O HTTPS fica num proxy na frente; na publicação de demonstração é o Tailscale Funnel, com o frontend na porta 443 e a API na 8443 do mesmo endereço (mesmo site, então o cookie `SameSite=Strict` continua valendo), e a API usa `FORWARD_HEADERS_STRATEGY=framework`: o Funnel sobrescreve o `X-Forwarded-For` com o IP do visitante, mas não manda `X-Forwarded-Port`, e o `native` (Tomcat) tomaria a API como porta 443, a mesma origem do frontend, sem responder ao CORS.
- **Uma instância só:** o limite de tentativas de login fica na memória da API e as imagens no disco dela (limitação aceita, ver o capítulo de decisões).

## 6.6 Tecnologias

| Item | Escolha | Observação |
|---|---|---|
| Linguagem | Java 17 | `record`s para DTOs, `switch` e `text blocks`. |
| Framework | Spring Boot 4.1.3 | Spring Framework 7, Spring Security 7.1, Hibernate 7, Jackson 3. Starters modulares (`spring-boot-starter-webmvc`, `-data-jpa`, `-validation`, `-flyway`, `-security`, `-mail`). |
| Segurança | Spring Security + OAuth2 Resource Server + Nimbus JOSE | JWT HS256. |
| Banco | MySQL 8.4 + Flyway | `flyway-mysql`. |
| Documentação | springdoc-openapi 3.1 | Swagger UI em `/swagger-ui.html`. |
| Relatório em PDF | JasperReports 7.0 | Modelo `src/main/resources/reports/sales.jrxml`, compilado na primeira chamada; fontes DejaVu embutidas. |
| Testes | JUnit 5, Testcontainers, Spring Boot Test | MySQL 8.4 descartável por execução. |
| Build | Maven Wrapper | Sem instalar o Maven. |
| Sem | Lombok, MapStruct | Getters, setters e conversões explícitos, fáceis de ler e explicar. |
