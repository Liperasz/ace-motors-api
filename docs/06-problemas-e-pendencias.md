# Ace Motors — Problemas encontrados e funcionalidades pendentes

> **Escopo deste documento:** o que não funcionava direito, o que estava incompleto e o que deveria existir e não existia na API (`ace-motors-api`), com o motivo de cada item e **o que foi feito** a respeito.
>
> **Varredura:** 2026-11-13, sobre o commit `7d0b1d8` (fim do checkpoint 2). **Correções:** feitas em seguida, uma branch por item, todas já na `main`.
>
> O inventário do que funciona está em `05-funcionalidades-e-validacao.md` e a prova de cada item está em `07-checklist-de-validacao.md` (gerado pelo `scripts/checklist.sh`).
>
> **Fora do escopo:** segurança (hash de senha, JWT, permissões, um cliente acessar dados de outro). Login, recuperação e troca de senha continuam pendentes, para o checkpoint 3.

## 1. Visão geral

| Código | Item | Situação | Branch | Checklist |
|---|---|---|---|---|
| B1 | Mensagem do `@Digits` com os números trocados | ✅ Corrigido | `fix/digits-message` | PRO-20 |
| B2 | Pedido marcado como pago sem pagamento; PIX ficava preso | ✅ Corrigido | `fix/order-manual-paid` | PAG-23 a PAG-27 |
| B3 | Acentos dos dados de exemplo corrompidos ao reaplicar o seed | ✅ Corrigido (procedimento) | — | GER-12 |
| B4 | Erro 500 em outro formato e com stack trace | ✅ Corrigido | `fix/unexpected-error-format` | teste manual |
| B5 | Ordenar produtos por categoria repetia linhas | ✅ Corrigido | `fix/product-sort-by-collection` | PRO-23 |
| B6 | `cartItemIds` repetido dava erro enganoso | ✅ Corrigido | `fix/checkout-duplicate-items` | PED-08 |
| B7 | Requisições simultâneas causavam erro 500 | ⚠️ Parcial (ver o item) | `fix/unexpected-error-format` | teste manual |
| B8 | Valor muito alto estourava a coluna no checkout | ✅ Corrigido | `fix/price-limit` | PRO-20, PRO-21 |
| B9 | Nome repetido em categoria | ✅ Corrigido (categoria) | `fix/category-unique-name` | CAT-08, CAT-11 |
| B10 | Pedido com total zero exigia pagamento | ✅ Corrigido | `fix/zero-total-order` | PAG-55 |
| F1 | Login | ⏳ Checkpoint 3 | — | — |
| F2 | Recuperação de senha | ⏳ Checkpoint 3 | — | — |
| F3 | Troca de senha | ⏳ Checkpoint 3 | — | — |
| F4 | CORS | ✅ Implementado | `feat/cors` | GER-13 |
| F5 | Filtro de "tipo de tecnologia" (RF01) | ✅ Decidido: categorias | `feat/technology-categories` | CAT-15 a CAT-18 |
| F6 | Controle de estoque | ✅ Decidido: manual | — | — |
| F7 | Regras extras de cupom | ✅ Decidido: ficam como estão | — | — |
| F8 | PIX pendente não podia ser cancelado | ✅ Implementado | `feat/cancel-pending-pix` | PAG-41 a PAG-44 |
| F9 | Dados que o frontend precisa | ✅ Implementado (4 de 5) | `feat/product-rating`, `feat/order-item-review`, `feat/remove-product-image`, `feat/client-order-detail-and-cancel` | PRO-12, PRO-38 a PRO-41, FAV-07, PED-27, PED-28, AVA-09 a AVA-16 |
| F10 | Cliente cancelar o próprio pedido | ✅ Implementado | `feat/client-order-detail-and-cancel` | PAG-45 a PAG-53 |
| F11 | Conteinerização da API (RNF06) | ✅ Implementado | `chore/dockerize-api` | checklist rodada contra o container |

