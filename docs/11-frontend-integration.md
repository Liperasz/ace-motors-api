# 11. Guia de integração do frontend

O que uma aplicação cliente (o frontend Angular `ace-motors-web` ou um app) precisa saber para conversar com a API, além do contrato de cada endpoint. O contrato completo (rotas, corpos, respostas e erros) é gerado pelo próprio código:

- **Swagger UI:** `http://localhost:8080/swagger-ui.html` (dá para testar tudo pelo navegador; o botão *Authorize* faz o login);
- **OpenAPI (JSON):** `http://localhost:8080/v3/api-docs` (serve para gerar os serviços e modelos TypeScript com ferramentas como o `openapi-generator`).

A lista de endpoints com quem pode chamá-los está no [catálogo da API](08-api-reference.md).

## 0. Mudanças que o frontend precisa acompanhar

Mudanças da API (2026-12-01) que **quebram** o que o frontend fazia antes e que o `ace-motors-web` ainda precisa aplicar:

| Antes | Agora |
|---|---|
| Botão "Já paguei" do PIX chamava `POST /me/payments/{id}/confirm` | Essa rota não existe mais (404). Quem confirma o PIX é o administrador: `POST /payments/{id}/confirm`. O cliente vê o PIX `PENDING` até lá e pode cancelá-lo |
| `PUT /me` trocava o e-mail só com `name` e `email` | Para trocar o e-mail é preciso `currentPassword`; a troca encerra todas as sessões (faça logout). Trocar só o nome continua igual |
| `POST /oauth/revoke` sem cabeçalho | O logout também exige `Authorization: Basic base64("angular:<segredo>")` |
| Avaliação pública com `clientId` e nome completo | `GET /reviews/{id}` e `GET /products/{id}/reviews` não têm `clientId` nem `orderItemId`, e `clientName` sai como "Ana S." (o administrador logado vê o nome completo) |
| `DELETE /reviews/{id}` sem corpo | A moderação exige o corpo `{"reason"}` |
| `DELETE /administrators/{id}` excluía | Agora **desativa** (e `POST /administrators/{id}/reactivate` reativa); só o super administrador gerencia administradores |
| `GET /products` trazia produtos `INACTIVE` para todos | Para quem não é administrador, `INACTIVE` não aparece (nem com `status=INACTIVE`) e o detalhe dá 404 |
| Senha de até 100 caracteres | Mínimo de 8 caracteres e máximo de 72 **bytes** (letra acentuada conta 2) |
| Erro com `userMessage` e `developerMessage` | Todo erro também traz `code`, a chave estável da mensagem (ex: `auth.email-not-confirmed`; erro de campo: `field.invalid`) |
| Cliente novo entrava logo depois de `POST /auth/register` | A conta só entra depois de confirmar o e-mail: o cadastro envia um código de 6 dígitos e `POST /auth/email-confirmation` o confirma. Antes disso o login responde `403` `auth.email-not-confirmed`. Veja a seção 7 |
| Testes do frontend não tinham como ler o código do cadastro | Com a API em container, os e-mails vão para o **Mailpit** (`http://localhost:8025`); o teste lê o código pela API HTTP dele. Veja a seção 7, "Testes de ponta a ponta" |
| `POST /auth/email-confirmation` e `.../resend` só respondiam `204`/`400` | Agora também `429` com `Retry-After`: `email-confirmation.too-many-attempts` (10 códigos errados na hora a partir do mesmo IP) e `email-confirmation.too-many-resends` (mais de 3 reenvios na hora). Mostre o `userMessage` e desabilite o botão pelo tempo do `Retry-After` |

Novidades:

