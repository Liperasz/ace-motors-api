# CLAUDE.md

Guia do projeto para o agente. Leia inteiro antes de mexer no código. Última revisão: 2026-12-05.

## 1. Projeto

Backend Spring Boot do **Ace Motors**, e-commerce fictício de veículos de luxo da marca própria **Ace**: carros, motos, micromobilidade (patinetes e bicicletas elétricas), helicópteros, jatos executivos e embarcações. Os modelos não existem, mas são plausíveis (nada futurista), nunca de marcas reais (nada de BMW, Ferrari...: sempre "Ace <modelo>", com o modelo em inglês e criativo, como Ace Voltage R ou Ace Whirlwind H6; nunca em português), e as imagens dos produtos são geradas por IA. Trabalho final da disciplina de Desenvolvimento de Sistemas (UTFPR). Este repositório é **só a API REST**; o frontend Angular (`ace-motors-web`) fica em outro repositório.

- Os três checkpoints da disciplina estão entregues: 1 (modelagem, Flyway), 2 (funcionalidades) e 3 (segurança). Hoje o trabalho é manutenção, ajustes pedidos pelo usuário e a integração com o frontend.
- **Documento de análise** em `docs/` (português, a fonte da verdade dos requisitos): `01` visão geral, `02` requisitos (`RF-xx`, `RNF-xx`) e regras de negócio (`RN-xx`), `03` casos de uso, `04` modelagem e dicionário de dados, `05` diagramas de estados, `06` arquitetura, `07` segurança e permissões, `08` catálogo da API, `09` testes, `10` decisões e glossário, `11` guia de integração do frontend. Diagramas em Mermaid. **Mudou uma regra, um endpoint, uma tabela ou uma permissão: atualize o capítulo correspondente no mesmo commit.** O dicionário de dados (cap. 4) e o catálogo de endpoints (cap. 8) devem continuar batendo com o `information_schema` e com a `access-matrix.csv`.
- **Coleção do Postman** em `postman/` (todos os endpoints; `postman/run-newman.sh` roda pelo Newman no Docker, com a API no ar). Endpoint novo: acrescente a requisição na pasta da área e rode a coleção. Os logins de cliente usam duas contas já confirmadas que o script cria no MySQL do compose (`loginEmail`/`loginId`, `login2Email`/`login2Id`); `--accounts` só cria e mostra essas contas.
- **Fora do repositório**, na pasta de cima (`projeto-final/`, sem git): `docs/03-requisitos-web.md` (requisitos e paleta de cores do frontend, ainda não levados para o repositório web), `ideia.md` e `proposta-inicial.pdf`.
- Projeto de referência do professor (Algamoney, Java 8 / Spring Boot 2): https://github.com/giuvane/tds-api. Serve para entender o **conceito** de cada aula, nunca para copiar: as versões são muito antigas.

## 2. Como trabalhar com o usuário

- **Converse em português.** Código e identificadores em inglês; comentários, mensagens da API e documentos em português.
- **Planeje antes e execute em passos pequenos**, parando no fim de cada passo para o usuário revisar. Só avance depois do OK dele.
- **Quem testa é o agente.** O usuário não quer instalar nada nem mexer no Docker: o agente sobe o banco, roda a API, testa e mostra o resultado.
- No fim de cada passo, entregue: arquivos criados ou alterados; tabela de testes (verificação → esperado × obtido); decisões tomadas e o que o usuário deve revisar.
- **Nível:** o mais profissional possível, como um produto entregue a um cliente real (segurança de verdade, documentação, configuração por ambiente), mas com código que o usuário consiga entender e explicar ao professor. Sem camadas ou bibliotecas desnecessárias.
- **Ainda não há produção.** Nenhum banco ou usuário real depende da API: qualquer coisa pode ser alterada (migrations aplicadas, schema, contratos da API, dados de exemplo) sem se preocupar com compatibilidade ou com o que só seria proibido em produção. Prefira corrigir na origem a acrescentar remendos.
- **Git:**
  - uma branch por passo (`feat/...`, `fix/...`, `refactor/...`, `docs/...`, `chore/...`), a partir da `main`;
  - commits no padrão **Conventional Commits**, em inglês;
  - com os testes passando: `git merge --no-ff -m "merge: <branch>"`, apagar a branch e fazer `git push origin main`;
  - **nunca** adicionar `Co-Authored-By` nos commits.
- O código não precisa ser igual ao do professor: use os recursos atuais do Java 17 e do Spring Boot 4, mantendo os conceitos das aulas.

## 3. Stack e ambiente