## 2. Defeitos

### B1 — Mensagem do `@Digits` com os números trocados ✅

- **O que acontecia:** um preço com três casas decimais devolvia "Preço deve ter no máximo **2** dígitos inteiros e **10** casas decimais".
- **Motivo:** em `messages.properties`, a linha do `Digits` supunha que `{1}` era `integer`. O Spring entrega os argumentos da anotação em ordem alfabética do nome, então `{1}` é `fraction` e `{2}` é `integer`.
- **Correção:** `{1}` e `{2}` trocados de lugar na mensagem.

### B2 — Pedido marcado como pago sem pagamento; PIX ficava preso ✅

- **O que acontecia:** o administrador conseguia mudar um pedido de `AWAITING_PAYMENT` para `PAID` sem nenhum pagamento. Se havia um PIX pendente, ele ficava `PENDING` para sempre e a confirmação devolvia 400.
- **Motivo:** a mesma tabela de transições servia ao administrador e à mudança automática feita pelo pagamento.
- **Correção:** o `changeStatus` chamado pelo administrador (`OrderService`) recusa o status `PAID` com 400 `order.paid-only-by-payment`. O pedido só fica pago por um pagamento aprovado.

### B3 — Acentos dos dados de exemplo corrompidos ao reaplicar o seed ✅

- **O que acontecia:** categorias e produtos de exemplo saíam como `ElÃ©tricos`, `altÃ­ssimo`.
- **Motivo:** não era o código Java. O comando do `AGENTS.md` reaplicava o seed com o cliente `mysql` em `latin1`, gravando cada letra acentuada duas vezes codificada.
- **Correção:** o comando do `AGENTS.md` e o `scripts/checklist.sh` usam `--default-character-set=utf8mb4`.
- **Conferido também:** com o banco recriado do zero (`docker compose down -v`), o Flyway aplica as migrations V1 a V6 e os acentos saem corretos.

### B4 — Erro 500 em outro formato e com stack trace ✅

- **O que acontecia:** erros inesperados devolviam o corpo padrão do Spring, com o campo `trace` trazendo a pilha de execução.
- **Motivo:** o `ApiExceptionHandler` não tinha um tratamento genérico para `Exception`.
- **Correção:** `@ExceptionHandler(Exception.class)` devolve 500 no formato `[{userMessage, developerMessage}]` com a mensagem "Erro inesperado no servidor". A pilha de execução vai só para o log.
- **Como foi testado:** com o MySQL parado, `GET /categories/1` devolveu 500 no formato padrão, sem `trace`. Não entra na checklist automática porque exige derrubar o banco.

### B5 — Ordenar produtos por categoria repetia linhas ✅

- **O que acontecia:** `GET /products?sort=categories.name` devolvia produtos repetidos e o total errado.
- **Motivo:** ordenar por uma coleção faz um join que multiplica as linhas.
- **Correção:** `ProductService` recusa ordenação por `categories` com 400 `parameter.invalid`.

### B6 — `cartItemIds` repetido dava erro enganoso ✅

- **O que acontecia:** `"cartItemIds": [4, 4]` devolvia 400 "itens não estão no carrinho".
- **Correção:** `CheckoutRequest.cartItemIds` passou de `List<Long>` para `Set<Long>`; o id repetido conta uma vez.

### B7 — Requisições simultâneas ⚠️

- **Dois checkouts com o mesmo cupom:** antes, um deles recebia 500. Agora recebe **409** "Outra operação alterou os mesmos dados ao mesmo tempo. Tente novamente" (`ConcurrencyFailureException`). Os dados sempre ficaram corretos: o cupom conta um uso só.
- **Primeiro acesso simultâneo ao carrinho:** continua como estava. Várias requisições ao mesmo tempo para um cliente sem carrinho resultam em um sucesso e as demais em 400 "Operação não permitida". O dado final fica correto. **Limitação conhecida**, aceita porque o RNF04 não exige alta concorrência.

