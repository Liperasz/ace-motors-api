# Auditoria de segurança (OWASP Top 10:2025 + Spring Security)

- **Data:** 2026-11-30 · **Commit:** `cf622f8` (main) · **Modo:** auditoria completa, só estática (leitura do código)
- **Stack:** Java 17, Spring Boot 4.1.1, Spring Security 7.1.1 (resource server JWT HS256), Hibernate 7, MySQL 8.4, Docker
- **Cobertura:** **parcial.** Nada foi executado contra a API ou o banco (pedido do usuário). A3 (CVEs de dependências) não foi verificada: exige consulta à base de vulnerabilidades (ver "Não verificado").
- **Regra de evidência:** só entra como achado o que foi confirmado lendo o código (arquivo:linha citado). Como nada foi executado, a confiança máxima é **média** quando o achado depende do comportamento de uma biblioteca, e esse comportamento foi conferido no bytecode/fonte da versão usada quando possível.
- **Fora do escopo:** tudo que já está nas regras `R-01`–`R-25` de `.claude/audit/regras.md` (ver a seção "Sobreposição com regras.md").

## Resumo

| Gravidade | Qtd | Achados |
|---|---|---|
| Alta | 1 | S-01 |
| Média | 1 | S-02 |
| Baixa | 4 | S-03, S-04, S-05, S-06 |
| Notas de endurecimento (sem gravidade) | 9 | H-01 … H-09 |

---

## Achados confirmados

### S-01 · ALTA · A07:2025 · Conta de administrador com senha pública criada em toda instalação
- **Arquivos:** `src/main/resources/db/migration/V4__seed_data.sql:8`, `src/main/resources/db/migration/V7__password_hash_seed_data.sql:5`, `README.md:161`
- **CWE:** CWE-1392 (credencial padrão) / CWE-798 · **Confiança:** alta
- **Caminho:** o Flyway roda todas as migrations `V*` ao subir a API em qualquer ambiente → V4 cria `admin@acemotors.com` (id 1) com as permissões de administrador (V9) → V7 grava o hash BCrypt de `senha12345` → `POST /oauth/token` (`TokenController.java:74`) aceita esse login.
- **Descrição:** os dados de exemplo não estão só na demonstração (`db/demo`, opcional): ficam nas migrations normais. Um banco de produção novo já nasce com um administrador cuja senha está no README de um repositório **público** (`github.com/Liperasz/ace-motors-api`, visibilidade PUBLIC conferida com `gh repo view`). Nada obriga a trocar a senha no primeiro acesso. Quem tentar esse login ganha a administração inteira: clientes, pedidos, cupons, relatórios e a criação de outros administradores. O mesmo vale para os clientes 2 e 3 (Ana e Bruno), com dados pessoais e endereços.
- **Contraprova:** a única barreira é o `LoginAttemptService`, que só conta senhas **erradas**. Aqui a senha está certa na primeira tentativa.
- **Correção sugerida:** tirar as pessoas dos `V*seed_data.sql` normais e criar o primeiro administrador por variável de ambiente (`ADMIN_EMAIL`/`ADMIN_PASSWORD`, sem valor padrão, recusando a subida se faltar) ou por uma migration só de desenvolvimento/demonstração (`db/demo`). Como V4/V7 já foram aplicadas e não podem ser editadas, a correção é uma **V12** que, fora do modo de demonstração, troca o hash dessas contas ou as desativa, mais um `ApplicationRunner` que recusa subir em produção com `password_hash` igual ao hash conhecido.
- **Como provar a correção:** subir num banco vazio sem `DEMO_DATA` e fazer `POST /oauth/token` com `admin@acemotors.com`/`senha12345` → esperado 400 `auth.invalid-grant`.

### S-02 · MÉDIA · A02:2025 · MySQL exposto em todas as interfaces de rede no compose de entrega
- **Arquivo:** `docker-compose.yml:9-10` (`ports: - "3306:3306"`)
- **CWE:** CWE-668 · **Confiança:** média (o impacto depende da rede da máquina)
- **Descrição:** o mesmo compose serve para o desenvolvimento e para a entrega (`--profile full`). A API em container fala com o banco pela rede interna do Docker (`DB_HOST: mysql`), então a porta publicada não é necessária nesse modo, mas fica aberta em `0.0.0.0:3306`. No Linux o Docker grava as próprias regras de iptables e passa por cima de firewalls como o ufw: numa máquina com IP público, o MySQL (com o usuário `root`) fica acessível pela internet, e a única proteção é a senha do `.env`.
- **Bloqueio:** só se confirma o impacto vendo onde a entrega roda. Teste para o dono: na máquina da entrega, `ss -ltnp | grep 3306` mostrando `0.0.0.0:3306` = exposto; e, de outra máquina, `nc -zv <ip> 3306`.
- **Correção sugerida:** `"127.0.0.1:3306:3306"` (o desenvolvimento local continua funcionando), ou mover o `ports` para um override só de desenvolvimento.