- **Java 17**, **Spring Boot 4.1.3** (Spring Framework 7, Spring Security 7.1, Hibernate 7, **Jackson 3**), Maven pelo wrapper `./mvnw`.
- Starters **modulares**: `spring-boot-starter-webmvc` (não o `-web`), `-data-jpa`, `-validation`, `-flyway` + `flyway-mysql`, `-security`, `-mail`; `spring-security-oauth2-resource-server` + `-jose` (JWT com Nimbus); `springdoc-openapi-starter-webmvc-ui` **3.1.x** (a linha do Boot 4.1; a 3.2.x é do Boot 4.2); `jasperreports` **7.0.x** + `-jdt`, `-pdf`, `-fonts` (relatório em PDF; formato de JRXML da 7, `<element kind=...>`, e traz o Jackson 2, que convive com o 3); `mysql-connector-j`; `devtools`. Testes: `spring-boot-starter-{data-jpa,validation,webmvc}-test`.
- **Sem Lombok**: getters e setters explícitos.
- **MySQL 8.4 via Docker** (`docker-compose.yml`, serviço `mysql`, porta 3306).
- **Configuração:** o `application.properties` lê o `.env` da raiz (`spring.config.import=optional:file:.env[.properties]`); o compose usa o mesmo arquivo. O `.env` é gitignored; o modelo comentado é o `.env.example`, e o `README.md` tem a tabela de todas as variáveis. **Variável nova:** documente nos dois.
- Propriedades importantes:
  - `spring.jpa.hibernate.ddl-auto=validate`: o Flyway cria o schema, o Hibernate só confere;
  - `spring.jpa.open-in-view=true`: os DTOs leem relacionamentos LAZY no controller (decisão consciente);
  - `spring.jackson.deserialization.fail-on-unknown-properties=true`: campo desconhecido no JSON → 400;
  - `spring.profiles.active=${SECURITY_PROFILE:oauth-security}`.

### Comandos
- `docker compose up -d`: sobe o MySQL e o Mailpit (capturador de e-mails de desenvolvimento, SMTP `127.0.0.1:1025`, tela e API HTTP em `http://localhost:8025`).
- `./mvnw spring-boot:run`: API em `http://localhost:8080`; Swagger em `/swagger-ui.html`.
- `docker compose --profile full up -d --build`: MySQL + Mailpit + API em container (entrega, RNF06). Sem `MAIL_*` no `.env`, a API do container envia os e-mails para o Mailpit (padrões no `docker-compose.yml`); os testes e2e do frontend leem o código do cadastro por `GET :8025/api/v1/search?query=to:"<e-mail>"` (`docs/11`, seção 7). A API na máquina continua com o e-mail simulado no log.
- `./mvnw package`: gera o jar. Os testes precisam só do Docker: sobem um MySQL 8.4 descartável (Testcontainers, `src/test/resources/test.properties`), sem usar o banco do compose nem o `.env`.

## 4. Como testar (o agente faz isso)

**Suíte automatizada (portão de todo merge):** `./mvnw clean test` (uns 5 min; só precisa do Docker). Cada teste sobe a API numa porta aleatória contra um MySQL 8.4 descartável (Testcontainers, `TestcontainersConfiguration`) e cria os próprios dados.
- Ficam em `src/test/java/.../audit/<família>`: `access` (matriz de acesso gerada de `src/test/resources/audit/access-matrix.csv`: endpoint novo sem linha quebra o `AccessMatrixCoverageTest`), `state` (transições), `money`, `lifecycle`, `concurrency`, `leak` (vazamento e mass assignment), `abuse` (limites), `environment` (fuso, collation, várias instâncias) e `derived` (relatórios e médias). Base comum: `audit/AuditTestBase`.
- `@DisplayName` cita a regra (`R-xx`) quando há uma; a tag `postgres` (portabilidade para PostgreSQL) fica fora da execução padrão (`-Dtest.excludedGroups=` roda tudo, `-Daudit.db=postgres` troca o motor).
- Regra nova ou alterada: teste novo no pacote da família, antes do código.
- Cliente criado por `POST /auth/register` só faz login com o e-mail confirmado: os helpers de cadastro chamam `confirmEmail(email)` (`AuditTestBase`, direto no banco). Para testar o fluxo do código, troque o `code_hash` pelo HMAC-SHA256 de um código conhecido com o `EMAIL_CODE_SECRET` do `test.properties` (`EmailConfirmationTest`), e use um IP próprio por teste (`X-Forwarded-For`) por causa do limite por IP.

**Smoke manual com `curl`** (o que mudou, com a API de verdade):

1. `docker compose up -d` e esperar o `mysqladmin ping`. SQL direto: `docker compose exec -T mysql sh -c 'mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" -e "..."'`. **Nunca leia nem imprima os valores do `.env`** (para usá-los em comando, leia sem exibir).
2. Subir a API em background com `nohup ./mvnw -q spring-boot:run > <log no scratchpad> 2>&1 &` e esperar `Started AceMotorsApplication`.
3. Testar com `curl` (`-w '%{http_code}'`, `-D -` para ver cabeçalhos como `Location`, `Set-Cookie` e `Retry-After`) e `jq`. Login: `POST /oauth/token` com `-u "angular:<OAUTH_ANGULAR_SECRET lido do .env sem exibir>"` e `-d grant_type=password -d username=... -d password=...`; depois `-H "Authorization: Bearer <access_token>"`. Cubra o que mudou e o entorno:
   - caminho normal: 200/201 (com `Location`) e 204;
   - validação (400, um erro por campo), regras de negócio (400/409), id inexistente ou de outro cliente (404);
   - segurança: sem token (401), perfil errado (403), aplicação `mobile` em escrita (403);
   - paginação e filtros, quando houver.

   Mudança em segurança: teste também com a API em `SECURITY_PROFILE=basic-security` (`curl -u email:senha`). Recuperação de senha e confirmação do cadastro: o link e o código aparecem no log da API (`[E-mail simulado] ... da pessoa <id>`). Anonimização: suba a API com `ACCOUNT_ANONYMIZATION_CRON="*/5 * * * * *"`. Só faça merge com tudo passando.
