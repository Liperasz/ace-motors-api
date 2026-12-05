# 3. Casos de uso

## 3.1 Lista de casos de uso

| ID | Caso de uso | Ator principal | Requisitos |
|---|---|---|---|
| UC-01 | Criar conta e entrar | Visitante | RF-01, RF-02 |
| UC-02 | Recuperar a senha | Visitante | RF-06 |
| UC-03 | Manter a conta (perfil, senha, endereços, telefones, formas de pagamento) | Cliente | RF-04, RF-05, RF-09 a RF-11 |
| UC-04 | Desativar e reativar a conta | Cliente | RF-07 |
| UC-05 | Navegar pelo catálogo | Visitante | RF-13 a RF-15, RF-30 |
| UC-06 | Favoritar produtos | Cliente | RF-12 |
| UC-07 | Montar o carrinho | Cliente | RF-20, RF-21 |
| UC-08 | Finalizar a compra | Cliente | RF-22 |
| UC-09 | Pagar o pedido | Cliente | RF-25, RF-26 |
| UC-10 | Acompanhar e cancelar pedidos | Cliente | RF-23, RF-24 |
| UC-11 | Pedir a devolução | Cliente | RF-27 |
| UC-12 | Avaliar um produto comprado | Cliente | RF-29 |
| UC-13 | Manter o catálogo (categorias, produtos, status, imagem) | Administrador | RF-16 a RF-19 |
| UC-14 | Manter cupons | Administrador | RF-32 |
| UC-15 | Conduzir pedidos | Administrador | RF-35, RF-36 |
| UC-16 | Confirmar o recebimento de um PIX | Administrador | RF-37 |
| UC-17 | Gerenciar clientes (consultar e bloquear) | Administrador | RF-33, RF-34 |
| UC-18 | Moderar avaliações | Administrador | RF-31 |
| UC-19 | Consultar relatórios de vendas | Administrador | RF-38 |
| UC-20 | Gerenciar administradores | Super administrador | RF-39 |
| UC-21 | Cancelar pedidos com o prazo de pagamento vencido | Sistema | RF-28 |
| UC-22 | Anonimizar contas vencidas | Sistema | RF-08 |

Todo ator autenticado também **sai do sistema** (RF-03) e tem o token renovado de forma transparente pela aplicação cliente (RF-02).

## 3.2 Diagramas

### Visitante e cliente

O cliente é um visitante que entrou: herda todos os casos de uso do visitante.

```mermaid
flowchart LR
    V((Visitante))
    C((Cliente))
    C -.->|é um| V

    subgraph API[Ace Motors API]
        UC01([UC-01 Criar conta e entrar])
        UC02([UC-02 Recuperar a senha])
        UC05([UC-05 Navegar pelo catálogo])
        UC03([UC-03 Manter a conta])
        UC04([UC-04 Desativar e reativar a conta])
        UC06([UC-06 Favoritar produtos])
        UC07([UC-07 Montar o carrinho])
        UC08([UC-08 Finalizar a compra])
        UC09([UC-09 Pagar o pedido])
        UC10([UC-10 Acompanhar e cancelar pedidos])
        UC11([UC-11 Pedir a devolução])
        UC12([UC-12 Avaliar um produto comprado])
    end

    V --- UC01
    V --- UC02
    V --- UC05
    C --- UC03
    C --- UC04
    C --- UC06
    C --- UC07
    C --- UC08
    C --- UC09
    C --- UC10
    C --- UC11
    C --- UC12
    UC08 -.->|include| UC07
    UC09 -.->|extend| UC08
```

### Administração e sistema

O super administrador é um administrador com um caso de uso a mais.