### S-03 · BAIXA · A01:2025 · Ordenação livre na rota pública de avaliações permite extrair e-mails de outros compradores
- **Arquivos:** `controller/ReviewController.java:27-28` → `service/ReviewService.java:48-50` → `repository/ReviewRepository.java:17`; rota pública em `config/security/RouteRules.java:38-39`
- **CWE:** CWE-203 (canal lateral por observação) · **Confiança:** média (traço estático)
- **Descrição:** `GET /products/{id}/reviews` é público e repassa o `Pageable` do cliente direto para uma consulta derivada do Spring Data. O Spring Data aceita caminhos aninhados em `sort` e monta os `JOIN`s sozinho, então `?sort=orderItem.order.client.email` (ou `...client.passwordHash`, `...order.total`, `...order.snapshot...`) ordena as avaliações por dados que a API nunca mostra. Só a ordenação por categoria de produto é bloqueada (`ProductService.java:59`); aqui não há lista de campos permitidos. Um cliente que tenha uma avaliação no mesmo produto usa a própria avaliação como referência: troca o próprio e-mail em `PUT /me` e vê se ele fica antes ou depois da avaliação da vítima, numa busca binária, letra por letra, até descobrir o e-mail completo. O nome da vítima já aparece na resposta, então o atacante sabe de quem é o e-mail.
- **Condições:** o atacante precisa de um pedido entregue do mesmo produto (para ter a própria avaliação) e de várias trocas de e-mail.
- **Contraprova:** `fail-on-unknown-properties` e o `PropertyReferenceException → 400` só recusam caminhos que **não existem**; caminhos válidos por associações passam.
- **Correção sugerida:** lista de campos permitidos para ordenação nas rotas públicas (ex.: `rating`, `createdAt`), recusando o resto com 400 `parameter.invalid`, como já é feito para `categories`. Vale aplicar o mesmo filtro em todo `Pageable` vindo de rota pública.

### S-04 · BAIXA · A10:2025 · Senha com mais de 72 bytes passa na validação e vira erro 500
- **Arquivos:** `dto/client/ClientCreateRequest.java:20`, `dto/me/PasswordChangeRequest.java:14`, `dto/auth/PasswordResetRequest.java:14`, `dto/administrator/AdministratorCreateRequest.java:19` (`@Size(min = 8, max = 100)`) → `service/ClientService.java:87`, `service/PasswordService.java:150`, `service/AdministratorService.java:64` (`passwordEncoder.encode`)
- **CWE:** CWE-1284 / CWE-755 · **Confiança:** alta (conferido no bytecode do `spring-security-crypto-7.1.1`: `BCrypt.hashpw` lança `IllegalArgumentException("password cannot be more than 72 bytes")` na geração do hash)
- **Descrição:** o DTO aceita até 100 **caracteres**, mas o BCrypt aceita no máximo 72 **bytes** (e um caractere acentuado ocupa 2 bytes em UTF-8). Uma senha de 73 a 100 caracteres no cadastro público (`POST /auth/register`), na troca ou na redefinição cai no handler genérico: 500, pilha no log e, pelo S-05, o texto da exceção volta para quem chamou. Quem usa gerenciador de senhas com senhas longas não consegue se cadastrar.
- **Correção sugerida:** validar o tamanho em bytes (validador próprio `@MaxBytes(72)` ou `@Size(max = 72)` mais uma checagem de bytes no service) e devolver 400 com mensagem no `messages.properties`.