4. Parar a API **num comando separado**: `pkill -f 'acemotors.AceMotorsApplicatio[n]'; pkill -f 'spring-boot:ru[n]'`. O colchete evita que o `pkill` mate o próprio shell, e um comando que também contenha `spring-boot:run` seria morto junto.
5. No fim, devolva o banco ao estado de antes e apague a pasta `uploads/` criada nos testes. Limpeza: `TRUNCATE` de todas as tabelas menos `flyway_schema_history` (com `SET FOREIGN_KEY_CHECKS=0`) e reaplicar, em ordem de versão (`sort -V`), todos os `V*seed_data.sql` com `--default-character-set=utf8mb4` (sem esse parâmetro os acentos são corrompidos). Se a demonstração estava carregada (`flyway_schema_history` tem `R__demo_data.sql`), reaplique também o `db/demo/R__demo_data.sql`.

**Dados de demonstração** (`DEMO_DATA=true`): `src/main/resources/db/demo/R__demo_data.sql`, uma migration repetível e idempotente (`INSERT IGNORE`, ids a partir de 101 para pessoas e 1001 para pedidos, datas relativas a `NOW()`), acrescentada pelo `config/DemoDataConfig`. São 9 clientes (108 bloqueado, 110 anonimizado), produtos 15–18, cupons 101–103 e cerca de 40 pedidos. Se mudar o arquivo, a recarga por cima (`INSERT IGNORE`) não corrige linhas antigas: limpe o banco e reaplique.

**Dados de exemplo:** admin id 1 (`admin@acemotors.com`), clientes 2 (Ana, `ana@email.com`) e 3 (Bruno, `bruno@email.com`), todos com a senha `senha12345`. Endereços 1 (Ana) e 2 (Bruno). Categorias 1–9 (1–4 Carros e as propulsões Elétricos, Combustão, Híbridos; 5–9 Motos, Helicópteros, Micromobilidade, Jatos executivos, Embarcações; grupo `VEHICLE_TYPE` em 1 e 5–9, `TECHNOLOGY` em 2–4, com `display_order`; os tipos têm modelo de specs), produtos 1–14 (1–6 carros, 7–14 os demais tipos; o 4 está OUT_OF_STOCK e o 6 INACTIVE; todos com ficha técnica e descrição longa, galerias de 4 imagens nos produtos 1–9, V22 + `src/main/resources/seed/products/`, copiadas para `uploads/` na subida pelo `config/SeedImagesConfig`; 10–14 ainda sem imagens). Cada produto tem uma categoria de tipo e uma de propulsão. Cupons `ACE10`, `MENOS5000` e `BLACK2025` (expirado).

## 5. Arquitetura

Raiz: `io.github.liperasz.acemotors`

```
config/            WebConfig (/uploads com cache, interceptor de permissão), OpenApiConfig (Swagger), SchedulingConfig,
                   AsyncConfig, BusinessZoneConfig (fuso de negócio), ProductionSetup (subida em produção),
                   SeedImagesConfig (copia as imagens de exemplo para uploads/)
config/security/   BasicSecurityConfig e OAuthSecurityConfig (um por profile), RouteRules, PermissionCheckInterceptor, CorsConfig,
                   AuthenticationConfig, PasswordConfig, MethodSecurityConfig, OAuthClientProperties
controller/        XxxController: só recebe, chama o service e converte para DTO.
                   Área do cliente: Client*Controller e controllers em /me/...; administração: rotas sem /me
dto/<recurso>/     records XxxRequest / XxxResponse (static from(entity)) / XxxSummary
entity/            entidades JPA
enums/             status e tipos
event/             ResourceCreatedEvent + listener (cabeçalho Location)
exceptionhandler/  ApiExceptionHandler (@ControllerAdvice) + record ApiError(code, userMessage, developerMessage)
job/               tarefas agendadas (AccountAnonymizationJob, ExpiredOrderJob)
repository/        Spring Data; filter/ (XxxFilter), <x>/ (Criteria API + paginação), report/
security/          AppUser, AppUserDetailsService, CurrentUser, TokenService, RefreshTokenCookie,
                   SessionService, LoginAttemptService, ApiAuthErrorHandler
service/           regras de negócio (@Transactional); exception/ (ResourceNotFound 404, Business 400/409, TooManyRequests 429)
util/              CardUtils (Luhn e máscaras)
validation/        anotações de Bean Validation próprias (MaxBytes)
```

**Fluxo padrão de um recurso** (copie o modelo de Category/Product):
- **Controller:** injeção pelo construtor; `@Valid @RequestBody`; devolve `XxxResponse.from(entity)`; coleções devolvem `Page<...>` recebendo `Pageable`.
- **POST:** `publisher.publishEvent(new ResourceCreatedEvent(this, response, id))` + `ResponseEntity.status(CREATED)`. Quando o recurso é lido em outra URL (checkout → `/me/orders/{id}`), monte o `Location` com `ServletUriComponentsBuilder.fromCurrentContextPath()`.
- **DELETE:** `@ResponseStatus(NO_CONTENT)`. No service, busque antes de excluir (o `deleteById` não avisa id inexistente) e chame `flush()` para o erro de FK virar 400 dentro do método.
- **Atualização parcial de status:** `PUT /{id}/status` grava um `XxxStatusHistory`; o administrador vem do token (`CurrentUser`), nunca do corpo; o mesmo status atual → 400 `status.unchanged`.
- **Filtro + paginação:** `XxxFilter` com getters/setters (datas com `@DateTimeFormat(pattern = "yyyy-MM-dd")`); `XxxRepositoryImpl` monta os `Predicate`s, aplica `QueryUtils.toOrders(...)`, `setFirstResult/setMaxResults` e um `count` com os mesmos filtros. JSON paginado: `{ "content": [...], "page": {...} }` (`@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)`).

