# 5. Diagramas de estados

Cinco registros têm ciclo de vida: o **pedido**, o **pagamento**, a **conta do cliente**, o **produto** e o **administrador**. Toda mudança de status de pedido, pagamento, cliente e produto grava uma linha na tabela de histórico correspondente ([capítulo 4](04-data-model.md)); repetir o status atual é recusado (400 `status.unchanged`).

## 5.1 Pedido (`orders.status`)

```mermaid
stateDiagram-v2
    [*] --> AWAITING_PAYMENT : checkout
    [*] --> PAID : checkout com total zero
    AWAITING_PAYMENT --> PAID : pagamento aprovado
    AWAITING_PAYMENT --> CANCELLED : cliente ou administrador cancela / prazo vencido
    PAID --> SHIPPED : administrador envia
    PAID --> CANCELLED : administrador cancela (estorno)
    SHIPPED --> DELIVERED : administrador confirma a entrega
    SHIPPED --> CANCELLED : extravio ou recusa na entrega (estorno)
    DELIVERED --> RETURN_REQUESTED : cliente pede devolução (até 7 dias)
    RETURN_REQUESTED --> RETURNED : administrador aprova (estorno)
    RETURN_REQUESTED --> DELIVERED : administrador recusa
    CANCELLED --> [*]
    RETURNED --> [*]
```

| Transição | Quem | Efeitos |
|---|---|---|
| checkout → `AWAITING_PAYMENT` | Cliente | Preço congelado, cupom +1 uso, endereço copiado, itens saem do carrinho; começa o prazo de 60 min (RN-33, RN-37). |
| `AWAITING_PAYMENT` → `PAID` | Pagamento aprovado (cartão ou PIX confirmado) | Baixa do estoque; a venda entra no relatório do dia (RN-24, RN-51). Nunca por `PUT /orders/{id}/status` (RN-39). |
| `AWAITING_PAYMENT` → `CANCELLED` | Cliente, administrador ou tarefa agendada | Cupom −1 uso; PIX pendente vira `DECLINED` (RN-40). |
| `PAID`/`SHIPPED` → `CANCELLED` | Administrador | Cupom −1 uso; pagamento `APPROVED` vira `REFUNDED`; estoque devolvido; estorno negativo no relatório do dia (RN-25, RN-51). |
| `PAID` → `SHIPPED` → `DELIVERED` | Administrador | A primeira entrega abre o prazo de 7 dias para devolução e libera a avaliação dos itens (RN-41, RN-47). |
| `DELIVERED` → `RETURN_REQUESTED` | Só o cliente | Exige motivo e estar no prazo (RN-41). |
| `RETURN_REQUESTED` → `RETURNED` | Administrador | Estorno e estoque devolvido; o cupom **não** volta. |
| `RETURN_REQUESTED` → `DELIVERED` | Administrador | Devolução recusada; o prazo não recomeça. |

## 5.2 Pagamento (`payment.status`)

Cada tentativa de pagamento é um registro novo; um pedido pode ter várias tentativas, mas no máximo um PIX pendente e um pagamento aprovado.

```mermaid
stateDiagram-v2
    [*] --> APPROVED : cartão válido (Luhn) ou cartão salvo do cliente
    [*] --> DECLINED : cartão inválido
    [*] --> PENDING : PIX
    PENDING --> APPROVED : administrador confirma o recebimento
    PENDING --> DECLINED : cliente cancela / pedido cancelado ou vencido
    APPROVED --> REFUNDED : pedido pago cancelado ou devolução aprovada
    DECLINED --> [*]
    REFUNDED --> [*]
```

| Transição | Quem | Efeitos |
|---|---|---|
| → `APPROVED` | Cliente (cartão) | O pedido passa a `PAID` na mesma transação (RN-43, RN-44, RN-46). |
| → `DECLINED` | Cliente (cartão inválido) | Só registra a tentativa; o pedido continua aguardando. |
| → `PENDING` | Cliente (PIX) | Gera o "copia e cola" fictício; bloqueia novas tentativas no pedido até ser resolvido (RN-45). |
| `PENDING` → `APPROVED` | Administrador | O pedido passa a `PAID`; o administrador fica no histórico do pagamento. |
| `PENDING` → `DECLINED` | Cliente, ou o cancelamento do pedido | Libera uma nova tentativa (se o pedido ainda estiver aguardando). |
| `APPROVED` → `REFUNDED` | Efeito do cancelamento ou da devolução do pedido | Estorno simulado. |