### S-05 · BAIXA · A02:2025 / A10:2025 · Respostas de erro devolvem a mensagem interna da exceção e do banco
- **Arquivo:** `exceptionhandler/ApiExceptionHandler.java:152` (500: `ex.toString()`), `:90` (`DataIntegrityViolationException`: causa raiz), `:129` (concorrência: causa raiz)
- **CWE:** CWE-209 · **Confiança:** alta
- **Descrição:** o comentário diz que "a pilha vai só para o log", e de fato a pilha não volta, mas o `developerMessage` leva a classe e a mensagem da exceção. Na violação de integridade sai a mensagem do driver do MySQL, com o nome da tabela, da constraint e o valor duplicado (ex.: `SQLIntegrityConstraintViolationException: Duplicate entry '2-5' for key 'favorite.uk_favorite_client_product'`). Um cliente comum chega nisso com duas requisições simultâneas em rotas com `UNIQUE` (favoritos, itens do carrinho, avaliação, cadastro: `V1__create_initial_schema.sql:17,135,159,260`). Revela o schema e detalhes da implementação; não revela dados de terceiros.
- **Correção sugerida:** no 500 e nos erros de banco, `developerMessage` fixo (ex.: um id de correlação também gravado no log), mantendo o detalhe só no log.

### S-06 · BAIXA · A07:2025 · Renovação simultânea com o mesmo refresh token escapa da detecção de reuso
- **Arquivo:** `security/TokenService.java:139-148`
- **CWE:** CWE-367 (TOCTOU) · **Confiança:** média (traço estático; nenhum `@Version`/`@Lock` no projeto, conferido com grep)
- **Descrição:** a renovação lê o registro (`findByJti`), confere `revokedAt == null` e grava `revokedAt` pelo dirty checking, sem trava e sem `UPDATE ... WHERE revoked_at IS NULL`. Duas requisições ao mesmo tempo com o mesmo cookie passam as duas e cada uma recebe um par novo e válido. Se um atacante copiou o cookie e o usa no mesmo instante que a vítima, os dois ficam com sessões válidas e a detecção de reuso (que derrubaria todas as sessões) não dispara.
- **Correção sugerida:** revogar com `UPDATE refresh_token SET revoked_at = :now WHERE jti = :jti AND revoked_at IS NULL` e tratar 0 linhas afetadas como reuso (ou `@Lock(PESSIMISTIC_WRITE)` no `findByJti`). Ver a sobreposição com R-19 abaixo.

---

## Notas de endurecimento (não são achados: nenhum impacto rastreado)

| Id | Onde | Sugestão |
|---|---|---|
| H-01 | `config/security/BasicSecurityConfig.java:33-34` | O profile `basic-security` não usa o `LoginAttemptService`: cada requisição é uma tentativa de senha sem limite. Se esse profile for usado fora da demonstração, aplicar o mesmo limite ou recusar a subida com `SECURITY_PROFILE=basic-security` em produção. |
| H-02 | `src/main/resources/application.properties:79-80` | Swagger ligado por padrão (`SWAGGER_ENABLED:true`) e `persist-authorization=true` (o token fica no `localStorage` do navegador). Na entrega, padrão `false` ou documentar que precisa desligar. |
| H-03 | `application.properties:48` / `.env.example:56` | `COOKIE_SECURE` padrão `false`. Com HTTPS em produção, o padrão seguro seria `true`, com `false` só no `.env` de desenvolvimento. |
| H-04 | `config/security/PasswordConfig.java:14` | BCrypt com custo padrão 10. O OWASP recomenda pelo menos 12 hoje; medir o tempo do login antes de subir. |
| H-05 | `Dockerfile:15-24` | A imagem final roda como `root` (sem `USER`). Criar um usuário sem privilégio e dar a ele só `/app/uploads`. |
| H-06 | `security/LoginAttemptService.java`, `security/TokenService.java:143-145`, `service/ClientService.java` | Nenhum evento de segurança vai para o log: senha errada, travamento por excesso de tentativas, reuso de refresh token (sinal de cookie roubado), bloqueio de cliente. Sem isso, não há como perceber um ataque. Registrar com id da pessoa e IP, sem e-mail (por causa da R-16). |
| H-07 | `controller/TokenController.java:118-126` | `POST /oauth/revoke` não exige o Basic da aplicação. Com o padrão `SameSite=Strict` não há CSRF; se a entrega usar `COOKIE_SAME_SITE=None` (domínios diferentes), um site de terceiros consegue deslogar o usuário. Exigir o cabeçalho da aplicação (força o preflight do CORS) ou conferir o `Origin`. |
| H-08 | `security/LoginAttemptService.java:51-53` | O mapa em memória só remove entradas vencidas: muitos e-mails diferentes dentro da janela fazem ele crescer sem teto. O custo do BCrypt por tentativa limita isso na prática; um teto fixo (ex.: Caffeine com `maximumSize`, ou descartar as entradas mais antigas) fecha o caso. |
| H-09 | `config/DemoDataConfig.java:20-24` | `DEMO_DATA=true` em produção cria 9 clientes com a senha `senha12345`. Já está avisado no `.env.example:114`; uma trava (recusar `DEMO_DATA=true` com `COOKIE_SECURE=true`, por exemplo) evita o engano. |