## 6. Estilo de código

- Comentários curtos, em português, só onde explicam o "porquê" ou a regra de negócio.
- Comentários, mensagens e documentação falam **só do projeto**: nada de referências externas como apresentação, professor, aulas, checkpoints ou códigos de requisito (RF/RNF).
- Imports: `jakarta.persistence.*` nas entidades e `org.springframework.web.bind.annotation.*` nos controllers.
- **Entidades:** campos `private` com uma linha em branco entre eles; construtor vazio `public Xxx () {\n\n    }`; getters/setters explícitos (`boolean` usa `isX()`); auditoria com `Instant` + `@CreationTimestamp`/`@UpdateTimestamp`, datas de calendário com `LocalDate`; `@Enumerated(EnumType.STRING)`; relacionamentos `LAZY`.
- **Demais classes:** injeção por construtor com campos `private final`; construtor escrito `public XxxService (Deps...) {` (com espaço antes do parêntese); atribuições na ordem dos campos.
- **DTOs:** `record`; anotações de Bean Validation em linhas separadas, acima de cada componente.
- Nomes: `XxxController`, `XxxService`, `XxxRepository`, `XxxRequest`/`XxxResponse`. URLs em inglês, no plural, kebab-case.
- **Nunca devolva entidade JPA no JSON, nem senha, `passwordHash` ou token de recuperação.**
- Nada de Lombok, MapStruct ou biblioteca nova sem necessidade; prefira o que o Spring já oferece.

## 7. Segurança (como está montada)

- **Profiles:** `oauth-security` (padrão: login em `POST /oauth/token`, JWT nas demais requisições) e `basic-security` (Basic Auth em toda requisição, só para demonstrar as aulas 01–02). Os dois usam as mesmas regras.
- **Duas camadas de autorização:**
  1. `RouteRules`, por URL e antes do controller: rotas públicas; `/me` e `/me/password` para qualquer usuário logado; `/me/**` só `ROLE_CLIENT`; áreas de admin (`/clients`, `/orders`, `/payments`, `/administrators`, `/reports`, `/coupons`, escrita no catálogo, `DELETE /reviews`) só `ROLE_ADMINISTRATOR`. No profile de token também confere o escopo (GET → `SCOPE_read`, demais → `SCOPE_write`).
  2. `@PreAuthorize("hasAuthority('ROLE_...')")` em cada método, com as permissões do banco (tabelas `permission` e `person_permission`; 17 de administrador e 6 de cliente, dadas no cadastro conforme o `profile`). O super administrador (`administrator.super_admin`) ganha também `ROLE_SUPER_ADMINISTRATOR` no login, exigida (no `RouteRules` e no `@PreAuthorize`) para criar, editar, desativar e reativar administradores.
- **Quem age vem do token:** `CurrentUser.personId()` e `isAdministrator()`. O cliente nunca manda o próprio id; recurso de outro cliente → 404 (use `findByIdAndClientId`/`...OrderClientId`).
- **Tokens:** access token JWT HS256 de 15 min (`TokenService`; claims `person_id`, `authorities`, `scope`, `token_use=access`, `iss=ace-motors-api`). Refresh token de 24 h só no cookie HttpOnly `refreshToken` (`Path=/oauth`), registrado na tabela `refresh_token`, com rotação a cada uso por `UPDATE` atômico (`RefreshTokenRepository.rotate`, coluna `rotated_at`): o mesmo token trocado há no máximo 10 s ainda é aceito (abas renovando juntas); fora disso, ou se foi revogado por logout/encerramento, reaproveitar revoga todas as sessões. Logout em `POST /oauth/revoke`, que também exige o Basic da aplicação.
- **Sessões:** `SessionService.revokeAll(personId)` em troca ou redefinição de senha, bloqueio, desativação e anonimização.
- **Login:** `AuthenticationConfig` confere bloqueio, encerramento da conta e confirmação do e-mail só **depois** da senha (e-mail não confirmado → 403 `auth.email-not-confirmed`). `LoginAttemptService` (em memória, com teto de entradas): por **e-mail**, de qualquer IP, 5 senhas erradas travam o login por 1 min, depois 2, 4... até `LOGIN_LOCK_MINUTES`; por **IP**, senhas erradas em mais de `LOGIN_IP_MAX_ACCOUNTS` (20) e-mails diferentes travam o IP (429 + `Retry-After`). O IP vem do `X-Forwarded-For` só com `FORWARD_HEADERS_STRATEGY=native` (atrás do Nginx, que sobrescreve o cabeçalho); os testes usam `native`. A simulação de cupom tem limite por cliente (`COUPON_VALIDATION_MAX_PER_MINUTE`, 20; `security/RequestLimiter`), e a confirmação do e-mail, por IP (seção 9).
- **Recuperação de senha:** token aleatório de uso único (30 min); o banco guarda só o SHA-256; sempre 204; no máximo 5 links por conta por hora. `MailService` (`@Async`) escreve o link no log com `MAIL_ENABLED=false` ou envia por SMTP (Gmail com senha de app). Com `APP_ENV=production` e o e-mail desligado, a recuperação responde 503 `password-recovery.unavailable` e o link nunca vai para o log. Eventos de segurança (bloqueio de login, de IP, reuso de refresh token, bloqueio de cliente) vão para o log com id e IP, nunca com e-mail.
- **Produção (`APP_ENV=production`, `config/ProductionSetup`):** recusa subir com `basic-security`, `DEMO_DATA=true`, `COOKIE_SECURE=false`, e-mail ligado com `MAIL_HOST=mailpit` ou sem `ADMIN_EMAIL`/`ADMIN_PASSWORD`/`EMAIL_CODE_SECRET`; cria o super administrador inicial e inutiliza a senha de toda conta com o hash da senha de exemplo (V7/demo). Em desenvolvimento não faz nada. BCrypt com custo `BCRYPT_STRENGTH` (12; 4 nos testes). A imagem Docker roda como usuário `app` e o MySQL do compose só escuta em `127.0.0.1`.
- **Endpoint novo, conferir:** regra no `RouteRules` (se for público ou fugir do padrão de área), `@PreAuthorize`, `@Operation(summary)` (e `@Tag` se for controller novo), `OpenApiConfig.isPublic` se for público, chaves no `messages.properties` e testes com `curl` (seção 4).

