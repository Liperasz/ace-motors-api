# 8. Catálogo da API

O contrato completo (corpos, respostas, parâmetros e exemplos) é gerado pelo próprio código: **Swagger UI** em `/swagger-ui.html` e **OpenAPI 3** em `/v3/api-docs`. Este capítulo resume as convenções e lista todos os endpoints com quem pode chamá-los. Para o passo a passo de quem consome a API, veja o [guia de integração](11-frontend-integration.md).

## 8.1 Convenções

| Item | Convenção |
|---|---|
| Endereço base | `http://localhost:8080` em desenvolvimento, sem prefixo `/api`. |
| Formato | JSON em UTF-8; o login usa `application/x-www-form-urlencoded` e o envio de imagem `multipart/form-data`. |
| URLs | Em inglês, no plural, em kebab-case (`/payment-methods`). A área do cliente fica em `/me/...`; a administração, nas rotas sem `/me`. |
| Datas | ISO 8601: instantes em UTC (`2026-11-30T21:58:08.688Z`) e datas de calendário como `2026-12-25`. Filtros de data em `yyyy-MM-dd`, no fuso da loja. |
| Valores | Números com 2 casas decimais (`890000.00`). |
| Criação | `201 Created` com o recurso no corpo e o cabeçalho `Location`. Checkout, pagamento e avaliação apontam para onde o recurso é lido (`/me/orders/{id}`, `/me/payments/{id}`, `/reviews/{id}`). |
| Exclusão | `204 No Content`. |
| Mudança de status | `PUT /{recurso}/{id}/status` com `status` e `notes`; grava o histórico com o administrador do token. |
| Paginação | `?page=0&size=20&sort=campo,asc` (pode repetir `sort`). **Ordem estável:** sem `sort` a lista vem por `id` crescente (pedidos: mais novos primeiro; históricos de status e pagamentos de um pedido: mais novos primeiro); com `sort`, a API acrescenta `id` como último critério, na direção do último `sort` informado, então percorrer `page=0,1,2...` nunca repete nem pula um item. Históricos de status e pagamentos de um pedido têm ordem fixa e ignoram o `sort`. Resposta: `{"content": [...], "page": {"size", "number", "totalElements", "totalPages"}}`. |
| Filtros | Parâmetros da URL, específicos de cada listagem (ex.: `GET /products?name=&minPrice=&maxPrice=&categoryId=&status=`; `categoryId` pode se repetir e o produto precisa ter todas). |

### Erros

Todo erro, inclusive 401, 403 e 500, sai como **lista**:

```json
[ { "code": "field.invalid", "userMessage": "Nome é obrigatório(a)", "developerMessage": "Campo inválido: name" } ]
```

O `code` é a chave estável da mensagem (ex: `auth.email-not-confirmed`), para o cliente decidir sem depender do texto; erro de campo do corpo sai com `field.invalid` e de parâmetro da URL com `parameter.invalid`. O `userMessage` vem em português, pronto para a tela; o `developerMessage` ajuda quem integra, sem nunca trazer nome de classe, SQL ou detalhes internos.

| Status | Quando |
|---|---|
| 400 | JSON inválido ou com campo desconhecido; validação (um item por campo); regra de negócio; parâmetro da URL ou ordenação inválidos; id inválido enviado no corpo. |
| 401 | Sem login, token vencido ou inválido. |
| 403 | Logado, mas sem permissão (vem antes da validação do corpo); aplicação `mobile` tentando escrever. |
| 404 | Recurso inexistente ou de outro cliente; URL inexistente. |
| 405 | Método HTTP não suportado na URL. |
| 409 | Conflito: e-mail já usado, nome de categoria repetido, item já avaliado, preço mudou no checkout, estoque esgotado no pagamento, disputa pelo mesmo registro. |
| 413 | Imagem acima de 5 MB. |
| 415 | Tipo de conteúdo não suportado. |
| 429 | Muitas tentativas (login, código de confirmação errado ou reenvio por IP, simulação de cupom); o cabeçalho `Retry-After` diz quantos segundos esperar. |
| 500 | Erro inesperado: mensagem genérica com um código, que também aparece no log. |
| 503 | Recuperação de senha indisponível (produção sem e-mail configurado). |

## 8.2 Endpoints