### B8 — Valor muito alto estourava a coluna no checkout ✅

- **O que acontecia:** preço de até 9.999.999.999,99 × 99 unidades não cabia em `DECIMAL(12,2)` e o checkout dava 400 genérico.
- **Correção:** `ProductRequest.price` aceita no máximo 8 dígitos inteiros (99.999.999,99). Assim o pior caso (× 99) cabe na coluna.

### B9 — Nome repetido em categoria ✅

- **Correção:** nome de categoria é único, sem diferenciar maiúsculas: `POST` e `PUT` devolvem 409 `category.name-in-use`. A migration **V5** cria o índice único no banco.
- **Decisão:** produto continua aceitando nome repetido (dois modelos podem ter o mesmo nome comercial).

### B10 — Pedido com total zero exigia pagamento ✅

- **Correção:** quando o cupom cobre o valor inteiro, o checkout já deixa o pedido `PAID`, com o histórico "Pedido sem valor a pagar".

## 3. Funcionalidades

### F1, F2 e F3 — Login, recuperação e troca de senha ⏳

Continuam **sem implementação**, por decisão: ficam para o checkpoint 3, junto com BCrypt e JWT, para não escrever esse código duas vezes.

- **F1 — Login:** não há endpoint, Spring Security nem biblioteca de JWT. O cliente é identificado pelo id na URL e o administrador pelo `adminId` no corpo.
- **F2 — Recuperação de senha:** só existem a entidade `PasswordRecovery` e a tabela. Não há servidor de e-mail; o RF11 pede só a simulação (token no log). Faltam dois endpoints: pedir a recuperação pelo e-mail e redefinir a senha com o token.
- **F3 — Troca de senha:** `PUT /clients/{id}` e `PUT /administrators/{id}` só aceitam nome e e-mail.

### F4 — CORS ✅

- **Implementado:** `WebConfig.addCorsMappings` libera as origens de `app.cors.allowed-origins` (variável `CORS_ALLOWED_ORIGINS`, padrão `http://localhost:4200`), os métodos GET, POST, PUT e DELETE, e expõe o cabeçalho `Location`.
- **Atenção para o checkpoint 3:** com o Spring Security, o CORS também precisa ser habilitado na configuração de segurança.

### F5 — Tipo de tecnologia (RF01) ✅

- **Decisão:** o tipo de tecnologia é uma **categoria**, filtrada pelo mesmo `?categoryId=`. Não há campo novo no produto.
- **Feito:** a migration **V6** acrescenta as categorias Autônomos, Voadores e Flutuantes e dois produtos do conceito da marca (carro voador e skate flutuante). A decisão está registrada no RF01 de `02-requisitos-api.md`.

### F6 — Controle de estoque ✅

- **Decisão:** continua manual, como na modelagem. O produto não tem quantidade; o administrador muda o status para `OUT_OF_STOCK`.

### F7 — Regras extras de cupom ✅

- **Decisão:** ficam as regras atuais (percentual ou fixo, validade, limite total de usos, ativo/inativo). Sem limite por cliente nem valor mínimo. O "a confirmar" do RF10 foi fechado.

### F8 — Cancelar PIX pendente ✅

- **Implementado:** `POST /payments/{id}/cancel` leva o PIX pendente para `DECLINED` e libera outra tentativa de pagamento.
- **Não implementado:** expiração automática de PIX e de pedidos aguardando pagamento. O pedido parado continua segurando o uso do cupom até ser cancelado.

### F9 — Dados que o frontend precisa ✅