## 8. Erros e mensagens

- Todo erro sai como lista `[{"code", "userMessage", "developerMessage"}]`, inclusive 401/403 do Spring Security (`ApiAuthErrorHandler`), erros padrão do Spring (convertidos no `ApiExceptionHandler`) e 500 (mensagem genérica + `Código do erro: <uuid>`; exceção e pilha só no log, com o mesmo código).
- O `code` é a chave da mensagem (`auth.email-not-confirmed`, `resource.not-found`...), estável para o frontend; erro de campo do corpo sai com `field.invalid` e de parâmetro da URL com `parameter.invalid`.
- O `developerMessage` nunca traz nome de classe, texto de exceção, SQL, tabela ou constraint: escreva uma frase própria (ex.: "Campo desconhecido: extra").

| Exceção | Status |
|---|---|
| JSON inválido ou campo desconhecido | 400 `message.invalid` |
| `@Valid` no corpo / validação de parâmetro | 400, uma mensagem por campo |
| `ResourceNotFoundException` | 404 `resource.not-found` |
| `DataIntegrityViolationException` | 400 `resource.operation-not-allowed` |
| Tipo errado na URL, `?sort=` inexistente ou com caracteres inválidos, página que estoura o deslocamento (`InvalidDataAccessApiUsageException`) | 400 `parameter.invalid` |
| `BusinessException(key, devMsg[, status])` | 400 (padrão) ou o status informado (409 etc.) |
| `TooManyRequestsException` | 429 + `Retry-After` |
| `AccessDeniedException` (`@PreAuthorize`) | 401 sem login, 403 logado |
| Disputa pelo mesmo registro | 409 `resource.conflict` |
| Chave única violada por requisições simultâneas | 409 com a mensagem da regra (`email.already-in-use`, `review.already-exists`...) |

- Toda resposta de erro sai com `Content-Type: application/json` (fixado no `handleExceptionInternal`), mesmo com `Accept: application/pdf`; sem isso o Spring daria 500 por não achar conversor.
- `src/main/resources/messages.properties` (UTF-8) tem as mensagens de negócio, as de Bean Validation por anotação e os **nomes dos campos** em português. Campo ou regra nova: acrescente o nome do campo e a chave.
- Id que vem no **corpo** e não existe ou é de outro dono (`addressId`, `savedPaymentMethodId`) → **400** com `BusinessException`. O 404 é para o recurso da URL.

## 9. Regras de negócio