## 5.3 Conta do cliente (`client.status`)

A anonimização não é um status: ela preenche `client.anonymized_at` numa conta `INACTIVE` ou `BLOCKED`, que deixa de poder voltar a qualquer outro estado.

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : cadastro
    ACTIVE --> INACTIVE : cliente desativa a conta
    INACTIVE --> ACTIVE : cliente reativa (até 30 dias)
    ACTIVE --> BLOCKED : administrador bloqueia
    BLOCKED --> ACTIVE : administrador desbloqueia
    INACTIVE --> Anonimizada : 30 dias sem reativar
    BLOCKED --> Anonimizada : 180 dias bloqueada, sem pedido pago ou enviado
    Anonimizada --> [*]
```

| Transição | Quem | Regras e efeitos |
|---|---|---|
| `ACTIVE` → `INACTIVE` | Cliente (`DELETE /me`) | Recusada com pedido pago ou enviado; cancela os pedidos aguardando pagamento; encerra as sessões (RN-06). |
| `INACTIVE` → `ACTIVE` | Cliente (`POST /me/reactivate`) | Só dentro do prazo de 30 dias (RN-07). O administrador não mexe em conta desativada pelo titular (RN-08). |
| `ACTIVE` ⇄ `BLOCKED` | Administrador (`PUT /clients/{id}/status`) | O bloqueio exige motivo, encerra as sessões e impede o login (RN-08). |
| → anonimizada | Tarefa agendada (todo dia às 3h) | Dados pessoais trocados ou apagados; pedidos e relatórios mantidos (RN-09, RN-10). |

Enquanto a conta não está `ACTIVE`, o cliente não compra, não paga, não favorita, não mexe no carrinho e não avalia (RN-11). Na conta `INACTIVE` dentro do prazo, ele ainda faz login, para poder reativá-la.

## 5.4 Produto (`product.status`)

O administrador pode levar o produto a qualquer status (com observação); o sistema muda sozinho só entre `ACTIVE` e `OUT_OF_STOCK`, e só para produtos com estoque controlado.

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : cadastro
    ACTIVE --> INACTIVE : administrador (fora de linha)
    INACTIVE --> ACTIVE : administrador
    ACTIVE --> OUT_OF_STOCK : estoque zerou no pagamento / administrador
    OUT_OF_STOCK --> ACTIVE : estoque devolvido (cancelamento, devolução) / administrador
    OUT_OF_STOCK --> INACTIVE : administrador
    INACTIVE --> OUT_OF_STOCK : administrador
```

| Status | Catálogo público | Carrinho e pedido | Favoritos |
|---|---|---|---|
| `ACTIVE` | Aparece | Permitido | Permitido |
| `OUT_OF_STOCK` | Aparece (como esgotado) | Recusado | Permitido |
| `INACTIVE` | Não aparece (detalhe → 404); só o administrador vê | Recusado | Permitido |

As mudanças automáticas ficam no histórico sem administrador ("Estoque esgotado", "Estoque reposto") (RN-22 a RN-25).

## 5.5 Administrador (`administrator.status`)

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : super administrador cadastra
    ACTIVE --> DISABLED : super administrador desativa
    DISABLED --> ACTIVE : super administrador reativa
```

- A desativação encerra as sessões; o administrador desativado não faz login nem renova o token, e o access token que ainda não venceu recebe 400 `administrator.disabled` em qualquer ação registrada (RN-18).
- Ninguém desativa a si mesmo, e o último super administrador ativo não é desativado (RN-19).
- O papel de super (`super_admin`) é independente do status: o super administrador o concede ou retira na edição (`PUT /administrators/{id}`).