- **Prazo de pagamento:** o pedido tem 1 hora para ser pago; depois disso pagar dá `400` e o pedido é cancelado sozinho.
- **Conferência de preço:** `POST /me/orders` aceita `expectedTotal` (o total mostrado na tela); se o preço mudou → `409` e nada é gravado.
- **Devolução:** `POST /me/orders/{id}/return {"reason"}` até 7 dias depois da entrega → `RETURN_REQUESTED`; o administrador aprova (`RETURNED`, com estorno) ou recusa (volta a `DELIVERED`). O admin também pode cancelar um pedido `SHIPPED` (extravio).
- **Estoque opcional:** produto pode ter `stockQuantity`; quantidade acima do estoque → `400`; outro pedido levou a última unidade antes do pagamento → `409`.
- **Limites:** login travado por e-mail com espera crescente (`429` + `Retry-After`, a primeira de 60 s); confirmação do e-mail limitada por IP (códigos errados e reenvios, `429`); simulação de cupom limitada por cliente (`429`).
- **Erros:** `developerMessage` não traz mais detalhes internos; o `500` traz só um código para procurar no log.

### 0.1 Pedidos do frontend atendidos (2026-12-04)

Os pedidos de `ace-motors-web/docs/backend-changes/` (01 a 06) já estão na API. O que **quebra**:

| Antes | Agora |
|---|---|
| Produto com `imageUrl` (uma imagem) | Detalhe com `images: [{id, url, altText, position}]`; resumo (`?summary`), favoritos e carrinho com `coverImageUrl` |
| `POST`/`DELETE /products/{id}/image` | `POST /products/{id}/images` (acrescenta), `DELETE /products/{id}/images/{imageId}` e `PUT /products/{id}/images/order` (ver seção 6) |
| `POST`/`PUT /categories` com `name` e `description` | `group` (`VEHICLE_TYPE` ou `TECHNOLOGY`) é obrigatório; `displayOrder` e `specTemplate` opcionais |

Novidades:

- **Categorias:** `group` e `displayOrder` na resposta; `GET /categories?group=VEHICLE_TYPE&sort=displayOrder`.
- **Filtro combinado:** `GET /products?categoryId=5&categoryId=2` (o produto precisa ter todas).
- **Ficha técnica:** `longDescription` e `specs` no produto; `GET /categories/{id}/spec-template` para o formulário.
- **Linha do tempo do pedido:** `GET /me/orders/{id}/status-history`.
- **Itens avaliáveis:** `GET /me/order-items/reviewable?productId=` (no lugar de abrir cada pedido entregue para achar o que avaliar).
- **Relatório em PDF:** `GET /reports/sales/pdf?from=&to=` (os mesmos `from`/`to` dos relatórios em JSON, não `start`/`end`).
- **CORS:** o JavaScript lê `Retry-After` (contagem regressiva do login travado) e `Content-Disposition` (nome do PDF), além do `Location`.

## 1. Ambiente

| Item | Valor em desenvolvimento |
|---|---|
| URL da API | `http://localhost:8080` (sem prefixo `/api`) |
| Origem liberada no CORS | `http://localhost:4200` (`CORS_ALLOWED_ORIGINS` no `.env` da API; várias separadas por vírgula) |
| Cabeçalhos legíveis pelo JavaScript | `Location`, `Retry-After` e `Content-Disposition` (expostos no CORS) |
| Aplicação OAuth do frontend | `client_id = angular`, segredo = `OAUTH_ANGULAR_SECRET` do `.env` da API |
| Usuários de exemplo | `admin@acemotors.com`, `ana@email.com`, `bruno@email.com` (senha `senha12345`) |
| Tela de redefinição de senha | `<FRONTEND_URL>/reset-password?token=...` (o link do e-mail aponta para ela) |

Todas as datas saem em ISO 8601: instantes em UTC (`2026-11-30T21:58:08.688Z`) e datas de calendário como `2026-12-25`. Valores monetários são números com 2 casas (`890000.00`).

## 2. Login, renovação e logout

A API usa OAuth 2 (*password flow*) com JWT:

- o **access token** (15 minutos) vem no corpo da resposta e vai no cabeçalho `Authorization: Bearer <token>` de cada requisição;
- o **refresh token** (24 horas) vem num **cookie HttpOnly** (`refreshToken`, `Path=/oauth`). O JavaScript não consegue ler esse cookie, e isso é proposital: o navegador o manda sozinho para `/oauth/token` e `/oauth/revoke`.

### 2.1 Login