- **E-mail** único entre todas as pessoas (409), salvo sem espaços e em minúsculas (`PersonService.normalizeEmail`). A coluna diferencia acento (`utf8mb4_0900_as_ci`, V16): `joao@` e `joão@` são contas diferentes. Trocar o e-mail em `PUT /me` exige `currentPassword` (400 `profile.password-required`/`password.current-invalid`), encerra as sessões e avisa o endereço antigo (`ProfileService`); trocar só o nome não exige a senha.
- **Confirmação do e-mail (`EmailConfirmationService`):** o cadastro envia um código de 6 dígitos (o banco guarda o HMAC-SHA256 com `EMAIL_CODE_SECRET`, obrigatório em produção; 15 min; 5 erros por código, contados mesmo com o 400 graças ao `noRollbackFor`; até 5 códigos por conta por hora no reenvio, que responde 204). Limite por IP (`RequestLimiter`): 10 códigos errados por hora, conferido antes do código (o IP travado não gasta as tentativas da conta), e 3 reenvios por hora → 429 `email-confirmation.too-many-attempts`/`too-many-resends`. `POST /auth/email-confirmation` grava `person.email_confirmed_at`. Administrador é sempre confirmado; redefinir a senha pelo link também confirma; a anonimização apaga os códigos. Produção sem e-mail → cadastro 503 `email-confirmation.unavailable`.
- **Status do cliente:** `ACTIVE`; `INACTIVE` (o próprio cliente desativou com `DELETE /me`: por `ACCOUNT_DELETION_GRACE_DAYS`=30 ainda faz login e pode `POST /me/reactivate`, depois o login é recusado e o `AccountAnonymizationJob` anonimiza); `BLOCKED` (o admin bloqueia, e o cliente não loga; depois de `ACCOUNT_BLOCKED_RETENTION_DAYS`=180 desde o último bloqueio, sem pedido pago ou enviado, também é anonimizada). O admin só aplica `ACTIVE`/`BLOCKED` e não mexe em conta `INACTIVE` (400 `client.deactivated-by-owner`: só o titular reativa). Desativar é recusado com pedido `PAID`/`SHIPPED`; pedidos `AWAITING_PAYMENT` são cancelados. A anonimização apaga também o comentário das avaliações (a nota fica). Nenhum log grava e-mail: use o id da pessoa.
- **Cliente não ativo** (`ClientService.findActive`) não favorita, não mexe no carrinho, não salva forma de pagamento, não compra, não paga e não avalia → 400 `client.inactive` / `client.blocked`.
- **Senhas:** mínimo de 8 caracteres e máximo de 72 **bytes** (`validation/@MaxBytes`, limite do BCrypt; letra acentuada conta 2).
- **Ordenação pública:** as avaliações do catálogo só ordenam por `id`, `rating` e `createdAt` (outros caminhos revelariam dados do comprador pela posição).
- **Produto não ACTIVE** (`ProductService.findAvailable`) não entra no carrinho nem no pedido, mas pode ser favoritado. No catálogo, `INACTIVE` só aparece para o administrador (listagem filtrada pelo `ProductFilter.restrictToVisible`, sem setter para não vir da URL; detalhe → 404); `OUT_OF_STOCK` aparece para todos. Preço com no máximo 8 dígitos inteiros. Ordenar produtos por `categories` → 400.
- **Administradores:** `ACTIVE`/`DISABLED`; `DELETE /administrators/{id}` **desativa** (não exclui) e encerra as sessões; `POST /administrators/{id}/reactivate` reativa. Desativado não faz login nem renova o token, e o access token que sobrou recebe 400 `administrator.disabled` em qualquer ação registrada (`findForAction`). Ninguém se desativa (400) e o último super ativo não perde o papel nem é desativado (400 `administrator.last-super`). Admin novo é comum, salvo `superAdmin: true` (só um super cria). O admin 1 dos dados de exemplo é super (V15).
- **Exclusões:** produto, categoria ou cupom referenciados não são excluídos (400): o certo é mudar o status ou desativar. Endereço usado em pedido só fica `active=false`. Não existe exclusão definitiva de cliente: só a desativação e a anonimização.
- **Categoria:** nome único, sem diferenciar maiúsculas (409). Tipo de veículo e propulsão (o "tipo de tecnologia") são categorias, separadas pelo `group` obrigatório (`VEHICLE_TYPE`/`TECHNOLOGY`; coluna `category_group`, porque `group` é reservada), com `displayOrder` opcional e `specTemplate` (rótulos de costume, `GET /categories/{id}/spec-template`, público). `GET /categories?group=` lista um grupo; `GET /products?categoryId=5&categoryId=2` exige **todas** (um join por id no `ProductRepositoryImpl`).
- **Ficha técnica:** `longDescription` (até 5.000) e `specs` `[{label, value}]` (até 30, `@ElementCollection` com `@OrderColumn`); o `PUT` do produto substitui a lista. Ordenar produtos por `categories`, `images` ou `specs` → 400. Erro de campo dentro de lista (`specs[0].label`) sai com o nome do último trecho (`ApiExceptionHandler.withSimpleFieldName`).
- **Estoque (opcional):** `product.stock_quantity` nulo = sem controle (status manual). Com estoque: o checkout recusa quantidade maior (400 `product.insufficient-stock`); a baixa é no pagamento aprovado (`OrderService.changeStatus` → PAID, `ProductRepository.decreaseStock`, UPDATE condicional) e, se outro pedido levou as unidades, 409 `product.out-of-stock` sem cobrança; zerou → `OUT_OF_STOCK` (histórico sem admin). Cancelar pedido pago/enviado ou aprovar devolução devolve as unidades (e o produto esgotado volta a `ACTIVE`). `Product` usa `@DynamicUpdate` para não sobrescrever o estoque.
- **Carrinho:** criado no primeiro acesso; o mesmo produto soma a quantidade (máximo 99; 201 quando cria o item, 200 quando soma); mostra o preço **atual**.
- **Cupom:** código em maiúsculas e imutável depois de usado; percentual ≤ 100; expiração ≥ início; para valer precisa estar ativo, dentro da validade e com usos sobrando; desconto fixo nunca passa do subtotal; `GET /me/coupons/validate` só simula.
- **Checkout** (`OrderService.checkout`, transacional): cliente ativo + endereço dele; itens do carrinho (todos ou `cartItemIds`, um `Set`) com produtos ACTIVE; `OrderItem` com preço congelado; cupom (+1 uso); `OrderSnapshot` (endereço em texto + total); histórico "Pedido criado"; os itens saem do carrinho. Total zero → já nasce `PAID`.
- **Concorrência:** pagar, confirmar ou cancelar PIX, cancelar pedido e desativar a conta travam o pedido (`OrderRepository.findByIdForUpdate`, `SELECT ... FOR UPDATE`) como **primeira** leitura da transação; a desativação trava antes a conta. O uso do cupom muda só por `CouponRepository.incrementUsage/decrementUsage` (UPDATE condicional; a coluna é `updatable = false` na entidade).
- **Conferência de valores no checkout:** `expectedTotal` opcional (o total que o cliente viu); diferente do calculado → 409 `order.price-changed` (o total novo no `developerMessage`) e nada é gravado. Subtotal acima de 9.999.999.999,99 (teto do `DECIMAL(12,2)`) → 400 `order.total-too-large`. A simulação do cupom aceita no máximo 2 casas decimais.
- **Prazo de pagamento:** `ORDER_PAYMENT_DEADLINE_MINUTES` (60) desde o checkout. Vencido, pagar ou confirmar o PIX → 400 `order.payment-expired`, mesmo antes de o `job/ExpiredOrderJob` (todo minuto, `ORDER_EXPIRATION_CRON`) cancelar o pedido pela rotina de cancelamento (histórico sem admin, "Cancelado: prazo de pagamento vencido"). Sem limite de pedidos pendentes nem de usos de cupom por cliente.
- **Status do pedido:** AWAITING_PAYMENT→PAID|CANCELLED, PAID→SHIPPED|CANCELLED, SHIPPED→DELIVERED|CANCELLED (extravio ou recusa na entrega), DELIVERED→RETURN_REQUESTED, RETURN_REQUESTED→RETURNED|DELIVERED (recusa); RETURNED e CANCELLED são finais. Mesmo status → 400 `status.unchanged`. `PAID` só por pagamento aprovado e `RETURN_REQUESTED` só pelo cliente (o admin recebe 400). O cancelamento devolve o cupom, estorna o pagamento aprovado e recusa o PIX pendente. O cliente só cancela em `AWAITING_PAYMENT`.
- **Devolução:** `POST /me/orders/{id}/return` (`reason`) até 7 dias depois da **primeira** entrega (data do histórico; recusa não reabre o prazo) → 400 `order.return-not-allowed`/`order.return-expired`. Aprovada (`RETURNED`): estorno, o cupom **não** volta.
- **Pagamento simulado:** cartão digitado válido pelo algoritmo de Luhn → APPROVED, inválido → DECLINED (201, a tentativa fica registrada); cartão salvo do dono e do mesmo tipo → APPROVED; PIX → PENDING (só um por pedido): o cliente só cancela (`/me/payments/{id}/cancel`); quem confirma o recebimento é o administrador (`POST /payments/{id}/confirm`, `ROLE_UPDATE_ORDER_STATUS`, fica no histórico). Aprovado leva o pedido a `PAID`.
- **Avaliação:** só de item de pedido DELIVERED do próprio cliente, uma por item (409), nota de 1 a 5. Produto e favoritos trazem `averageRating` e `reviewCount` (`ReviewService.ratingsOf`); item do pedido traz `reviewId`; `GET /me/order-items/reviewable?productId=` lista, numa consulta, os itens que o cliente ainda pode avaliar (mesmas regras do `create`; conta não ativa → lista vazia). Nas rotas públicas (`PublicReviewResponse`) o autor sai como "Ana S." e sem `clientId` (o administrador logado vê o nome completo). A moderação (`DELETE /reviews/{id}` com `reason` obrigatório) é **lógica**: guarda `removed_at`/`removed_by`/`removal_reason`, some da listagem, do detalhe e da média, e o item continua avaliado (nova avaliação → 409; o cliente não edita nem apaga a removida).
- **Relatórios:** a venda conta no dia em que o pedido foi a PAID (pagamento aprovado ou checkout de total zero) e o estorno (pedido pago cancelado ou devolvido) entra **negativo** no dia do estorno, sem mudar o período da venda; tudo vem do `order_status_history` (`SalesReportRepository`). Período padrão do dia 1 do mês até hoje, no máximo 366 dias (400 `report.period-too-long`); por dia (pedidos e total com desconto, líquidos), por produto e por categoria (itens sem desconto; um produto com várias categorias conta em cada uma). `GET /reports/sales/pdf` junta os três num PDF (`SalesReportService.pdf`, modelo `reports/sales.jrxml`, anexo `sales-<from>-<to>.pdf`).
- **Fuso de negócio:** `BUSINESS_ZONE` (`America/Sao_Paulo`, bean `ZoneId` do `BusinessZoneConfig`) define o "dia" de cupons, filtros de pedido e relatórios, qualquer que seja o fuso da JVM; nunca use `LocalDate.now()` nem `ZoneId.systemDefault()`. Os instantes ficam em UTC (`hibernate.jdbc.time_zone=UTC`). O agrupamento por dia é feito em Java porque o container do MySQL não tem as tabelas de fuso (`CONVERT_TZ`) e São Paulo teve horário de verão até 2019.
- **Imagens de produto:** galeria (`product_image`) de até 12 por produto, posições compactas 0..n-1 (a 0 é a capa: `coverImageUrl` no resumo, nos favoritos e no carrinho); enviar, remover e reordenar travam o produto (`ProductRepository.findByIdForUpdate`). Cada uma só WebP (validado pelos bytes `RIFF....WEBP`), até 5 MB inclusive (conferido no `ImageStorageService` → 413 `image.too-large`; o multipart do servidor aceita 6 MB só para a aplicação conseguir responder), salva em `uploads/products/<uuid>.webp`. O banco guarda só a URL e a resposta sai com cache de 30 dias. Os arquivos seguem a transação: a imagem antiga só é apagada depois do commit (`deleteAfterCommit`) e a nova é apagada se a transação falhar (`deleteOnRollback`).
- **Formas de pagamento salvas:** só os dados mascarados (`**** 1234`, `ana***com`); só o apelido é editável.

