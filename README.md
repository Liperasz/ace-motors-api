# Ace Motors API

API REST do **Ace Motors**, o e-commerce da Ace, uma marca fictícia de veículos de luxo: carros, motos, patinetes e bicicletas elétricas, helicópteros, jatos executivos e embarcações. Este repositório é o backend: cadastro e login de clientes, catálogo, carrinho, checkout com cupons, pagamento simulado (cartão e PIX), avaliações, área administrativa e relatórios de vendas. O frontend em Angular (`ace-motors-web`) fica em um repositório separado e consome esta API.

O **documento de análise** (requisitos, regras de negócio, casos de uso, modelagem, arquitetura, segurança e testes) está em [`docs/`](docs/README.md).


## Sumário

1. [Tecnologias](#tecnologias)
2. [Funcionalidades](#funcionalidades)
3. [Segurança](#segurança)
4. [Como rodar](#como-rodar)
5. [Banco de dados](#banco-de-dados)
6. [Configuração do `.env`](#configuração-do-env)
7. [E-mails: Mailpit e Gmail](#e-mails-mailpit-e-gmail)
8. [Usuários e dados de exemplo](#usuários-e-dados-de-exemplo)
9. [Documentação da API](#documentação-da-api)
10. [Testes](#testes)
11. [Integração com o frontend](#integração-com-o-frontend)
12. [Estrutura do projeto](#estrutura-do-projeto)
13. [Publicação em produção](#publicação-em-produção)

## Tecnologias

| Camada | Tecnologia |
|---|---|
| Linguagem | Java 17 |
| Framework | Spring Boot 4.1 (Spring Framework 7, Spring Security 7, Hibernate 7, Jackson 3) |
| Segurança | Spring Security, OAuth 2 (password flow), JWT HS256 (Nimbus), BCrypt |
| Banco | MySQL 8.4, migrations com Flyway |
| Documentação | OpenAPI 3 + Swagger UI (springdoc) |
| Relatórios | JSON e PDF (JasperReports) |
| E-mail | Spring Mail (SMTP, ex: Gmail) |
| Build e execução | Maven Wrapper, Docker e Docker Compose |
| Testes | JUnit 5, Testcontainers (MySQL 8.4 descartável), coleção do Postman executada pelo Newman |

## Funcionalidades

- **Catálogo público:** produtos e categorias com busca, filtros (nome, faixa de preço, categoria/tecnologia, status), paginação, ordenação, imagens WebP e média das avaliações.
- **Conta do cliente:** cadastro, login, perfil, troca e recuperação de senha por e-mail, endereços, telefones, formas de pagamento salvas (só mascaradas), favoritos, desativação da conta com prazo para reativar.
- **Compra:** carrinho com preço atual, cupons (percentual ou valor fixo, com validade e limite de usos), checkout com preço congelado e cópia do endereço de entrega, histórico e cancelamento de pedidos.
- **Pagamento simulado (não há banco nem operadora de verdade):** cartão salvo do cliente é aprovado; cartão digitado é aprovado só se o número passar no algoritmo de Luhn; PIX gera um "copia e cola" fictício e fica pendente até o administrador confirmar o recebimento. Estorno no cancelamento e na devolução. O pedido tem 1 hora para ser pago.
- **Pós-venda:** devolução em até 7 dias depois da entrega (aprovada ou recusada pelo administrador) e cancelamento de pedido extraviado, com estorno; estoque opcional por produto.
- **Avaliações:** só de itens comprados e entregues, uma por item, nota de 1 a 5. No catálogo o autor aparece abreviado (ex: "Ana S."); a moderação guarda quem removeu e por quê.
- **Administração:** produtos (status, histórico e imagem), categorias, cupons, clientes (consulta e bloqueio), pedidos (fluxo de status com histórico), pagamentos, administradores, moderação de avaliações e relatórios de vendas por dia, produto e categoria.

## Segurança

### Método de autenticação

A autenticação padrão é **OAuth 2 com token JWT** (profile `oauth-security`):

1. **Login:** `POST /oauth/token` com o Basic da aplicação que pede o token (`Authorization: Basic base64(angular:<OAUTH_ANGULAR_SECRET>)`) e o formulário `grant_type=password&username=<e-mail>&password=<senha>`. A resposta traz o `access_token` (JWT assinado com HS256, válido por 15 minutos).
2. **Demais requisições:** cabeçalho `Authorization: Bearer <access_token>`.
3. **Renovação:** `POST /oauth/token` com `grant_type=refresh_token`; o refresh token vai sozinho no cookie HttpOnly `refreshToken`.
4. **Logout:** `POST /oauth/revoke`.

```bash
curl -u "angular:<OAUTH_ANGULAR_SECRET>" -d grant_type=password \
     -d username=ana@email.com -d password=senha12345 http://localhost:8080/oauth/token
curl -H "Authorization: Bearer <access_token>" http://localhost:8080/me
```

Também existe o profile `basic-security` (**HTTP Basic**: e-mail e senha do usuário em toda requisição, sem token), com as mesmas regras de acesso. Para usá-lo, coloque `SECURITY_PROFILE=basic-security` no `.env` e chame, por exemplo, `curl -u ana@email.com:senha12345 http://localhost:8080/me`. Ele serve para desenvolvimento e é recusado com `APP_ENV=production`.

### Medidas de segurança

O projeto aplica as medidas usadas em sistemas reais:

| Medida | Como funciona |
|---|---|
| Senhas com BCrypt | Nenhuma senha é guardada ou devolvida em texto. |
| Login OAuth 2 + JWT | `POST /oauth/token` devolve um access token assinado (15 min); a aplicação que pede o token também se identifica (`angular` lê e altera, `mobile` só lê). |
| Refresh token em cookie HttpOnly | O token de renovação (24 h) não fica ao alcance do JavaScript da página, é trocado a cada uso (rotação atômica no banco) e registrado. Reaproveitar um token já usado encerra todas as sessões da pessoa (sinal de roubo); só um token trocado há até 10 s é aceito de novo (várias abas renovando juntas). |
| Logout de verdade | `POST /oauth/revoke` (com o Basic da aplicação) revoga a sessão no banco, não só apaga o cookie. |
| Permissões por perfil e por ação | 23 permissões no banco (ex: `ROLE_REGISTER_PRODUCT`), conferidas por URL e pela expressão do `@PreAuthorize` antes de o corpo ser lido (quem não tem a permissão recebe 403, nunca os erros do corpo). Só o super administrador gerencia administradores. |
| Dados de cada cliente isolados | A área do cliente fica em `/me/...` e usa o usuário do token. Pedido, pagamento ou avaliação de outro cliente respondem como inexistentes (404). |
| Proteção contra força bruta | Cinco senhas erradas para o mesmo e-mail, de qualquer IP, travam o login por 1 minuto, e a espera dobra a cada novo bloqueio até 15 minutos; um IP que erra senhas em muitas contas é travado (429 + `Retry-After`). A confirmação do e-mail limita por IP os códigos errados e os reenvios, e a simulação de cupom também tem limite. |
| Recuperação de senha segura | A resposta é sempre a mesma (não revela quem tem conta); o link é de uso único, vale 30 minutos e o banco guarda só o hash do token; no máximo 5 links por conta por hora. |
| Sessões encerradas nos momentos certos | Troca de senha, redefinição, bloqueio e desativação da conta encerram todas as sessões abertas. |
| Status da conta sem vazamento | Conta bloqueada ou encerrada só é revelada depois que a senha confere. |
| LGPD | O cliente desativa a conta e tem 30 dias para voltar atrás; depois disso uma tarefa agendada troca os dados pessoais por dados anônimos, mantendo pedidos e relatórios. |
| CORS restrito | Só as origens configuradas chamam a API pelo navegador, com credenciais (cookie) liberadas apenas para elas. |
| Erros padronizados | Todo erro sai como `[{"code", "userMessage", "developerMessage"}]`, sem nome de classe, SQL ou pilha; o erro inesperado leva só um código, que também está no log. |
| Concorrência | Pagar, cancelar e confirmar o mesmo pedido ao mesmo tempo acontecem um depois do outro (trava no pedido); o uso do cupom e a baixa do estoque são conferidos no próprio `UPDATE`. |
| Produção protegida | Com `APP_ENV=production` a API não sobe com configuração insegura, cria o super administrador por variável e inutiliza a senha pública dos dados de exemplo. |
| Uploads validados | Imagens só em WebP (conferido pelos bytes do arquivo, não pela extensão), até 5 MB, com nome aleatório; o arquivo antigo só é apagado depois que o banco confirma a troca. |

O cadastro (`POST /auth/register`) responde 409 para um e-mail já usado: a API aceita revelar que o e-mail tem conta, em troca de uma mensagem clara para quem se cadastra (o login e a recuperação de senha não revelam). Depois da anonimização, o endereço de entrega em texto continua no pedido, por obrigação fiscal.

## Como rodar

### Pré-requisitos

- **Docker** com Docker Compose (para o MySQL e, se quiser, para a API);
- **Java 17** (JDK), só se for rodar a API fora do Docker. O Maven não precisa ser instalado: o projeto usa o Maven Wrapper (`./mvnw`).

### 1. Configurar o ambiente

```bash
cp .env.example .env
```

Abra o `.env` e preencha pelo menos os itens marcados com `[OBRIGATÓRIO]`. Para gerar os segredos:

```bash
openssl rand -base64 48   # JWT_SECRET
openssl rand -base64 48   # EMAIL_CODE_SECRET (obrigatório em produção)
openssl rand -base64 24   # OAUTH_ANGULAR_SECRET (rode de novo para o OAUTH_MOBILE_SECRET)
```

A explicação de cada variável está no próprio `.env.example` e na [seção abaixo](#configuração-do-env).

### 2a. Desenvolvimento: MySQL no Docker e API na máquina

```bash
docker compose up -d          # sobe o MySQL (porta 3306) e o Mailpit (e-mails, porta 8025)
./mvnw spring-boot:run        # sobe a API em http://localhost:8080
```

Na primeira execução o Flyway cria as tabelas e os dados de exemplo (veja [Banco de dados](#banco-de-dados)).

### 2b. Tudo em containers (servidor)

```bash
docker compose --profile full up -d --build
```

Sobe o MySQL, o Mailpit e a API (`http://localhost:8080`). Sem variáveis `MAIL_*` no `.env`, os e-mails da API (código do cadastro, recuperação de senha) ficam no Mailpit, em `http://localhost:8025`. As imagens enviadas ficam em um volume do Docker. Para parar: `docker compose --profile full down` (acrescente `-v` para apagar também o banco e as imagens).

### 3. Conferir

- `http://localhost:8080/swagger-ui.html`: documentação interativa;
- `http://localhost:8080/products`: catálogo público, sem login.

## Banco de dados

O banco é um **MySQL 8.4**. Quem cria as tabelas é a própria API, pelo **Flyway**: não é preciso rodar nenhum script à mão.

### Configurar

1. No `.env`, defina `DB_NAME`, `DB_USER`, `DB_PASSWORD` e `DB_ROOT_PASSWORD` (ver [Configuração do `.env`](#configuração-do-env)).
2. `docker compose up -d` sobe o MySQL (serviço `mysql`) e cria o banco e o usuário com esses valores. Os dados ficam no volume `mysql_data`, e a porta 3306 só aceita conexões desta máquina (`127.0.0.1`).
3. Ao subir, a API aplica as migrations que faltam, em ordem de versão, e registra cada uma na tabela `flyway_schema_history`. Depois o Hibernate só confere se as entidades batem com as tabelas (`ddl-auto=validate`); ele nunca altera o schema.

### Migrations

Ficam em `src/main/resources/db/migration/`. As de criação e alteração de tabelas são separadas das de dados de exemplo (`V*__*seed_data.sql`):

| Versão | O quê |
|---|---|
| V1 | Schema inicial: pessoas (cliente e administrador), endereços, telefones, categorias (com o grupo: tipo de veículo ou tecnologia), produtos, carrinho, favoritos, cupons, pedidos, pagamentos, avaliações e históricos |
| V2, V3 | Ajustes nos históricos de status e nas datas do cupom |
| V4, V6, V7 | Dados de exemplo: usuários, categorias, produtos e cupons |
| V5 | Nome de categoria único |
| V8, V9 | Tabelas de permissões e as 23 permissões de administrador e de cliente |
| V10, V18 | Refresh tokens e a rotação deles |
| V11 | Ciclo de vida da conta do cliente (desativação, bloqueio e anonimização) |
| V12 | Status de devolução do pedido |
| V13 | Estoque opcional do produto |
| V14, V15 | Status do administrador e super administrador |
| V16 | E-mail diferenciando acento |
| V17 | Moderação de avaliações |
| V19, V20 | Ficha técnica (especificações e descrição longa) dos produtos e modelo de especificações das categorias |
| V21 | Galeria de imagens do produto |
| V22 | Dados de exemplo: galerias dos produtos 1 a 9 (arquivos em `src/main/resources/seed/products/`, copiados para a pasta de uploads na subida) |

Os dados de demonstração (`DEMO_DATA=true`) ficam à parte, em `src/main/resources/db/demo/` (ver [Dados de demonstração](#dados-de-demonstração)).

### Acessar pelo terminal

```bash
docker compose exec mysql sh -c 'mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"'
```

Um cliente gráfico (DBeaver, MySQL Workbench, o banco de dados do IntelliJ) conecta em `127.0.0.1:3306` com o `DB_USER` e o `DB_PASSWORD` do `.env`.

### Recriar do zero

```bash
docker compose down -v    # apaga o container e o volume com os dados
docker compose up -d      # banco vazio; a API recria tudo na próxima subida
```

### Sem Docker (MySQL instalado na máquina)

Crie o banco e o usuário como root e aponte o `.env` para ele (`DB_HOST=localhost`, `DB_PORT=3306`):

```sql
CREATE DATABASE ace_motors CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'ace'@'localhost' IDENTIFIED BY '<senha>';
GRANT ALL PRIVILEGES ON ace_motors.* TO 'ace'@'localhost';
```

Use o mesmo nome, usuário e senha em `DB_NAME`, `DB_USER` e `DB_PASSWORD`. A API cria as tabelas na primeira subida, como no Docker.

## Configuração do `.env`

| Variável | Obrigatória | Padrão | Para que serve |
|---|---|---|---|
| `DB_HOST`, `DB_PORT` | | `localhost`, `3306` | Onde está o MySQL (no container da API o compose usa `mysql`). |
| `DB_NAME`, `DB_USER` | ✅ | | Banco e usuário da aplicação (o compose cria os dois). |
| `DB_PASSWORD`, `DB_ROOT_PASSWORD` | ✅ | | Senhas do usuário da aplicação e do root do MySQL. |
| `JWT_SECRET` | ✅ | | Segredo que assina os tokens (mínimo 32 caracteres; a API não sobe com menos). |
| `EMAIL_CODE_SECRET` | em produção | | Segredo do HMAC dos códigos de confirmação do e-mail guardados no banco (mínimo 32 caracteres). Vazio em desenvolvimento usa um valor fixo. |
| `JWT_EXPIRATION_MINUTES` | | `15` | Validade do access token. |
| `JWT_REFRESH_EXPIRATION_HOURS` | | `24` | Validade do refresh token (cookie). |
| `OAUTH_ANGULAR_SECRET`, `OAUTH_MOBILE_SECRET` | ✅ | | Segredos das aplicações que pedem token (`angular` lê e altera; `mobile` só lê). |
| `APP_ENV` | | `development` | `production` liga as conferências de produção (ver "Publicação em produção"). |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | em produção | | Super administrador criado na primeira subida em produção (senha de 12 caracteres a 72 bytes). |
| `SECURITY_PROFILE` | | `oauth-security` | `oauth-security` (token) ou `basic-security` (e-mail e senha em toda requisição, HTTP Basic; recusado em produção). |
| `BCRYPT_STRENGTH` | | `12` | Custo do hash das senhas (cada +1 dobra o tempo). |
| `COOKIE_SECURE` | | `false` | `true` em produção com HTTPS (obrigatório com `APP_ENV=production`). |
| `COOKIE_SAME_SITE` | | `Strict` | `None` se frontend e API ficarem em domínios diferentes (exige `COOKIE_SECURE=true`). |
| `CORS_ALLOWED_ORIGINS` | | `http://localhost:4200` | Endereços do frontend, separados por vírgula. |
| `FORWARD_HEADERS_STRATEGY` | | `none` | `native` atrás de proxy reverso, para usar o IP real do cliente. |
| `FRONTEND_URL` | | `http://localhost:4200` | Base do link do e-mail de recuperação (`/reset-password?token=...`). |
| `MAIL_ENABLED` | | `false` (API em container: `true`) | `false`: o código e o link só aparecem no log. `true`: envia pelo SMTP abaixo. |
| `MAIL_HOST`, `MAIL_PORT` | | `smtp.gmail.com`, `587` (API em container: `mailpit`, `1025`) | Servidor SMTP. `mailpit` é recusado em produção. |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | com SMTP de verdade | (API em container: `nao-responda@acemotors.com`) | Conta (também o remetente) e senha de app do e-mail da loja. |
| `MAIL_SMTP_AUTH`, `MAIL_STARTTLS` | | `true`, `true` (API em container: `false`, `false`) | Login e TLS no SMTP. Com Gmail na API em container, coloque os dois como `true` no `.env`. |
| `MAIL_FROM_NAME` | | `Ace Motors` | Nome do remetente. |
| `PASSWORD_RECOVERY_EXPIRATION_MINUTES` | | `30` | Validade do link de recuperação. |
| `PASSWORD_RECOVERY_MAX_PER_HOUR` | | `5` | Links por conta a cada hora. |
| `LOGIN_MAX_FAILURES`, `LOGIN_LOCK_MINUTES` | | `5`, `15` | Senhas erradas para o mesmo e-mail antes de travar o login; a espera começa em 1 min, dobra a cada bloqueio e vai até `LOGIN_LOCK_MINUTES`. |
| `LOGIN_IP_MAX_ACCOUNTS` | | `20` | E-mails diferentes com senha errada a partir do mesmo IP antes de travar o IP. |
| `COUPON_VALIDATION_MAX_PER_MINUTE` | | `20` | Simulações de cupom por cliente por minuto. |
| `ACCOUNT_DELETION_GRACE_DAYS` | | `30` | Prazo para reativar a conta desativada. |
| `ACCOUNT_BLOCKED_RETENTION_DAYS` | | `180` | Prazo, desde o último bloqueio, para a conta bloqueada também ser anonimizada (salvo pedido pago ou enviado). |
| `ACCOUNT_ANONYMIZATION_CRON` | | `0 0 3 * * *` | Quando roda a anonimização das contas vencidas (todo dia às 3h). |
| `ORDER_PAYMENT_DEADLINE_MINUTES` | | `60` | Prazo para pagar um pedido, contado do checkout. Depois dele o pagamento é recusado. |
| `ORDER_EXPIRATION_CRON` | | `0 * * * * *` | Quando roda o cancelamento dos pedidos com o prazo vencido (todo minuto). |
| `DEMO_DATA` | | `false` | `true` carrega os dados de demonstração (ver abaixo). |
| `SWAGGER_ENABLED` | | `true` | Liga/desliga a documentação interativa. |
| `UPLOAD_DIR` | | `uploads` | Pasta das imagens enviadas. |
| `SHOW_SQL` | | `false` | Mostra o SQL no log. |
| `TZ` | | `America/Sao_Paulo` | Fuso do container da API (só os logs; o dia de negócio vem de `BUSINESS_ZONE`). |
| `BUSINESS_ZONE` | | `America/Sao_Paulo` | Fuso do "dia" de negócio: validade dos cupons, filtros de pedido por data e relatórios. |
| `PUBLIC_API_URL` | no servidor | | Endereço público da API, gravado no frontend no build (`docker-compose.server.yml`). |
| `WEB_DIR` | | `../ace-motors-web` | Pasta do repositório do frontend usada pelo `docker-compose.server.yml`. |

## E-mails: Mailpit e Gmail

A API manda três e-mails: o **código de confirmação** do cadastro, o **link de recuperação de senha** e o aviso de troca de e-mail. Há três modos:

- **Simulado** (`MAIL_ENABLED=false`, padrão da API rodando na máquina): nada é enviado; o código e o link aparecem no log da API (`[E-mail simulado] ...`).
- **Mailpit** (padrão da API em container): a API envia por SMTP para o [Mailpit](https://mailpit.axllent.org/) do `docker-compose.yml`, um capturador que guarda as mensagens e não as entrega a ninguém. Elas aparecem em `http://localhost:8025`, com o banner e o HTML do jeito que o cliente veria. Para a API na máquina usar o Mailpit, veja o bloco comentado no `.env.example` (`MAIL_HOST=localhost`, porta `1025`).
- **Envio de verdade** (Gmail ou outro SMTP; obrigatório em produção, que recusa `MAIL_HOST=mailpit`).

**Testes automáticos do frontend (e2e):** o código do cadastro é lido pela API HTTP do Mailpit, sem nenhum endpoint especial na API da loja:

```bash
# última mensagem enviada para o e-mail cadastrado (o "Snippet", começo do texto, já traz o código)
curl -s 'http://localhost:8025/api/v1/search?query=to:"cliente@teste.com"&limit=1' | jq -r '.messages[0].Snippet'
# o texto completo da mensagem, pelo ID: GET http://localhost:8025/api/v1/message/<ID> (campo Text)
# apagar todas as mensagens antes de uma rodada: curl -X DELETE http://localhost:8025/api/v1/messages
```

O código são os 6 dígitos do texto (`/\b\d{6}\b/`). Detalhes no `docs/11-frontend-integration.md`, seção 7.

### Gmail

Para enviar e-mails de verdade com uma conta Gmail da loja:

1. Entre na conta Google da loja, abra **Segurança** e ative a **Verificação em duas etapas**.
2. Abra <https://myaccount.google.com/apppasswords>, crie uma senha de app (ex: "Ace Motors API") e copie as 16 letras, sem os espaços.
3. No `.env`:

   ```properties
   MAIL_ENABLED=true
   MAIL_HOST=smtp.gmail.com
   MAIL_PORT=587
   MAIL_USERNAME=email.da.loja@gmail.com
   MAIL_PASSWORD=abcdabcdabcdabcd
   MAIL_SMTP_AUTH=true
   MAIL_STARTTLS=true
   FRONTEND_URL=http://localhost:4200
   ```

4. Reinicie a API e peça a recuperação (`POST /auth/password-recovery`). O cliente recebe um e-mail com o botão **Redefinir senha**, que leva para `<FRONTEND_URL>/reset-password?token=...`.

A senha normal da conta não funciona: o Gmail só aceita envio por SMTP com senha de app. O envio é feito em segundo plano, então a resposta da API não espera o servidor de e-mail.

## Usuários e dados de exemplo

| Perfil | E-mail | Senha |
|---|---|---|
| Administrador | `admin@acemotors.com` | `senha12345` |
| Cliente | `ana@email.com` | `senha12345` |
| Cliente | `bruno@email.com` | `senha12345` |

Essas contas existem só para desenvolvimento e demonstração: com `APP_ENV=production`, a senha delas é inutilizada na subida.

O banco também nasce com 9 categorias (6 tipos de veículo e 3 de propulsão), 14 produtos (um esgotado e um inativo) e os cupons `ACE10` (10%), `MENOS5000` (R$ 5.000) e `BLACK2025` (expirado). Para testar o pagamento com cartão, use um número válido pelo algoritmo de Luhn, como `4111 1111 1111 1111`.

### Dados de demonstração

Para ver o sistema funcionando com tudo preenchido, coloque `DEMO_DATA=true` no `.env` antes de subir a API. Ela carrega:

- mais 9 clientes (senha `senha12345`, ex: `carlos.mendes@email.com`), incluindo uma conta **bloqueada** (`beatriz.santos@email.com`) e uma **anonimizada** (LGPD);
- mais 4 produtos e 3 cupons (`BEMVINDO`, `VIP20` e um desativado);
- cerca de **40 pedidos dos últimos 4 meses** em todos os status (aguardando pagamento, pago, enviado, entregue e cancelado), com pagamentos por cartão e PIX (aprovados, recusados e estornados), históricos de status e **avaliações**;
- endereços, telefones, cartões salvos e favoritos.

As datas são relativas ao dia em que o banco é criado, então os **relatórios do mês** sempre aparecem preenchidos. A cliente **Ana** também ganha histórico de compras, favoritos e um pedido aguardando a confirmação do PIX, e é a melhor conta para demonstrar a área do cliente.

Os dados de demonstração ficam separados das migrations (`src/main/resources/db/demo`) e nunca entram num banco com `DEMO_DATA=false`. As imagens dos produtos são enviadas pelo administrador, uma galeria por produto (`POST /products/{id}/images`, também pelo Swagger).

## Documentação da API

A documentação é gerada pelo próprio código e fica sempre igual ao que a API faz:

| Endereço | O quê |
|---|---|
| `/swagger-ui.html` | Swagger UI: todos os endpoints agrupados por área, com parâmetros, corpo, respostas e erros, e testáveis pelo navegador. O botão **Authorize** faz o login (fluxo `oauth2`: e-mail, senha, client_id `angular` e o segredo do `.env`). |
| `/v3/api-docs` | Contrato OpenAPI 3 em JSON (dá para gerar os serviços e modelos TypeScript do frontend). |

Resumo das áreas:

| Área | Rotas |
|---|---|
| Pública | `POST /oauth/token`, `POST /oauth/revoke`, `POST /auth/register`, `POST /auth/password-recovery`, `POST /auth/password-reset`, `GET /products/**`, `GET /categories/**`, `GET /reviews/{id}` |
| Minha conta | `GET`/`PUT /me`, `PUT /me/password` |
| Cliente | `/me/addresses`, `/me/phones`, `/me/payment-methods`, `/me/favorites`, `/me/cart`, `/me/orders`, `/me/payments`, `/me/reviews`, `/me/coupons/validate` |
| Administrador | `/products` e `/categories` (escrita), `/clients`, `/orders`, `/payments`, `/coupons`, `/administrators`, `/reports/sales/*`, `DELETE /reviews/{id}` |

## Testes

### Suíte automatizada

```bash
./mvnw clean test
```

São cerca de 1600 testes de integração (uns 5 minutos). Cada um sobe a API numa porta aleatória contra um MySQL 8.4 descartável (Testcontainers), cria os próprios dados e confere as regras de negócio, a matriz de acesso de todos os endpoints, concorrência, vazamento de dados e limites. Só precisam do Docker: não usam o banco do compose nem o `.env`.

### Coleção do Postman

A pasta `postman/` tem a coleção de testes de **todos os endpoints** (175 requisições em 15 pastas, da autenticação aos relatórios). Cada requisição confere o status HTTP e, quando faz sentido, o corpo da resposta, no caminho normal e nos erros (validação, regra de negócio, 401, 403, 404).

| Arquivo | O quê |
|---|---|
| `ace-motors-api.postman_collection.json` | A coleção |
| `ace-motors-api.postman_environment.json` | Ambiente: `baseUrl` e os segredos das aplicações (vazios no arquivo) |
| `run-newman.sh` | Roda a coleção pela linha de comando |
| `sample-product.webp` | Imagem usada no teste de upload |

**Pela linha de comando**, com a API rodando em `localhost:8080`:

```bash
postman/run-newman.sh
```

O script roda o [Newman](https://github.com/postmanlabs/newman) (executor de coleções do Postman) dentro de um container Docker, então não é preciso instalar o Node nem o Newman. Os segredos `OAUTH_ANGULAR_SECRET` e `OAUTH_MOBILE_SECRET` são lidos do `.env`. Opções extras vão direto para o Newman (ex: `--folder "06 - Pedidos e pagamentos (cliente)"`). Antes de rodar, o script cria no MySQL do compose duas contas de cliente **já com o e-mail confirmado** (o código do cadastro vai por e-mail e o Newman não o lê) e passa os e-mails e ids para a coleção.

**No Postman:** importe os dois arquivos JSON, preencha `angularSecret` e `mobileSecret` no ambiente, rode `postman/run-newman.sh --accounts` (só cria as duas contas confirmadas e mostra os valores) e copie `loginEmail`, `loginId`, `login2Email` e `login2Id` para o ambiente. Depois rode a coleção inteira pelo *Runner*. As pastas rodam em sequência: os ids criados (cliente, produto, pedido) passam de uma requisição para a outra por variáveis da coleção. A coleção cria os próprios dados, com um sufixo único por execução, então pode ser rodada várias vezes no mesmo banco.

## Integração com o frontend

O guia completo, com os fluxos de cada tela, está em [`docs/11-frontend-integration.md`](docs/11-frontend-integration.md). Resumo:

- **Login:** `POST /oauth/token` com `Authorization: Basic base64(angular:<segredo>)` e o formulário `grant_type=password&username=<e-mail>&password=<senha>`. A resposta traz o `access_token` (guarde em memória, não no `localStorage`) e grava o refresh token em um cookie HttpOnly.
- **Demais requisições:** cabeçalho `Authorization: Bearer <access_token>`. Depois do login, `GET /me` diz quem é o usuário (`userType`: `CLIENT` ou `ADMINISTRATOR`).
- **Renovação:** ao receber 401, `POST /oauth/token` com `grant_type=refresh_token` (o cookie vai sozinho) e repita a requisição. Se a renovação falhar, volte para o login.
- **Cookies:** as chamadas a `/oauth/token` e `/oauth/revoke` precisam de `withCredentials: true`.
- **Logout:** `POST /oauth/revoke`.
- **Erros:** sempre uma lista `[{"code", "userMessage", "developerMessage"}]`; mostre o `userMessage`. 401 = sem login ou token vencido; 403 = sem permissão; 429 = muitas tentativas (veja o `Retry-After`).
- **Paginação:** `?page=0&size=20&sort=campo,asc`; sem `sort` a ordem é por `id` (ou a mais nova primeiro, em pedidos e históricos) e com `sort` o `id` entra como último desempate, para páginas nunca repetirem nem pularem itens; a resposta traz `content` e `page` (`size`, `number`, `totalElements`, `totalPages`).
- **Imagens:** o produto traz a galeria em `images` e a listagem só a capa em `coverImageUrl` (ex: `/uploads/products/<uuid>.webp`); o envio é `multipart/form-data`, campo `file`, só WebP.
- **Recuperação de senha:** o e-mail leva para `<FRONTEND_URL>/reset-password?token=...`; essa tela envia `POST /auth/password-reset` com o token e a senha nova.

## Estrutura do projeto

```
src/main/java/io/github/liperasz/acemotors/
├── config/              Web (uploads e cache), OpenAPI, tarefas agendadas e assíncronas
│   └── security/        Basic e OAuth, regras por URL, CORS, autenticação e senhas
├── controller/          endpoints REST (área pública, /me do cliente e administração)
├── dto/                 objetos de entrada e saída (records), um pacote por recurso
├── entity/              entidades JPA
├── enums/               status e tipos
├── event/               evento que monta o cabeçalho Location
├── exceptionhandler/    tradução de exceções para o formato de erro da API
├── job/                 tarefas agendadas (anonimização de contas e pedidos com prazo vencido)
├── repository/          Spring Data JPA, filtros com Criteria API e relatórios
├── security/            usuário logado, tokens, cookie, sessões e limite de tentativas
├── service/             regras de negócio
└── util/                validação e máscara de cartão e PIX
src/main/resources/
├── db/migration/        migrations do Flyway (V1 a V22)
├── seed/products/       imagens dos dados de exemplo (copiadas para a pasta de uploads)
├── db/demo/             dados de demonstração (só com DEMO_DATA=true)
├── application.properties
└── messages.properties  mensagens de erro em português
src/test/                testes automatizados (JUnit + Testcontainers)
postman/                 coleção de testes dos endpoints (Postman/Newman)
docs/                    documento de análise (requisitos, modelagem, arquitetura, segurança, testes)
```

## Publicação em produção

Com `APP_ENV=production`, a API confere a configuração ao subir e **não sobe** se algo estiver inseguro:
`SECURITY_PROFILE=basic-security`, `DEMO_DATA=true`, `COOKIE_SECURE=false`, `ADMIN_EMAIL`/`ADMIN_PASSWORD` ou `EMAIL_CODE_SECRET` ausentes, ou o e-mail apontando para o Mailpit. Na primeira subida, ela cria o super administrador com esses dados e inutiliza a senha das contas de exemplo, que é pública. Antes de publicar:

- [ ] `APP_ENV=production`, `ADMIN_EMAIL` e `ADMIN_PASSWORD` (de 12 caracteres a 72 bytes);
- [ ] gerar segredos novos (`JWT_SECRET`, `EMAIL_CODE_SECRET`, `OAUTH_*_SECRET`, senhas do banco);
- [ ] servir por **HTTPS** com um proxy reverso (Nginx) que **sobrescreve** o `X-Forwarded-For`, e usar `COOKIE_SECURE=true` e `FORWARD_HEADERS_STRATEGY=native` (sem isso, o limite de tentativas por IP não enxerga o IP real);
- [ ] colocar o domínio do frontend em `CORS_ALLOWED_ORIGINS` e em `FRONTEND_URL`;
- [ ] `COOKIE_SAME_SITE=None` se o frontend e a API ficarem em domínios diferentes;
- [ ] configurar o e-mail (`MAIL_ENABLED=true` e um SMTP de verdade com todas as variáveis `MAIL_*`): em produção, sem e-mail, o cadastro e a recuperação de senha respondem 503; o Mailpit do compose não é usado (não publique a porta 8025);
- [ ] `SWAGGER_ENABLED=false`, salvo se a documentação puder ficar pública;
- [ ] o MySQL do `docker-compose.yml` só escuta em `127.0.0.1`; não publique a porta 3306;
- [ ] uma instância só da API: o limite de tentativas e as imagens ficam na memória e no disco dela.

### Servidor com o frontend (`docker-compose.server.yml`)

Sobe MySQL, API e frontend, todos com `restart: unless-stopped` (voltam sozinhos depois de uma queda ou de reiniciar a máquina), sem o Mailpit e com as portas só na própria máquina: API em `127.0.0.1:8080` e frontend em `127.0.0.1:8081`. Os dois repositórios ficam lado a lado (`ace-motors/` e `ace-motors-web/`, ou `WEB_DIR`), e o `.env` segue a lista acima, mais o `PUBLIC_API_URL` (endereço público da API, gravado no JavaScript do frontend no build).

```bash
docker compose -f docker-compose.server.yml up -d --build
```

O HTTPS vem de um proxy na frente. Com o **Tailscale Funnel** (sem domínio nem porta aberta no roteador), o frontend fica na porta 443 e a API na 8443 do mesmo endereço `*.ts.net`, o que mantém o cookie do refresh token no mesmo site (`COOKIE_SAME_SITE=Strict`). Atrás do Funnel use `FORWARD_HEADERS_STRATEGY=framework`: o Funnel não manda `X-Forwarded-Port`, e com `native` o Tomcat tomaria a API como porta 443, a mesma origem do frontend, e não responderia ao CORS; o `framework` lê a porta do `X-Forwarded-Host`. O `X-Forwarded-For` é seguro nos dois, porque o Funnel o sobrescreve com o IP do visitante:

```bash
tailscale funnel --bg --https=443  http://127.0.0.1:8081
tailscale funnel --bg --https=8443 http://127.0.0.1:8080
```

A configuração do Funnel fica gravada e volta depois de reiniciar. Para atualizar, faça `git pull` nos dois repositórios e rode o mesmo `up -d --build`: o banco e as imagens ficam nos volumes.