| O que faltava | Situação |
|---|---|
| Média e quantidade de avaliações no produto | ✅ `averageRating` e `reviewCount` em `GET /products`, `GET /products?summary`, `GET /products/{id}` e nos favoritos. Uma consulta por página, sem repetir por produto. |
| Saber se um item do pedido já foi avaliado | ✅ `reviewId` em cada item do pedido (nulo se ainda não avaliado). |
| Remover a imagem de um produto | ✅ `DELETE /products/{id}/image`. |
| Detalhe do pedido pela rota do cliente | ✅ `GET /clients/{clientId}/orders/{orderId}` (pedido de outro cliente → 404). |
| Pagamentos dentro do pedido | Não feito: a segunda chamada (`GET /orders/{id}/payments`) foi considerada aceitável. |

### F10 — Cliente cancelar o próprio pedido ✅

- **Implementado:** `POST /clients/{clientId}/orders/{orderId}/cancel`, só enquanto o pedido está `AWAITING_PAYMENT` (senão 400 `order.cancel-not-allowed`). Devolve o uso do cupom e recusa o PIX pendente, como o cancelamento do administrador.

### F11 — Conteinerização da API (RNF06) ✅

- **Implementado:** `Dockerfile` em dois estágios e serviço `api` no `docker-compose.yml`, com volume para as imagens enviadas.
- **Como usar:** `docker compose --profile full up -d --build` sobe MySQL e API. O `docker compose up -d` de sempre continua subindo só o MySQL (RNF05).
- **Falta para a entrega:** o container do frontend (Nginx), que pertence ao outro repositório.

## 4. Observações (não são defeitos)

| Código | Observação |
|---|---|
| O1 | `GET /products` devolve produtos inativos e esgotados. A vitrine do frontend precisa pedir `?status=ACTIVE`. Quando o catálogo virar rota pública, vale avaliar se produto inativo deve aparecer para quem não é administrador. |
| O2 | Cliente ou administrador com registro de histórico de status não pode mais ser excluído (400). Está de acordo com a regra "o certo é inativar". |
| O3 | O RNF03 fala em Postman; o projeto usa a coleção `.http` do IntelliJ, que agora cobre todos os endpoints. Vale confirmar com o professor se a troca é aceita. |
| O4 | `POST /payments/{id}/confirm` funciona mesmo com o cliente inativo (o dinheiro já teria sido enviado). |
| O5 | Endereço e telefone pertencem a `Person` na modelagem, mas só existem endpoints para clientes. |
| O6 | `POST /clients/{id}/cart/items` responde 201 mesmo quando só soma a quantidade de um item que já existia. |
| O7 | `spring.jpa.show-sql=true` deixa o log muito extenso. Vale desligar na entrega. |
| O8 | Testes automatizados em `src/test/`: só existe o `contextLoads`. Ficam para depois da segurança. A validação atual é o `scripts/checklist.sh`. |

## 5. Divergências entre a documentação e o código

| Onde | O que dizia | Situação |
|---|---|---|
| `04-modelagem-banco-de-dados.md`, Cliente | status `ativo` ou `bloqueado` | ✅ Corrigido para `ativo` / `inativo` |
| `02-requisitos-api.md`, stack | citava Lombok | ✅ Corrigido |
| `04-modelagem-banco-de-dados.md`, cabeçalho | citava `ace-motors-schema.dbml`, que não existe | ✅ Passa a apontar para as migrations |
| `AGENTS.md`, seção 4 | comando do seed corrompia os acentos | ✅ Corrigido (arquivo local, fora do git) |
| `AGENTS.md`, seção 1 | cita `docs/prints-videos/` e `docs/transcricoes/`, que não existem no repositório | Em aberto: as pastas não estão neste repositório |

## 6. O que ainda falta

1. **Checkpoint 3 (segurança):** F1, F2 e F3, BCrypt, JWT, permissões por perfil, CORS dentro da configuração de segurança, e o cliente vindo do token em vez da URL.
2. **Testes automatizados** em `src/test/`, depois da segurança.
3. **Se der tempo:** expiração de PIX e de pedidos parados (F8), cache HTTP nas imagens e rate limit (RNF-A07/A08).
4. **Entrega final:** container do frontend e implantação no servidor (RNF06).