## 10. Banco e migrations (Flyway)

- V1 schema (inclui `email_confirmation` e `person.email_confirmed_at`) · V2/V3 ajustes de histórico e cupom · V4 seed · V5 nome único de categoria · V6 seed dos demais tipos de veículo · V7 seed (hash das senhas) · V8 tabelas de permissão · V9 seed de permissões · V10 `refresh_token` · V11 ciclo de vida do cliente · V12 status de devolução do pedido · V13 estoque do produto · V14 status e super administrador · V15 seed (admin 1 é super) · V16 e-mail diferenciando acento · V17 moderação lógica de avaliações · V18 `rotated_at` do refresh token · V19 ficha técnica (`long_description`, `product_spec`, `category_spec_template`) · V20 seed das fichas · V21 galeria (`product_image`) · V22 seed das galerias. O grupo e a ordem da categoria estão no V1/V4/V6, e o V1 não tem mais `image_url`. As pessoas dos seeds (V4 e demo) já nascem com `email_confirmed_at`.
- **Migrations aplicadas podem ser editadas** (não há produção): mude a migration original em vez de criar uma corretiva. Depois, recrie o banco local (`docker compose down -v` e subir de novo; o Flyway acusa a soma de verificação diferente) e rode `./mvnw clean` (o `target/` guarda a cópia antiga; ao renomear ou apagar uma migration, ele acusa versão duplicada). A próxima versão nova é a **V23**. Altere a entidade e a migration juntas (`ddl-auto=validate` derruba a API se não baterem).
- **Dados de exemplo ficam em arquivos `V*__*seed_data.sql`, separados da criação de tabelas**: a limpeza do banco depois dos testes reaplica só esses arquivos, em ordem de versão. Dados de demonstração ficam em `db/demo` (não em `db/migration`); o `spring.flyway.ignore-migration-patterns=*:future,repeatable:missing` deixa a API subir com `DEMO_DATA` desligado depois de ligado.
- Tabelas e colunas em inglês snake_case. A tabela de pedido é `orders` (entidade `Orders`); as demais ficam no singular. `Person` usa herança `JOINED`: `Client` e `Administrator` compartilham o id, por isso o primeiro cliente tem id 2. Os históricos têm `changedBy` opcional (vazio em mudança automática ou feita pelo próprio cliente).