---

## Sobreposição com `regras.md` (ignorado aqui, já coberto)

O que a auditoria de segurança encontrou e que **já está** em uma regra de negócio, por isso não foi listado como achado:

| Tema de segurança (OWASP) | Onde no código | Regra que cobre |
|---|---|---|
| Administrador comum cria/edita outros administradores; editar o e-mail de outro administrador e pedir recuperação de senha = tomar a conta dele (A01) | `service/AdministratorService.java:72-81` | **R-02** |
| Administrador excluído/desativado sem encerrar sessões (A07) | `service/AdministratorService.java:86-95` | **R-01** |
| Cliente confirma o próprio PIX, o pedido vai a PAID sem pagamento real (A01/A06) | `service/PaymentService.java:130-139` | **R-04** |
| Corridas em pagamento, cupom e cancelamento (A06) | `service/PaymentService.java:87-89`, `OrderService` | **R-05** |
| Troca de e-mail em `PUT /me` sem senha e sem encerrar sessões (A07) | `controller/MeController.java:59-66` | **R-11** |
| Limite de login por IP+e-mail: contornável trocando de IP e usável para travar a conta de outra pessoa; `X-Forwarded-For` (A07) | `security/LoginAttemptService.java:37-47`, `application.properties:8` | **R-17** |
| Sem limite na validação de cupom (`GET /me/coupons/validate`): adivinhar códigos (A06) | `controller/ClientCouponController.java:29` | **R-17** |
| Link de recuperação de senha no log com e-mail desligado (A09/A04) | `service/MailService.java:45` | **R-18** |
| E-mail das pessoas gravado nos logs (A09) | `service/MailService.java:45,59,61` | **R-16** |
| Cadastro responde 409 para e-mail existente (enumeração, A07) | `service/PersonService` / `POST /auth/register` | **R-15** (aceito) |
| Avaliação pública expõe nome completo e `clientId` (A01, dados pessoais) | `dto/review/ReviewResponse.java:25-27` | **R-13** |
| Access token continua valendo até 15 min depois do bloqueio, da desativação ou da troca de senha (A07) | `config/security/OAuthSecurityConfig.java:86-110` | **R-01** (decisão registrada) |
| Duas abas renovando o token ao mesmo tempo derrubam todas as sessões | `security/TokenService.java:143-145` | **R-19** |
| Relatório sem limite de período (consumo de recurso, A06) | `service/SalesReportService` | **R-22** |
| Produto `INACTIVE` visível no catálogo público (A01) | `controller/ProductController.java:50-74` | **R-20** |

**Sobreposições parciais (atenção na hora de implementar a regra):**
- **S-06 × R-19.** A R-19 vai aceitar de propósito um refresh token reaproveitado em até ~10 s. A corrida do S-06 é um caso desse reaproveitamento, mas sem a regra de tolerância e sem trava. Ao implementar a R-19, faça a revogação atômica (o `UPDATE ... WHERE revoked_at IS NULL` do S-06) e limite a tolerância ao mesmo `client_id`; senão a janela de 10 s vira uma janela para quem roubou o cookie.
- **S-03 × R-13.** A R-13 esconde o nome completo e o `clientId` na **resposta**, mas não fecha o S-03: a ordenação por campos de outras entidades continua revelando dados que a resposta não mostra. Os dois precisam de correção.
- **S-01 × R-25.** A R-25 isola os **testes** do banco de desenvolvimento; não resolve as contas de exemplo nas migrations, que chegam também à produção.

---

## Conferido e sem problema