```http
POST /oauth/token
Authorization: Basic base64("angular:<segredo>")
Content-Type: application/x-www-form-urlencoded

grant_type=password&username=ana@email.com&password=senha12345
```

Resposta `200`:

```json
{ "access_token": "eyJ...", "token_type": "bearer", "expires_in": 900, "scope": "read write" }
```

E o cabeçalho `Set-Cookie: refreshToken=...; Path=/oauth; HttpOnly; SameSite=Strict`.

**Importante:** as chamadas a `/oauth/token` e `/oauth/revoke` precisam de `withCredentials: true`, senão o navegador não grava nem envia o cookie.

```ts
login(email: string, password: string) {
  const body = new HttpParams()
    .set('grant_type', 'password')
    .set('username', email)
    .set('password', password);

  return this.http.post<TokenResponse>(`${api}/oauth/token`, body, {
    headers: { Authorization: 'Basic ' + btoa(`angular:${environment.clientSecret}`) },
    withCredentials: true,
  });
}
```

Guarde o `access_token` **em memória** (um *service*), não no `localStorage`: um script injetado na página não conseguiria lê-lo.

Depois do login, chame `GET /me` para saber quem é o usuário (`userType`: `CLIENT` ou `ADMINISTRATOR`) e qual área mostrar. O token também tem essas informações (`person_id`, `name`, `user_type`, `authorities`), se preferir decodificá-lo.

### 2.2 Renovação (quando o access token vence)

```http
POST /oauth/token
Authorization: Basic base64("angular:<segredo>")
Content-Type: application/x-www-form-urlencoded

grant_type=refresh_token
```

(com `withCredentials: true`; o refresh token vai no cookie). A resposta é igual à do login, com um access token novo e um **cookie novo**: cada refresh token só vale uma vez. Várias abas renovando ao mesmo tempo funcionam (o mesmo token é aceito por até 10 segundos depois de trocado); fora disso, um refresh token já usado faz a API encerrar todas as sessões da pessoa (sinal de cookie roubado).

Também é a forma de "continuar logado" ao recarregar a página: ao abrir o app, tente a renovação; se der `200`, o usuário já está logado.

Um *interceptor* resolve tudo:

1. adiciona `Authorization: Bearer <token>` em toda requisição para a API (menos `/oauth/*`);
2. se a resposta for **401**, tenta **uma** renovação e repete a requisição original;
3. se a renovação falhar (`400`), limpa o estado e manda para a tela de login.

### 2.3 Logout

```http
POST /oauth/revoke      (withCredentials: true)
Authorization: Basic base64("angular:<segredo>")
```

Sempre `204` (ou `401` sem o Basic da aplicação). Revoga o refresh token e apaga o cookie. Descarte o access token da memória.

### 2.4 Quando a sessão termina sozinha

Trocar a senha, trocar o e-mail, redefinir a senha, ser bloqueado ou desativar a conta encerra **todas** as sessões. O access token que estiver em memória ainda funciona por até 15 minutos, mas a renovação seguinte falha: trate como logout.

## 3. Quem pode o quê

| Área | Rotas | Quem |
|---|---|---|
| Pública | `POST /oauth/*`, `POST /auth/register`, `POST /auth/email-confirmation`, `POST /auth/email-confirmation/resend`, `POST /auth/password-recovery`, `POST /auth/password-reset`, `GET /products/**`, `GET /categories/**`, `GET /reviews/{id}`, `GET /uploads/**` | qualquer um |
| Minha conta | `GET`/`PUT /me`, `PUT /me/password` | cliente ou administrador |
| Área do cliente | `/me/...` (endereços, telefones, formas de pagamento, favoritos, carrinho, pedidos, pagamentos, avaliações, cupom) | cliente |
| Administração | `/clients`, `/orders`, `/payments`, `/coupons`, `/administrators`, `/reports`, escrita em `/products` e `/categories`, `DELETE /reviews/{id}` | administrador |
| Gerenciar administradores | `POST`/`PUT`/`DELETE /administrators/**` | só o super administrador (`GET /administrators/{id}` traz `superAdmin` e `status`) |