## 11. Particularidades do Spring Boot 4 / Spring Security 7 (já resolvidas, não "conserte")

- Jackson 3: pacote `tools.jackson.*`, mas as anotações continuam em `com.fasterxml.jackson.annotation`. `LocalDate` e `Instant` saem em ISO sem dependência extra.
- `ResponseEntityExceptionHandler` recebe `HttpStatusCode`; `PropertyReferenceException` está em `org.springframework.data.core`; `QueryUtils` em `org.springframework.data.jpa.repository.query`; `@RequestParam` com `@Positive` gera `HandlerMethodValidationException` (já tratada).
- O `@Valid` do corpo roda **antes** do `@PreAuthorize`: por isso a checagem de perfil também fica no `RouteRules` e o `config/security/PermissionCheckInterceptor` avalia a expressão do `@PreAuthorize` do endpoint (método ou classe) antes da leitura do corpo (403 antes do 400). Só `hasAuthority(...)` combinados com `and`/`or` são suportados.
- `AuthorizationManager` (Security 7) tem `authorize(...)` como método abstrato; `AuthorizationManagers.allOf/anyOf` combinam regras.
- `DaoAuthenticationProvider` recebe o `UserDetailsService` no construtor. Como existe um bean desse provider, o aviso "UserDetailsService beans will not be used..." no log é esperado.
- O servidor de autorização OAuth antigo do professor não existe mais: o `POST /oauth/token` é escrito à mão (`AuthenticationManager` + `NimbusJwtEncoder`), com dois `JwtDecoder` (o de access é `@Primary`; o `refreshTokenDecoder` é para o cookie).

## 12. Pendências

- Integração com o frontend: o guia está em `docs/11-frontend-integration.md`; a seção 0 lista o que a API mudou e o frontend precisa acompanhar. Os pedidos do frontend ficam em `ace-motors-web/docs/backend-changes/` (01–06 feitos na API em 2026-12-04).
- Auditoria de 2026-12-01: regras R-01 a R-26 e achados S-01 a S-06 corrigidos (resumo em `docs/10-decisions-and-glossary.md`, seção 10.3). Limitações aceitas para uma instância só: limite de login e imagens ficam na memória e no disco da instância; o schema PostgreSQL de teste não acompanha as migrations V12+.
