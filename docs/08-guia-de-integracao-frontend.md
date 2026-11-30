# Ace Motors — Guia de integração do frontend (Angular)

> **Escopo deste documento:** o que o frontend (`ace-motors-web`) precisa saber para conversar com a API além do contrato de cada endpoint. O contrato completo (rotas, corpos, respostas e erros) é gerado pelo próprio código e fica em:
>
> - **Swagger UI:** `http://localhost:8080/swagger-ui.html` (dá para testar tudo pelo navegador; botão *Authorize* faz o login);
> - **OpenAPI (JSON):** `http://localhost:8080/v3/api-docs` (serve para gerar os serviços e modelos TypeScript com ferramentas como `openapi-generator`).

## 1. Ambiente

| Item | Valor em desenvolvimento |
|---|---|
| URL da API | `http://localhost:8080` (sem prefixo `/api`) |
| Origem liberada no CORS | `http://localhost:4200` (`CORS_ALLOWED_ORIGINS` no `.env` da API; várias separadas por vírgula) |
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

(com `withCredentials: true`; o refresh token vai no cookie). A resposta é igual à do login, com um access token novo e um **cookie novo**: cada refresh token só vale uma vez. Se um refresh token já usado for reaproveitado, a API encerra todas as sessões da pessoa (sinal de cookie roubado).

Também é a forma de "continuar logado" ao recarregar a página: ao abrir o app, tente a renovação; se der `200`, o usuário já está logado.

Um *interceptor* resolve tudo:

1. adiciona `Authorization: Bearer <token>` em toda requisição para a API (menos `/oauth/*`);
2. se a resposta for **401**, tenta **uma** renovação e repete a requisição original;
3. se a renovação falhar (`400`), limpa o estado e manda para a tela de login.

### 2.3 Logout

```http
POST /oauth/revoke      (withCredentials: true)
```

Sempre `204`. Revoga o refresh token e apaga o cookie. Descarte o access token da memória.

### 2.4 Quando a sessão termina sozinha

Trocar a senha, redefinir a senha, ser bloqueado ou desativar a conta encerra **todas** as sessões. O access token que estiver em memória ainda funciona por até 15 minutos, mas a renovação seguinte falha: trate como logout.

## 3. Quem pode o quê

| Área | Rotas | Quem |
|---|---|---|
| Pública | `POST /oauth/*`, `POST /auth/register`, `POST /auth/password-recovery`, `POST /auth/password-reset`, `GET /products/**`, `GET /categories/**`, `GET /reviews/{id}`, `GET /uploads/**` | qualquer um |
| Minha conta | `GET`/`PUT /me`, `PUT /me/password` | cliente ou administrador |
| Área do cliente | `/me/...` (endereços, telefones, formas de pagamento, favoritos, carrinho, pedidos, pagamentos, avaliações, cupom) | cliente |
| Administração | `/clients`, `/orders`, `/payments`, `/coupons`, `/administrators`, `/reports`, escrita em `/products` e `/categories`, `DELETE /reviews/{id}` | administrador |

- O cliente **nunca** manda o próprio id: tudo em `/me/...` usa o usuário do token. Recurso de outro cliente responde `404`.
- **401** = sem login ou token vencido/inválido (tente renovar). **403** = logado, mas sem permissão (não adianta renovar).
- A aplicação `mobile` só tem escopo `read`: consegue `GET`, e o resto dá `403`.

## 4. Erros

Todo erro vem como **lista**:

```json
[ { "userMessage": "Nome é obrigatório(a)", "developerMessage": "Field error in object ..." } ]
```

- mostre `userMessage` ao usuário (já vem em português); `developerMessage` é para o console;
- erro de validação (`400`) traz **um item por campo** inválido;
- `409` = conflito (e-mail já cadastrado, nome de categoria repetido, item já avaliado, disputa pelo mesmo registro: tente de novo).

| Status | Quando |
|---|---|
| 400 | JSON inválido, campo inválido, regra de negócio (cupom expirado, cliente inativo, transição de status inválida...) |
| 401 | sem login / token vencido; login com aplicação não autorizada |
| 403 | sem permissão |
| 404 | id inexistente ou recurso de outro cliente |
| 409 | conflito |
| 413 | arquivo de imagem acima de 5 MB |
| 500 | erro inesperado (mensagem genérica; detalhe só no log da API) |

## 5. Paginação e filtros

Listas recebem `?page=0&size=20&sort=campo,asc` (pode repetir `sort`) e respondem:

```json
{ "content": [ ... ], "page": { "size": 20, "number": 0, "totalElements": 42, "totalPages": 3 } }
```

Filtros são parâmetros da URL (`GET /products?name=&minPrice=&maxPrice=&categoryId=&status=ACTIVE`). Datas de filtro no formato `yyyy-MM-dd`. A vitrine deve pedir `status=ACTIVE`: sem o filtro, a listagem também traz produtos esgotados e inativos (útil para a área do administrador).

## 6. Imagens de produto

- **Envio (admin):** `POST /products/{id}/image`, `multipart/form-data`, campo `file`, só **WebP** até 5 MB. `DELETE /products/{id}/image` remove.
- **Exibição:** o produto traz `imageUrl` (ex: `/uploads/products/<uuid>.webp`); monte `${api}${imageUrl}` no `<img>`. É um arquivo estático e público.

## 7. Fluxos de tela que dependem de regras da API

### Cadastro e conta
- `POST /auth/register` → `201`; depois faça o login normalmente.
- Senha: mínimo de 8 caracteres.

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

### Carrinho e checkout
- `POST /me/cart/items` responde `201` quando cria o item e `200` quando só soma a quantidade (máximo 99).
- O carrinho mostra o preço **atual**; o pedido congela o preço no checkout.
- `GET /me/coupons/validate?code=&subtotal=` simula o desconto sem usar o cupom.
- `POST /me/orders {"addressId", "couponCode"?, "cartItemIds"?}` → `201` com `Location: /me/orders/{id}`.

### Pagamento (simulado)
- Cartão: número válido (algoritmo de Luhn, ex: `4111 1111 1111 1111`) → `APPROVED` e o pedido vira `PAID`; inválido → `DECLINED` (ainda `201`: a tentativa fica registrada).
- PIX: `PENDING` com um "copia e cola" fictício em `transactionCode`; o botão "Já paguei" chama `POST /me/payments/{id}/confirm`.
- Cupom que cobre o valor inteiro: o pedido já nasce `PAID`.

### Avaliação
- Só para itens de pedido `DELIVERED`, uma por item. Cada item do pedido traz `reviewId` (nulo se ainda não avaliado) para decidir entre "Avaliar" e "Editar".