- O cliente **nunca** manda o próprio id: tudo em `/me/...` usa o usuário do token. Recurso de outro cliente responde `404`.
- **401** = sem login ou token vencido/inválido (tente renovar). **403** = logado, mas sem permissão (não adianta renovar); vem antes de o corpo ser validado.
- A aplicação `mobile` só tem escopo `read`: consegue `GET`, e o resto dá `403`.

## 4. Erros

Todo erro vem como **lista**:

```json
[ { "code": "field.invalid", "userMessage": "Nome é obrigatório(a)", "developerMessage": "Campo inválido: name" } ]
```

- mostre `userMessage` ao usuário (já vem em português); `developerMessage` é para o console;
- para decidir o que fazer, use o `code` (a chave da mensagem, estável: `auth.email-not-confirmed`, `resource.not-found`...), nunca o texto; erro de campo do corpo vem com `field.invalid` e de parâmetro da URL com `parameter.invalid`;
- erro de validação (`400`) traz **um item por campo** inválido;
- `409` = conflito (e-mail já cadastrado, nome de categoria repetido, item já avaliado, preço mudou no checkout, estoque esgotado no pagamento, disputa pelo mesmo registro: tente de novo).

| Status | Quando |
|---|---|
| 400 | JSON inválido, campo inválido, regra de negócio (cupom expirado, cliente inativo, transição de status inválida...) |
| 401 | sem login / token vencido; login com aplicação não autorizada |
| 403 | sem permissão |
| 404 | id inexistente ou recurso de outro cliente |
| 409 | conflito |
| 413 | arquivo de imagem acima de 5 MB |
| 429 | muitas tentativas (login, confirmação do e-mail ou simulação de cupom); o cabeçalho `Retry-After` diz quantos segundos esperar |
| 500 | erro inesperado (mensagem genérica e um código; o detalhe fica só no log da API) |
| 503 | recuperação de senha indisponível (produção sem e-mail configurado) |

## 5. Paginação e filtros

Listas recebem `?page=0&size=20&sort=campo,asc` (pode repetir `sort`) e respondem:

```json
{ "content": [ ... ], "page": { "size": 20, "number": 0, "totalElements": 42, "totalPages": 3 } }
```

Filtros são parâmetros da URL (`GET /products?name=&minPrice=&maxPrice=&categoryId=&status=ACTIVE`). O `categoryId` pode se repetir e o produto precisa ter **todas** as categorias: `?categoryId=5&categoryId=2` = motos elétricas. As categorias têm `group` (`VEHICLE_TYPE` ou `TECHNOLOGY`) e `displayOrder`: `GET /categories?group=VEHICLE_TYPE&sort=displayOrder` monta a faixa de tipos de veículo e `?group=TECHNOLOGY` o filtro de tecnologia. Datas de filtro no formato `yyyy-MM-dd`, no fuso de Brasília. Sem login (ou como cliente), a listagem nunca traz produtos `INACTIVE`; os `OUT_OF_STOCK` aparecem (mostre "Esgotado"). O administrador vê todos.

**Ordem estável:** a ordem de toda lista paginada é total, então você pode buscar `page=0,1,2...` enquanto `page.number + 1 < page.totalPages` sem repetir nem perder itens. Sem `sort`, a lista vem por `id` crescente (pedidos, históricos de status e pagamentos de um pedido: do mais novo para o mais antigo, com `id` decrescente no empate). Com `sort`, a API acrescenta `id` como último critério, na mesma direção do último `sort` (`sort=group,displayOrder` vira `group,displayOrder,id`; `sort=createdAt,desc` vira `createdAt,desc,id,desc`). Não é preciso mandar `id` no `sort`. Em categorias, `sort=group` é aceito (apelido de `categoryGroup`). Históricos de status e pagamentos de um pedido têm ordem fixa (mais novos primeiro) e ignoram o `sort`.

`size` vai até 2000; `page` ou `sort` absurdos dão `400`. As avaliações de um produto só ordenam por `id`, `rating` e `createdAt`.

## 6. Imagens de produto