**Quem:** *Público* (sem login), *Logado* (cliente ou administrador), *Cliente*, *Administrador* ou *Super administrador*. **Permissão:** a permissão do banco exigida pelo `@PreAuthorize` ([capítulo 7](07-security.md#permissões)). O login e o logout são públicos quanto ao usuário, mas exigem o Basic da aplicação (`angular` ou `mobile`).

### Autenticação e cadastro

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `POST` | `/auth/email-confirmation` | Confirmar o e-mail do cadastro com o código de 6 dígitos (204; código errado → 400; IP com 10 erros na hora → 429) | Público | — |
| `POST` | `/auth/email-confirmation/resend` | Reenviar o código de confirmação (204; IP com mais de 3 pedidos na hora → 429) | Público | — |
| `POST` | `/auth/password-recovery` | Pedir o link de recuperação de senha (sempre 204) | Público | — |
| `POST` | `/auth/password-reset` | Definir senha nova com o token do link | Público | — |
| `POST` | `/auth/register` | Cadastrar cliente (201; envia o código de confirmação por e-mail, e a conta só entra depois dele) | Público | — |
| `POST` | `/oauth/revoke` | Logout: revoga o refresh token e apaga o cookie | Público | — |
| `POST` | `/oauth/token` | Login (grant_type=password) ou renovação (grant_type=refresh_token) | Público | — |

### Minha conta (cliente ou administrador)

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/me` | Quem está logado | Logado | — |
| `PUT` | `/me` | Atualizar nome e e-mail (o e-mail exige a senha atual) | Logado | — |
| `DELETE` | `/me` | Desativar a minha conta (cliente) | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `PUT` | `/me/password` | Trocar a senha (encerra as sessões) | Logado | — |

### Catálogo e avaliações

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/categories` | Listar categorias (todas ou de um grupo: `?group=VEHICLE_TYPE`) | Público | — |
| `POST` | `/categories` | Cadastrar categoria | Administrador | `ROLE_REGISTER_CATEGORY` |
| `GET` | `/categories/{id}` | Buscar categoria | Público | — |
| `GET` | `/categories/{id}/spec-template` | Modelo de especificações da categoria | Público | — |
| `PUT` | `/categories/{id}` | Atualizar categoria | Administrador | `ROLE_REGISTER_CATEGORY` |
| `DELETE` | `/categories/{id}` | Excluir categoria | Administrador | `ROLE_REMOVE_CATEGORY` |
| `GET` | `/products` | Listar produtos com filtros (`?summary` para o formato resumido) | Público | — |
| `POST` | `/products` | Cadastrar produto | Administrador | `ROLE_REGISTER_PRODUCT` |
| `GET` | `/products/{id}` | Buscar produto | Público | — |
| `PUT` | `/products/{id}` | Atualizar produto | Administrador | `ROLE_REGISTER_PRODUCT` |
| `DELETE` | `/products/{id}` | Excluir produto | Administrador | `ROLE_REMOVE_PRODUCT` |
| `POST` | `/products/{id}/images` | Acrescentar imagem à galeria (WebP) | Administrador | `ROLE_REGISTER_PRODUCT` |
| `PUT` | `/products/{id}/images/order` | Reordenar a galeria | Administrador | `ROLE_REGISTER_PRODUCT` |
| `DELETE` | `/products/{id}/images/{imageId}` | Remover imagem da galeria | Administrador | `ROLE_REGISTER_PRODUCT` |
| `PUT` | `/products/{id}/status` | Mudar o status do produto | Administrador | `ROLE_REGISTER_PRODUCT` |
| `GET` | `/products/{id}/status-history` | Histórico de status do produto | Administrador | `ROLE_REGISTER_PRODUCT` |
| `GET` | `/products/{productId}/reviews` | Avaliações de um produto, com a média | Público | — |
| `GET` | `/reviews/{id}` | Buscar avaliação | Público | — |
| `DELETE` | `/reviews/{id}` | Moderação: remover avaliação (motivo obrigatório) | Administrador | `ROLE_MODERATE_REVIEW` |

### Área do cliente: dados da conta

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/me/addresses` | Listar meus endereços ativos | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `POST` | `/me/addresses` | Cadastrar endereço | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `GET` | `/me/addresses/{id}` | Buscar um endereço meu | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `PUT` | `/me/addresses/{id}` | Atualizar endereço | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `DELETE` | `/me/addresses/{id}` | Excluir endereço (usado em pedido: só desativa) | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `GET` | `/me/payment-methods` | Listar minhas formas de pagamento | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `POST` | `/me/payment-methods` | Salvar cartão ou chave PIX | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `GET` | `/me/payment-methods/{id}` | Buscar uma forma de pagamento | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `PUT` | `/me/payment-methods/{id}` | Trocar o apelido | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `DELETE` | `/me/payment-methods/{id}` | Excluir forma de pagamento | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `GET` | `/me/phones` | Listar meus telefones | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `POST` | `/me/phones` | Cadastrar telefone | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `GET` | `/me/phones/{id}` | Buscar um telefone meu | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `PUT` | `/me/phones/{id}` | Atualizar telefone | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `DELETE` | `/me/phones/{id}` | Excluir telefone | Cliente | `ROLE_MANAGE_ACCOUNT` |
| `POST` | `/me/reactivate` | Reativar a conta dentro do prazo (cliente) | Cliente | `ROLE_MANAGE_ACCOUNT` |

### Área do cliente: favoritos, carrinho e cupom

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/me/cart` | Ver o carrinho com o total | Cliente | `ROLE_MANAGE_CART` |
| `DELETE` | `/me/cart` | Esvaziar o carrinho | Cliente | `ROLE_MANAGE_CART` |
| `POST` | `/me/cart/items` | Adicionar produto (201 cria, 200 soma a quantidade) | Cliente | `ROLE_MANAGE_CART` |
| `PUT` | `/me/cart/items/{itemId}` | Mudar a quantidade de um item | Cliente | `ROLE_MANAGE_CART` |
| `DELETE` | `/me/cart/items/{itemId}` | Remover item | Cliente | `ROLE_MANAGE_CART` |
| `GET` | `/me/coupons/validate` | Simular o desconto de um cupom | Cliente | `ROLE_PLACE_ORDER` |
| `GET` | `/me/favorites` | Listar meus favoritos | Cliente | `ROLE_MANAGE_FAVORITES` |
| `POST` | `/me/favorites` | Favoritar produto | Cliente | `ROLE_MANAGE_FAVORITES` |
| `GET` | `/me/favorites/{id}` | Buscar um favorito | Cliente | `ROLE_MANAGE_FAVORITES` |
| `DELETE` | `/me/favorites/{id}` | Remover dos favoritos | Cliente | `ROLE_MANAGE_FAVORITES` |

### Área do cliente: pedidos, pagamentos e avaliações

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/me/order-items/reviewable` | Itens que eu ainda posso avaliar (`?productId=` opcional) | Cliente | `ROLE_REVIEW_PRODUCT` |
| `POST` | `/me/order-items/{orderItemId}/review` | Avaliar item de pedido entregue | Cliente | `ROLE_REVIEW_PRODUCT` |
| `GET` | `/me/orders` | Histórico dos meus pedidos | Cliente | `ROLE_PLACE_ORDER` |
| `POST` | `/me/orders` | Finalizar a compra (carrinho inteiro ou itens escolhidos) | Cliente | `ROLE_PLACE_ORDER` |
| `GET` | `/me/orders/{orderId}` | Detalhe de um pedido meu | Cliente | `ROLE_PLACE_ORDER` |
| `GET` | `/me/orders/{orderId}/status-history` | Histórico de status de um pedido meu | Cliente | `ROLE_PLACE_ORDER` |
| `POST` | `/me/orders/{orderId}/cancel` | Cancelar pedido aguardando pagamento | Cliente | `ROLE_PLACE_ORDER` |
| `GET` | `/me/orders/{orderId}/payments` | Tentativas de pagamento de um pedido meu | Cliente | `ROLE_PAY_ORDER` |
| `POST` | `/me/orders/{orderId}/payments` | Pagar pedido (cartão ou PIX) | Cliente | `ROLE_PAY_ORDER` |
| `POST` | `/me/orders/{orderId}/return` | Pedir a devolução de um pedido entregue | Cliente | `ROLE_PLACE_ORDER` |
| `GET` | `/me/payments/{id}` | Buscar um pagamento meu | Cliente | `ROLE_PAY_ORDER` |
| `POST` | `/me/payments/{id}/cancel` | Cancelar PIX pendente | Cliente | `ROLE_PAY_ORDER` |
| `PUT` | `/me/reviews/{id}` | Editar a minha avaliação | Cliente | `ROLE_REVIEW_PRODUCT` |
| `DELETE` | `/me/reviews/{id}` | Excluir a minha avaliação | Cliente | `ROLE_REVIEW_PRODUCT` |

### Administração: cupons

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/coupons` | Listar cupons com filtros | Administrador | `ROLE_SEARCH_COUPON` |
| `POST` | `/coupons` | Cadastrar cupom | Administrador | `ROLE_REGISTER_COUPON` |
| `GET` | `/coupons/{id}` | Buscar cupom | Administrador | `ROLE_SEARCH_COUPON` |
| `PUT` | `/coupons/{id}` | Atualizar cupom | Administrador | `ROLE_REGISTER_COUPON` |
| `DELETE` | `/coupons/{id}` | Excluir cupom | Administrador | `ROLE_REMOVE_COUPON` |
| `PUT` | `/coupons/{id}/active` | Ativar ou desativar cupom | Administrador | `ROLE_REGISTER_COUPON` |

### Administração: clientes

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/clients` | Listar clientes com filtros | Administrador | `ROLE_SEARCH_CLIENT` |
| `GET` | `/clients/{id}` | Buscar cliente | Administrador | `ROLE_SEARCH_CLIENT` |
| `GET` | `/clients/{id}/addresses` | Endereços do cliente | Administrador | `ROLE_SEARCH_CLIENT` |
| `GET` | `/clients/{id}/phones` | Telefones do cliente | Administrador | `ROLE_SEARCH_CLIENT` |
| `PUT` | `/clients/{id}/status` | Bloquear ou ativar o cliente | Administrador | `ROLE_BLOCK_CLIENT` |
| `GET` | `/clients/{id}/status-history` | Histórico de status do cliente | Administrador | `ROLE_SEARCH_CLIENT` |

### Administração: pedidos e pagamentos

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/orders` | Listar pedidos com filtros | Administrador | `ROLE_SEARCH_ORDER` |
| `GET` | `/orders/{id}` | Buscar pedido | Administrador | `ROLE_SEARCH_ORDER` |
| `PUT` | `/orders/{id}/status` | Mudar o status do pedido | Administrador | `ROLE_UPDATE_ORDER_STATUS` |
| `GET` | `/orders/{id}/status-history` | Histórico de status do pedido | Administrador | `ROLE_SEARCH_ORDER` |
| `GET` | `/orders/{orderId}/payments` | Tentativas de pagamento de um pedido | Administrador | `ROLE_SEARCH_PAYMENT` |
| `GET` | `/payments/{id}` | Buscar pagamento | Administrador | `ROLE_SEARCH_PAYMENT` |
| `POST` | `/payments/{id}/confirm` | Confirmar o recebimento de um PIX pendente | Administrador | `ROLE_UPDATE_ORDER_STATUS` |
| `GET` | `/payments/{id}/status-history` | Histórico de status do pagamento | Administrador | `ROLE_SEARCH_PAYMENT` |

### Administração: relatórios

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/reports/sales/by-category` | Vendas por categoria | Administrador | `ROLE_VIEW_REPORTS` |
| `GET` | `/reports/sales/pdf` | Relatório de vendas em PDF (anexo) | Administrador | `ROLE_VIEW_REPORTS` |
| `GET` | `/reports/sales/by-day` | Vendas por dia | Administrador | `ROLE_VIEW_REPORTS` |
| `GET` | `/reports/sales/by-product` | Vendas por produto | Administrador | `ROLE_VIEW_REPORTS` |

### Administração: administradores

| Método | Caminho | Descrição | Quem | Permissão |
|---|---|---|---|---|
| `GET` | `/administrators` | Listar administradores | Administrador | `ROLE_SEARCH_ADMINISTRATOR` |
| `POST` | `/administrators` | Cadastrar administrador | Super administrador | `ROLE_REGISTER_ADMINISTRATOR` |
| `GET` | `/administrators/{id}` | Buscar administrador | Administrador | `ROLE_SEARCH_ADMINISTRATOR` |
| `PUT` | `/administrators/{id}` | Atualizar administrador | Super administrador | `ROLE_REGISTER_ADMINISTRATOR` |
| `DELETE` | `/administrators/{id}` | Desativar administrador | Super administrador | `ROLE_REMOVE_ADMINISTRATOR` |
| `POST` | `/administrators/{id}/reactivate` | Reativar administrador desativado | Super administrador | `ROLE_REGISTER_ADMINISTRATOR` |