| Área | O que foi conferido | Resultado |
|---|---|---|
| A01 · autorização por rota | `RouteRules.java:31-61`: rotas públicas explícitas, `anyRequest()` exige login, áreas de admin por perfil, escopo `read`/`write` por método | OK: nega por padrão |
| A01 · autorização por método | Todos os métodos dos controllers que não são públicos têm `@PreAuthorize` (na classe ou no método), conferido no mapa de rotas | OK |
| A01 · IDOR | Todos os services da área `/me` filtram pelo id do token (`findByIdAndClientId`, `findByIdAndPersonId`, `...OrderClientId`), inclusive os ids que vêm no corpo (`addressId` em `OrderService.java:109`, `savedPaymentMethodId` em `PaymentService.java:98-99`) | OK |
| A01 · identidade | O id da pessoa vem só do token (`CurrentUser.java:12-27`); nenhum DTO recebe `clientId` | OK |
| A01 · CORS | Lista fixa de origens com credenciais (`CorsConfig.java:22-40`), sem `*` | OK |
| A02 · cabeçalhos | Padrões do Spring Security ativos (nosniff, `X-Frame-Options: DENY`, `Cache-Control: no-store`); nenhum `headers().disable()` | OK (ver H-02/H-03) |
| A02 · actuator/devtools | Sem actuator; devtools `runtime` + `optional` (`pom.xml:74-76`), fora do jar empacotado | OK |
| A04 · segredos | Nenhum segredo nos arquivos versionados (grep de padrões de chaves); `.env` nunca entrou no histórico do git (conferido com `git log --all`); `.env` no `.gitignore` e no `.dockerignore` | OK |
| A04 · JWT | Algoritmo fixo HS256 no decoder (`OAuthSecurityConfig.java:99`), segredo de no mínimo 32 bytes (`:58`), expiração sem tolerância, emissor e `token_use` conferidos; access e refresh não trocam de papel | OK |
| A04 · senhas e tokens | BCrypt; token de recuperação de 32 bytes de `SecureRandom`, só o SHA-256 no banco, uso único, 30 min (`PasswordService.java:113-121`); segredo da aplicação comparado em tempo constante (`TokenController.java:174`) | OK |
| A04 · dados de cartão | O número do cartão digitado não é gravado (`Payment` não tem o campo); o salvo só mascarado (`SavedPaymentMethod.maskedData`) | OK |
| A05 · SQL | Só Criteria API e JPQL com parâmetros; os `LIKE` montam o padrão como valor ligado, não como SQL (`*RepositoryImpl`) | OK |
| A05 · HTML no e-mail | Nome e link escapados com `HtmlUtils.htmlEscape` (`MailService.java:82-83`) | OK |
| A05/A06 · upload | Só admin; WebP conferido pelos bytes; nome gerado por UUID; pasta fixa; 5 MB; servido como `image/webp` com nosniff (`ImageStorageService.java`, `application.properties:34-35`) | OK |
| A06 · mass assignment | DTOs em `record` + `fail-on-unknown-properties=true` | OK |
| A07 · login | Timing igual para e-mail inexistente (proteção do `DaoAuthenticationProvider`); bloqueio/encerramento revelados só depois da senha certa (`AuthenticationConfig.java:23-32`) | OK |
| A07 · recuperação | Link montado com `FRONTEND_URL` da configuração, não com o `Host` da requisição (sem envenenamento do link); limite por conta; resposta sempre 204 | OK |
| A07 · refresh token | Cookie `HttpOnly`, `Path=/oauth`, `SameSite=Strict` por padrão; rotação a cada uso; troca de senha e bloqueio revogam tudo | OK (ver S-06) |
| A07 · CSRF | API sem sessão (`STATELESS`), token no cabeçalho; `/oauth/token` exige o Basic da aplicação (força preflight) | OK (ver H-07) |
| A08 · desserialização | Jackson sem tipagem polimórfica padrão; nenhuma desserialização nativa do Java | OK |

## Não verificado (cobertura parcial)

- **A03 · CVEs das dependências:** não rodei o OWASP Dependency-Check (baixa a base do NVD; não mexe no banco do projeto, mas ficou fora do pedido "só relatório"). Para fazer: `./mvnw org.owasp:dependency-check-maven:check` e abrir `target/dependency-check-report.html`. Até lá, A03 não pode ser considerada limpa.
- **Cabeçalhos realmente servidos:** conferidos só pela configuração. Com a API no ar: `curl -sI http://localhost:8080/products | grep -iE 'x-frame|x-content-type|cache-control|strict-transport'`.
- **Nenhum teste dinâmico** (curl) foi feito, porque subir a API grava no banco (o Flyway e a tarefa de anonimização rodam ao iniciar). Os achados S-03, S-04 e S-06 têm o teste de prova descrito em cada um e podem ser confirmados com a API no ar quando você liberar.

## Ordem sugerida de correção

1. **Agora:** S-01 (V12 + criação do administrador por variável de ambiente).
2. **Antes da entrega:** S-02 (uma linha no compose), H-02 e H-03 (padrões de produção).
3. **Em seguida:** S-04 e S-05 (juntos: são o mesmo caminho de erro), S-03 (lista de campos de ordenação).
4. **Junto com a R-19:** S-06.
5. **Quando der:** H-04 a H-09; rodar o Dependency-Check (A03).