Cada produto tem uma **galeria** de até 12 imagens; a primeira (posição 0) é a capa.

- **Exibição:** o detalhe (`GET /products/{id}`) traz `images: [{id, url, altText, position}]` em ordem; a listagem resumida (`?summary`), os favoritos e o carrinho trazem só `coverImageUrl` (nulo se o produto ainda não tem imagens; nos dados de exemplo, os produtos 1 a 9 já têm galeria e os 10 a 14 ainda não). Monte `${api}${url}` no `<img>` (ex: `/uploads/products/<uuid>.webp`); é um arquivo estático, público e com cache de 30 dias. Use o `altText` no `alt`.
- **Envio (admin):** `POST /products/{id}/images`, `multipart/form-data`, campo `file` (só **WebP** até 5 MB) e `altText` opcional (até 150) → `201` com a imagem, no fim da galeria. A 13ª → `400`.
- **Remover:** `DELETE /products/{id}/images/{imageId}` → `204`; as posições se fecham.
- **Reordenar:** `PUT /products/{id}/images/order {"imageIds": [..]}` com **todos** os ids, na ordem nova (o primeiro vira a capa) → `204`; lista incompleta ou repetida → `400`.

## 7. Fluxos de tela que dependem de regras da API

### Página do veículo
- O detalhe (`GET /products/{id}`) traz `description` (a frase curta), `longDescription` (o texto editorial, pode ser nulo) e `specs`: `[{label, value}]` já na ordem de exibição (ex.: `Potência` / `2.150 cv`). Cada tipo de veículo tem rótulos diferentes; não fixe colunas.
- Formulário do administrador: `GET /categories/{id}/spec-template` devolve os rótulos de costume do tipo escolhido (`["Potência", "Torque", ...]`) para começar a ficha. O `POST`/`PUT /products` recebe `longDescription` (até 5.000 caracteres) e `specs` (até 30 linhas; rótulo até 60, valor até 100); o `PUT` substitui a ficha inteira. A categoria recebe o modelo em `specTemplate`.

### Cadastro e confirmação do e-mail
1. `POST /auth/register {"name", "email", "password"}` → `201` (a conta existe, mas ainda não entra) e o cliente recebe um **código de 6 dígitos** por e-mail. E-mail já usado → `409`. Em produção sem e-mail configurado → `503` `email-confirmation.unavailable`.
2. Mostre a tela do código (campo de 6 dígitos, `inputmode="numeric"` e `autocomplete="one-time-code"`). Ao enviar: `POST /auth/email-confirmation {"email", "code"}` → `204`.
   - `400` `email-confirmation.invalid-code` = código errado, vencido (**15 minutos**), sem tentativas restantes (**5 erros** invalidam o código) ou e-mail sem cadastro. Mostre a mensagem e ofereça o reenvio.
   - `429` `email-confirmation.too-many-attempts` = muitos códigos errados a partir desta rede (10 por hora). Mostre a mensagem e bloqueie o envio pelo tempo do `Retry-After`.
3. Reenvio: `POST /auth/email-confirmation/resend {"email"}` → `204` (mostre "Enviamos um novo código"). No máximo 5 códigos por conta por hora; os pedidos extras também respondem `204` e não mandam nada. Mais de 3 reenvios na hora a partir da mesma rede → `429` `email-confirmation.too-many-resends` com `Retry-After` (desabilite o botão por esse tempo).
4. Depois do `204` da confirmação, faça o login normalmente (`POST /oauth/token`).
- **Login antes da confirmação:** `POST /oauth/token` com a senha certa responde `403` com `code: "auth.email-not-confirmed"` (a `userMessage` pede para confirmar o e-mail). Leve a pessoa para a tela do código, com o e-mail já preenchido, só quando vier esse `code`. Senha errada continua `400` (`auth.invalid-grant`), como antes.
- Redefinir a senha pelo link do e-mail também confirma o e-mail (quem recebeu o link provou que tem a caixa de entrada).
- Administrador e contas dos dados de exemplo já nascem confirmados.