```mermaid
flowchart LR
    A((Administrador))
    S((Super<br/>administrador))
    T((Sistema<br/>agendado))
    S -.->|é um| A

    subgraph API[Ace Motors API]
        UC13([UC-13 Manter o catálogo])
        UC14([UC-14 Manter cupons])
        UC15([UC-15 Conduzir pedidos])
        UC16([UC-16 Confirmar PIX])
        UC17([UC-17 Gerenciar clientes])
        UC18([UC-18 Moderar avaliações])
        UC19([UC-19 Consultar relatórios])
        UC20([UC-20 Gerenciar administradores])
        UC21([UC-21 Cancelar pedidos vencidos])
        UC22([UC-22 Anonimizar contas vencidas])
    end

    A --- UC13
    A --- UC14
    A --- UC15
    A --- UC16
    A --- UC17
    A --- UC18
    A --- UC19
    S --- UC20
    T --- UC21
    T --- UC22
```

## 3.3 Descrição dos casos de uso principais

Os casos de uso de cadastro simples (UC-03, UC-06, UC-13, UC-14) seguem o padrão de um CRUD: a requisição é validada (um erro por campo), o registro é gravado, e a resposta traz o recurso criado (201 com `Location`) ou alterado (200), ou nenhum corpo na exclusão (204). As exceções desses casos são as regras de negócio do [capítulo 2](02-requirements.md#23-regras-de-negócio). Os casos de uso com fluxo próprio são descritos a seguir.

### UC-01 Criar conta e entrar

| | |
|---|---|
| **Ator** | Visitante |
| **Pré-condição** | Nenhuma. |
| **Pós-condição** | O cliente existe com status `ACTIVE`, as 6 permissões de cliente e o e-mail confirmado; a aplicação tem um access token e o refresh token está no cookie. |

**Fluxo principal**
1. O visitante informa nome, e-mail e senha (`POST /auth/register`).
2. A API normaliza o e-mail (sem espaços, minúsculas), valida a senha, grava o hash BCrypt, dá as permissões de cliente e envia por e-mail um código de 6 dígitos (vale 15 minutos). Responde 201.
3. O visitante digita o código na tela de confirmação (`POST /auth/email-confirmation`). A API responde 204 e registra a data da confirmação (RN-54).
4. A aplicação envia e-mail e senha com o próprio Basic (`POST /oauth/token`, `grant_type=password`).
5. A API confere a senha e só então o status da conta e a confirmação do e-mail, e responde com o access token (15 min). O refresh token (24 h) vai no cookie HttpOnly `refreshToken` e é registrado no banco.
6. Antes de o access token vencer, ou ao receber 401, a aplicação pede outro com `grant_type=refresh_token`: o cookie é trocado por um novo (rotação).

**Fluxos alternativos e exceções**
- 2a. E-mail já usado → 409 `email.already-in-use` (RN-01).
- 2b. Dados inválidos → 400 com um erro por campo.
- 4a. Senha errada → 400 `invalid_grant`; na quinta seguida para o mesmo e-mail, o login trava (429 + `Retry-After`, RN-13).
- 3a. Código errado, vencido ou sem tentativas restantes → 400 `email-confirmation.invalid-code` (RN-54). Reenvio por `POST /auth/email-confirmation/resend`: 204, no máximo 5 códigos por conta por hora. Um IP com 10 códigos errados ou mais de 3 reenvios numa hora → 429 + `Retry-After` (RN-55).
- 4a. Senha errada → 400 `invalid_grant`; na quinta seguida para o mesmo e-mail, o login trava (429 + `Retry-After`, RN-13).
- 4b. Conta bloqueada ou encerrada há mais de 30 dias → login recusado, só depois de a senha conferir (RN-12).
- 4c. E-mail ainda não confirmado → 403 `auth.email-not-confirmed`, só depois de a senha conferir (RN-54).
- 6a. Refresh token já trocado ou revogado → 401 e todas as sessões da pessoa são encerradas (RN-15).

### UC-02 Recuperar a senha

| | |
|---|---|
| **Ator** | Visitante |
| **Pré-condição** | Nenhuma (a resposta não revela se a conta existe). |
| **Pós-condição** | A senha foi trocada, o link foi consumido e todas as sessões foram encerradas. |

**Fluxo principal**
1. O visitante informa o e-mail (`POST /auth/password-recovery`). A API responde 204.
2. Se a conta existe e está apta, a API gera um token aleatório, grava só o SHA-256 dele com validade de 30 minutos e envia por e-mail o link `<FRONTEND_URL>/reset-password?token=...` (com o e-mail desligado, o link vai para o log).
3. O visitante abre o link e informa a senha nova (`POST /auth/password-reset`).
4. A API confere o token (existe, não venceu, não foi usado), troca a senha, marca o token como usado e encerra todas as sessões. Responde 204.

**Exceções**
- 1a. Mais de 5 pedidos por conta na última hora → o link não é gerado, e a resposta continua sendo 204 (RN-05).
- 4a. Token inválido, vencido ou já usado → 400 `password-recovery.invalid-token`.
- Em produção sem e-mail configurado → 503 `password-recovery.unavailable` (o link nunca vai para o log).

### UC-08 Finalizar a compra

| | |
|---|---|
| **Ator** | Cliente |
| **Pré-condição** | Cliente ativo, com pelo menos um item no carrinho e um endereço ativo. |
| **Pós-condição** | O pedido existe com status `AWAITING_PAYMENT` (ou `PAID`, se o total for zero), os itens comprados saíram do carrinho e o cupom ganhou um uso. |

**Fluxo principal**
1. O cliente escolhe o endereço e, opcionalmente, o cupom, os itens do carrinho (`cartItemIds`; sem eles, o carrinho inteiro) e o total que viu na tela (`expectedTotal`) (`POST /me/orders`).
2. A API, numa transação: confere o cliente e o endereço; confere que cada produto está ativo e, se houver estoque, que há unidades suficientes; congela o preço atual em cada item do pedido; aplica o cupom e soma um uso de forma atômica; copia o endereço em texto para o pedido.
3. A API compara o total calculado com o `expectedTotal`, grava o pedido, o histórico ("Pedido criado") e retira os itens do carrinho.
4. Responde 201 com o pedido e `Location: /me/orders/{id}`. O prazo de pagamento (60 min) começa a contar.

**Fluxos alternativos e exceções**
- 2a. Endereço de outro cliente ou inativo → 400 `order.address-invalid`.
- 2b. Carrinho vazio ou item que não é do cliente → 400 `order.cart-empty` / `order.cart-item-invalid`.
- 2c. Produto não ativo → 400 `product.unavailable`; quantidade maior que o estoque → 400 `product.insufficient-stock`.
- 2d. Cupom inválido, vencido, inativo ou esgotado → 400 com a mensagem do motivo (RN-31); dois checkouts disputando o último uso → um passa e o outro recebe a recusa.
- 3a. Total diferente do que o cliente viu → 409 `order.price-changed` com o total novo, e nada é gravado (RN-34).
- 3b. Total zero → o pedido já nasce `PAID` (RN-36).

### UC-09 Pagar o pedido

| | |
|---|---|
| **Ator** | Cliente |
| **Pré-condição** | Pedido do cliente em `AWAITING_PAYMENT`, dentro do prazo de 60 minutos. |
| **Pós-condição** | Uma tentativa de pagamento foi registrada; se aprovada, o pedido está `PAID` e o estoque foi baixado. |

**Fluxo principal (cartão)**
1. O cliente escolhe crédito ou débito e informa o número do cartão ou uma forma de pagamento salva (`POST /me/orders/{id}/payments`).
2. A API trava o pedido (`SELECT ... FOR UPDATE`), confere status e prazo, e valida o cartão: número digitado válido pelo algoritmo de Luhn, ou cartão salvo do próprio cliente e do mesmo tipo.
3. A tentativa é gravada como `APPROVED`; o estoque é baixado com `UPDATE` condicional; o pedido passa a `PAID`, com histórico.
4. Responde 201 com o pagamento.

**Fluxo alternativo (PIX)**
- 1b. O cliente escolhe PIX. A API grava a tentativa como `PENDING`, com um código "copia e cola" fictício, e responde 201. O pedido continua aguardando até o administrador confirmar o recebimento (UC-16).
- 1c. O cliente pode cancelar o PIX pendente (`POST /me/payments/{id}/cancel`, a tentativa vira `DECLINED`) e pagar de outro jeito.

**Exceções**
- 2a. Número que não passa no algoritmo de Luhn → a tentativa é gravada como `DECLINED` (201) e o pedido continua aguardando.
- 2b. Prazo vencido → 400 `order.payment-expired`; pedido em outro status → 400 `payment.order-not-awaiting`.
- 2c. O pedido tem um PIX pendente → qualquer nova tentativa recebe 400 `payment.pending-exists` (o cliente cancela o PIX antes).
- 3a. Outro pedido levou as últimas unidades → 409 `product.out-of-stock`, sem cobrança.
- Duas tentativas ao mesmo tempo → executadas uma depois da outra (trava no pedido); a segunda encontra o pedido já pago.

### UC-11 Pedir a devolução

| | |
|---|---|
| **Atores** | Cliente (pede) e administrador (decide) |
| **Pré-condição** | Pedido do cliente em `DELIVERED`, até 7 dias depois da primeira entrega. |
| **Pós-condição** | Pedido `RETURNED` com o pagamento estornado e o estoque devolvido, ou de volta a `DELIVERED` se a devolução for recusada. |

**Fluxo principal**
1. O cliente informa o motivo (`POST /me/orders/{id}/return`). O pedido vai a `RETURN_REQUESTED`, com histórico.
2. O administrador analisa e aprova (`PUT /orders/{id}/status` com `RETURNED`).
3. A API estorna o pagamento aprovado (`REFUNDED`), devolve as unidades ao estoque e registra o histórico. O cupom **não** volta.

**Fluxos alternativos e exceções**
- 2a. O administrador recusa (`DELIVERED`): o pedido volta a entregue e o prazo **não** recomeça.
- 1a. Pedido que não está entregue → 400 `order.return-not-allowed`; passou dos 7 dias → 400 `order.return-expired`.

### UC-12 Avaliar um produto comprado

| | |
|---|---|
| **Ator** | Cliente |
| **Pré-condição** | Item de um pedido `DELIVERED` do próprio cliente, ainda sem avaliação. |
| **Pós-condição** | A avaliação aparece no produto com o autor abreviado e entra na média. |

**Fluxo principal**
1. O cliente dá a nota (1 a 5) e, opcionalmente, um comentário ao item (`POST /me/order-items/{id}/review`).
2. A API confere o dono e o status do pedido e grava a avaliação. Responde 201 com `Location: /reviews/{id}`.
3. O cliente pode editar (`PUT /me/reviews/{id}`) ou excluir (`DELETE /me/reviews/{id}`) a avaliação.

**Exceções**
- 2a. Pedido não entregue → 400 `review.order-not-delivered`; item já avaliado → 409 `review.already-exists`.
- 3a. Avaliação removida pela moderação → o cliente não a encontra mais para editar ou excluir (404).

### UC-15 Conduzir pedidos

| | |
|---|---|
| **Ator** | Administrador |
| **Pré-condição** | Pedido existente. |
| **Pós-condição** | O pedido está no novo status, com uma linha no histórico que registra o administrador e a observação. |

**Fluxo principal**
1. O administrador escolhe o novo status e escreve uma observação (`PUT /orders/{id}/status`).
2. A API confere se a transição é permitida (RN-38), aplica os efeitos e grava o histórico com o administrador do token.

**Efeitos por transição**

| Transição | Efeito |
|---|---|
| `PAID` → `SHIPPED` → `DELIVERED` | Só registra; `DELIVERED` abre o prazo de 7 dias para devolução e permite avaliar. |
| qualquer → `CANCELLED` | Devolve o uso do cupom, estorna o pagamento aprovado, recusa o PIX pendente e devolve o estoque (se já pago). |
| `RETURN_REQUESTED` → `RETURNED` / `DELIVERED` | Ver UC-11. |

**Exceções**
- Transição fora do fluxo → 400 `order.invalid-transition`; mesmo status → 400 `status.unchanged`.
- `PAID` ou `RETURN_REQUESTED` pedidos pelo administrador → 400 (só vêm do pagamento e do cliente, RN-39).

### UC-16 Confirmar o recebimento de um PIX

| | |
|---|---|
| **Ator** | Administrador |
| **Pré-condição** | Pagamento PIX `PENDING` de um pedido que aguarda pagamento, dentro do prazo. |
| **Pós-condição** | Pagamento `APPROVED`, pedido `PAID`, estoque baixado, com histórico do pagamento e do pedido. |

**Fluxo principal**
1. O administrador confere o recebimento no banco e confirma (`POST /payments/{id}/confirm`).
2. A API trava o pedido, aprova o PIX e segue o mesmo caminho do pagamento aprovado por cartão (UC-09, passo 3).

**Exceções**
- Pagamento que não é PIX pendente → 400 `payment.not-pending-pix`; prazo vencido → 400 `order.payment-expired`.

### UC-17 Gerenciar clientes

| | |
|---|---|
| **Ator** | Administrador |
| **Pós-condição (bloqueio)** | Cliente `BLOCKED`, sessões encerradas, histórico com o motivo. |

**Fluxo principal**
1. O administrador busca clientes por nome, e-mail ou status (`GET /clients`) e consulta dados, endereços, telefones e histórico.
2. Para bloquear, informa `BLOCKED` e o motivo (`PUT /clients/{id}/status`). A API encerra todas as sessões do cliente, que não consegue mais entrar.
3. Para desbloquear, informa `ACTIVE`.

**Exceções**
- Conta desativada pelo próprio titular → 400 `client.deactivated-by-owner` (só o titular reativa).
- Status `INACTIVE` pedido pelo administrador → 400 `client.status-not-allowed`.

### UC-20 Gerenciar administradores

| | |
|---|---|
| **Ator** | Super administrador |
| **Pós-condição** | Administrador criado, alterado, desativado (sessões encerradas) ou reativado. |

**Fluxo principal**
1. O super administrador cadastra um administrador com nome, e-mail, senha e, opcionalmente, o papel de super (`POST /administrators`). A API dá as 17 permissões de administrador.
2. Pode alterar nome, e-mail e papel (`PUT`), desativar (`DELETE`, que não exclui) e reativar (`POST /administrators/{id}/reactivate`).

**Exceções**
- Administrador comum tentando qualquer escrita → 403.
- Desativar a si mesmo → 400 `administrator.self-disable`; tirar o papel ou desativar o último super ativo → 400 `administrator.last-super`.

### UC-21 e UC-22 Tarefas agendadas

| Tarefa | Quando | O que faz |
|---|---|---|
| Cancelar pedidos vencidos (`ExpiredOrderJob`) | Todo minuto (`ORDER_EXPIRATION_CRON`) | Cancela os pedidos em `AWAITING_PAYMENT` cujo prazo venceu, pela mesma rotina do cancelamento (devolve o cupom, recusa o PIX pendente), com o histórico "Cancelado: prazo de pagamento vencido" e sem administrador. |
| Anonimizar contas (`AccountAnonymizationJob`) | Todo dia às 3h (`ACCOUNT_ANONYMIZATION_CRON`) | Anonimiza as contas desativadas há mais de 30 dias e as bloqueadas há mais de 180 dias sem pedido pago ou enviado (RN-09, RN-10). |