### Testes de ponta a ponta (ler o código do cadastro)
Com `docker compose --profile full up -d --build` (e sem variáveis `MAIL_*` no `.env` da API), todo e-mail vai para o **Mailpit**, que só o captura: a tela fica em `http://localhost:8025` e a API HTTP dele em `http://localhost:8025/api/v1`. A API da loja não tem rota de teste; o teste lê o e-mail como um cliente leria.

1. Antes da rodada (opcional): `DELETE http://localhost:8025/api/v1/messages` apaga todas as mensagens.
2. Cadastre com um e-mail único por execução (ex: `e2e.<timestamp>@teste.com`) e espere o e-mail chegar: o envio é assíncrono, então repita a busca a cada ~200 ms por alguns segundos.
3. `GET http://localhost:8025/api/v1/search?query=to:"<e-mail>"&limit=1` → `messages[0]` é a mais recente; o campo `Snippet` (começo do texto) já traz o código. Extraia com `/\b(\d{6})\b/`. Se quiser o texto inteiro: `GET /api/v1/message/<ID>` (campo `Text`).
4. `POST /auth/email-confirmation {"email", "code"}` e siga com o login.

O mesmo serve para a recuperação de senha: o link `<FRONTEND_URL>/reset-password?token=...` está no `Text` da mensagem "Redefinição de senha".

Exemplo (Playwright):
```ts
async function confirmationCode(request: APIRequestContext, email: string): Promise<string> {
  const query = encodeURIComponent(`to:"${email}"`);
  for (let i = 0; i < 50; i++) {
    const body = await (await request.get(`http://localhost:8025/api/v1/search?query=${query}&limit=1`)).json();
    const code = body.messages?.[0]?.Snippet?.match(/\b(\d{6})\b/)?.[1];
    if (code) return code;
    await new Promise(r => setTimeout(r, 200));
  }
  throw new Error(`Código de confirmação não chegou para ${email}`);
}
```

Cuidados: os limites por IP valem também nos testes (10 códigos errados e 3 reenvios por hora a partir da mesma máquina, `429`); teste o reenvio com moderação ou reinicie a API entre as rodadas, já que esses limites ficam na memória dela.

### Cadastro e conta
- Senha: mínimo de 8 caracteres e no máximo 72 bytes (o erro vem por campo).
- `PUT /me {"name", "email", "currentPassword"?}`: trocar o e-mail exige `currentPassword` (`400` sem ela ou com ela errada) e encerra as sessões: depois do `200`, faça logout e peça login com o e-mail novo. O e-mail antigo recebe um aviso.
- `joao@` e `joão@` são contas diferentes; maiúsculas não importam.

### Esqueci a senha
1. Tela "Esqueci a senha" → `POST /auth/password-recovery {"email"}` → **sempre `204`** (mostre "Se o e-mail estiver cadastrado, você receberá um link").
2. O e-mail leva para `<FRONTEND_URL>/reset-password?token=...`. A tela lê o `token` da URL e pede a senha nova.
3. `POST /auth/password-reset {"token", "newPassword"}` → `204` → mande para o login. `400` = link inválido, vencido (30 minutos) ou já usado.

### Desativar a conta (cliente)
- `DELETE /me` → `204` (faça logout). `400` se houver pedido pago ou a caminho.
- Durante 30 dias o login continua funcionando: `GET /me` traz `status: "INACTIVE"` e `deactivatedAt`. Mostre um aviso com o botão **Reativar** (`POST /me/reactivate`). Nesse período, compras dão `400`.
- Depois do prazo, o login é recusado ("Conta encerrada").

### Conta bloqueada
- O login responde `400` "Conta bloqueada. Entre em contato com o atendimento".

### Login com senhas erradas
- 5 senhas erradas para o mesmo e-mail → `429` com `Retry-After` (60 s na primeira vez, dobrando a cada novo bloqueio). Mostre quanto tempo falta.

### Carrinho e checkout
- `POST /me/cart/items` responde `201` quando cria o item e `200` quando só soma a quantidade (máximo 99).
- O carrinho mostra o preço **atual**; o pedido congela o preço no checkout.
- `GET /me/coupons/validate?code=&subtotal=` simula o desconto sem usar o cupom (no máximo 20 por minuto; `subtotal` com até 2 casas).
- `POST /me/orders {"addressId", "couponCode"?, "cartItemIds"?, "expectedTotal"?}` → `201` com `Location: /me/orders/{id}`. Mande em `expectedTotal` o total que o cliente confirmou: se o preço mudou, `409` com a mensagem para revisar o carrinho, e nada é gravado.
- Produto com estoque: quantidade acima do estoque → `400`.

### Pagamento (simulado)
- Cartão: número válido (algoritmo de Luhn, ex: `4111 1111 1111 1111`) → `APPROVED` e o pedido vira `PAID`; inválido → `DECLINED` (ainda `201`: a tentativa fica registrada).
- PIX: `PENDING` com um "copia e cola" fictício em `transactionCode`. Não há botão "Já paguei": o pedido fica aguardando até o administrador confirmar o recebimento (`POST /payments/{id}/confirm`, na área administrativa). O cliente pode cancelar o PIX (`POST /me/payments/{id}/cancel`) e pagar de outro jeito.
- Prazo: o pedido tem **1 hora** para ser pago. Depois disso, pagar ou confirmar dá `400` e o pedido é cancelado sozinho (o cupom volta). Mostre o prazo na tela do pedido (`createdAt` + 1 h).
- Outro pedido levou a última unidade antes do pagamento → `409`, nenhuma cobrança.
- Cupom que cobre o valor inteiro: o pedido já nasce `PAID`.

### Devolução e status do pedido
- Status possíveis: `AWAITING_PAYMENT`, `PAID`, `SHIPPED`, `DELIVERED`, `CANCELLED`, `RETURN_REQUESTED`, `RETURNED`.
- Linha do tempo do pedido: `GET /me/orders/{id}/status-history` → `[{previousStatus, newStatus, notes, updateTime}]` em ordem cronológica (a primeira etapa é a criação, com `previousStatus` nulo). Não identifica o administrador; pedido de outro cliente → `404`.
- Cliente: `POST /me/orders/{id}/return {"reason"}` em pedido `DELIVERED`, até 7 dias da entrega → `RETURN_REQUESTED`. Fora disso, `400`.
- Administrador (`PUT /orders/{id}/status`, `notes` obrigatório): `RETURN_REQUESTED` → `RETURNED` (estorno; o cupom não volta) ou → `DELIVERED` (recusa). Também cancela pedido `SHIPPED` (extravio), com estorno. Repetir o status atual → `400`.

### Relatórios (administrador)
- `GET /reports/sales/by-day`, `/by-product` e `/by-category` (JSON) e `GET /reports/sales/pdf` (o mesmo período num PDF formatado: totais, vendas por categoria e por produto), todos com `from`/`to` opcionais (`yyyy-MM-dd`; padrão do dia 1 do mês até hoje; no máximo 366 dias).
- O PDF vem como anexo: baixe com `responseType: 'blob'` e leia o nome do arquivo no `Content-Disposition` (`attachment; filename="sales-<from>-<to>.pdf"`, exposto no CORS). Se der erro, a resposta é JSON (`[{code, userMessage, developerMessage}]`) mesmo assim: converta o blob para texto para mostrar a mensagem.

### Avaliação
- Só para itens de pedido `DELIVERED`, uma por item. Cada item do pedido traz `reviewId` (nulo se ainda não avaliado) para decidir entre "Avaliar" e "Editar".
- Na página do veículo, `GET /me/order-items/reviewable?productId={id}` devolve numa chamada só os itens que o cliente logado ainda pode avaliar (`[{orderItemId, orderId, orderCreatedAt, productId, productName, quantity}]`, mais recentes primeiro): lista vazia = não mostre "Avaliar". Sem `productId`, traz todos os pendentes. Segue as mesmas regras da avaliação (pedido entregue, item sem avaliação, conta ativa).
- No catálogo, o autor aparece como "Ana S." e sem id. Avaliação removida pela moderação some do catálogo e da média; o cliente não consegue avaliar o mesmo item de novo (`409`).
