# Ace Motors — Funcionalidades existentes e validação

> **Escopo deste documento:** inventário de tudo o que a API (`ace-motors-api`) faz hoje e a situação de cada funcionalidade.
>
> **Histórico:** a varredura inicial foi feita em 2026-11-13 sobre o commit `7d0b1d8` (fim do checkpoint 2). Este documento já reflete o estado **depois das correções** feitas em seguida.
>
> O que foi encontrado e o que foi feito em cada item está em `06-problemas-e-pendencias.md`. Os códigos entre colchetes (ex: **[B2]**, **[F1]**) apontam para lá. A prova de cada funcionalidade está em `07-checklist-de-validacao.md`.

## 1. Como a validação é feita

- O `scripts/checklist.sh` chama cada funcionalidade com `curl` e compara o status HTTP e o conteúdo da resposta com o esperado. São 312 verificações, cobrindo o caminho normal, as validações, as regras de negócio e os casos de borda.
- O script limpa o banco no início e no fim, deixando só os dados de exemplo, e grava o resultado em `07-checklist-de-validacao.md`.
- Na varredura inicial, 231 das 312 verificações passavam. Depois das correções, **312 de 312 passam**, tanto com a API rodando local quanto em container.
- Também foram conferidos: `./mvnw package` (compila, o teste `contextLoads` passa e o `.jar` é gerado) e o banco recriado do zero, com o Flyway aplicando as migrations V1 a V6.
- **Fora do escopo:** tudo o que é segurança (senha com hash, JWT, permissões por perfil, cliente acessar dados de outro cliente). Isso fica para o checkpoint 3.

**Legenda**

| Símbolo | Significado |
|---|---|
| ✅ | Funciona como esperado |
| ⚠️ | Funciona, mas com uma ressalva (ver o item indicado) |
| ❌ | Não existe |

## 2. Resumo rápido

| Pergunta | Resposta |
|---|---|
| Dá para cadastrar um cliente? | ✅ Sim (`POST /clients`). |
| Dá para logar um cliente? | ❌ Não. Fica para o checkpoint 3 **[F1]**. |
| Dá para adicionar item no carrinho? | ✅ Sim. |
| Dá para fazer um pedido? | ✅ Sim, com cupom, preço congelado e cópia do endereço. |
| Dá para pagar o pedido? | ✅ Sim, com cartão e PIX simulados. |
| O cliente consegue cancelar o próprio pedido? | ✅ Sim, enquanto o pedido aguarda pagamento. |
| Se o usuário esquecer a senha, há e-mail de redefinição? | ❌ Não. Fica para o checkpoint 3 **[F2]**. O requisito pede só a simulação do envio (token no log). |
| O cliente consegue trocar a própria senha? | ❌ Não. Fica para o checkpoint 3 **[F3]**. |
| O frontend Angular consegue chamar a API pelo navegador? | ✅ Sim, o CORS está configurado para a origem do frontend. |

**Situação por requisito funcional**

| RF | Requisito | Situação |
|---|---|---|
| RF01 | Catálogo com busca e filtros | ✅ Nome, faixa de preço, categoria e status. O tipo de tecnologia é uma categoria **[F5]**. |
| RF02 | Cadastro e autenticação de clientes | ⚠️ Cadastro ✅. Login ❌ **[F1]**. |
| RF03 | Carrinho | ✅ |
| RF04 | Checkout | ✅ (a exigência de estar autenticado depende do checkpoint 3) |
| RF05 | Cadastro, edição e remoção de produtos | ✅ |
| RF06 | Gestão de clientes | ✅ |
| RF07 | Relatórios de vendas | ✅ |
| RF08 | Histórico de pedidos do cliente | ✅ |
| RF09 | Avaliação de produtos | ✅ |
| RF10 | Cupons de desconto | ✅ |
| RF11 | Recuperação de senha | ❌ **[F2]** |
| RF12 | Múltiplos métodos de pagamento (simulados) | ✅ |

## 3. Comportamentos gerais da API

| Comportamento | Situação | Observação |
|---|---|---|
| `201 Created` + cabeçalho `Location` em todo `POST` de criação | ✅ | Checkout, pagamento e avaliação apontam para `/orders/{id}`, `/payments/{id}` e `/reviews/{id}`. |
| Erros no formato `[{"userMessage", "developerMessage"}]` | ✅ | Vale para 400, 404, 405, 409, 413, 415 e também para o 500 inesperado **[B4]**. |
| Mensagens de validação em português, uma por campo | ✅ | |
| JSON com campo desconhecido, quebrado ou vazio → 400 | ✅ | |
| Id inexistente → 404; id com letras → 400 | ✅ | |
| URL inexistente → 404; método não suportado → 405 | ✅ | |
| Paginação (`page`, `size`, `sort`) | ✅ | Resposta em `{content, page:{size, number, totalElements, totalPages}}`. |
| `?sort=` por campo inexistente → 400 | ✅ | Ordenar produtos por categoria também dá 400 **[B5]**. |
| Texto com acentos | ✅ | Inclusive nos dados de exemplo **[B3]**. |
| CORS para o frontend | ✅ | Origem configurável por `CORS_ALLOWED_ORIGINS` **[F4]**. |
| Disputa pelo mesmo registro | ⚠️ | Dois checkouts com o mesmo cupom: um passa e o outro recebe 409. Primeiro acesso simultâneo ao carrinho ainda pode dar 400 **[B7]**. |
| Build (`./mvnw package`) | ✅ | Precisa do MySQL no ar. |

## 4. Funcionalidades por área

### 4.1 Categorias

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar com paginação e filtro por nome | `GET /categories?name=` | ✅ | Busca por parte do nome, sem diferenciar maiúsculas. |
| Buscar por id | `GET /categories/{id}` | ✅ | |
| Criar e atualizar | `POST`, `PUT /categories/{id}` | ✅ | Nome único, sem diferenciar maiúsculas → 409 **[B9]**. |
| Excluir | `DELETE /categories/{id}` | ✅ | Categoria ligada a produto → 400. |
| Tipos de tecnologia | — | ✅ | São categorias: Elétricos, Autônomos, Voadores, Flutuantes **[F5]**. |

### 4.2 Produtos (catálogo e administração)

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar com filtros | `GET /products?name=&minPrice=&maxPrice=&categoryId=&status=` | ✅ | Os filtros combinam entre si e respeitam a paginação. |
| Listagem resumida para o catálogo | `GET /products?summary` | ✅ | Id, nome, preço, imagem, status, média e quantidade de avaliações. |
| Buscar por id | `GET /products/{id}` | ✅ | Traz `averageRating` e `reviewCount` **[F9]**. |
| Criar | `POST /products` | ✅ | Nasce `ACTIVE`. Categoria inexistente → 400. Preço com até 8 dígitos inteiros **[B8]**. Nome pode repetir. |
| Atualizar | `PUT /products/{id}` | ✅ | |
| Excluir | `DELETE /products/{id}` | ✅ | Produto com histórico, carrinho, favorito ou pedido → 400. A imagem é apagada junto. |
| Mudar status | `PUT /products/{id}/status` | ✅ | Grava o histórico. Mesmo status → 400. Administrador inexistente → 400. |
| Histórico de status | `GET /products/{id}/status-history` | ✅ | |
| Enviar imagem | `POST /products/{id}/image` | ✅ | Só WebP (confere os bytes). PNG renomeado → 400. Acima de 5 MB → 413. A imagem antiga é apagada ao trocar. |
| Ler imagem | `GET /uploads/products/{arquivo}` | ✅ | Sai com `Content-Type: image/webp`. |
| Remover a imagem | `DELETE /products/{id}/image` | ✅ | Apaga o arquivo e zera a URL **[F9]**. |
| Controle de estoque | — | ❌ | Por decisão: o status `OUT_OF_STOCK` é alterado pelo administrador **[F6]**. |

O `GET /products` devolve também os produtos `INACTIVE` e `OUT_OF_STOCK`. O frontend precisa pedir `?status=ACTIVE` na vitrine (ver **[O1]**).

### 4.3 Clientes

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Cadastrar | `POST /clients` | ✅ | Nome 2–150, e-mail válido, senha 8–100. A senha não volta na resposta. |
| E-mail único | — | ✅ | Vale entre clientes e administradores, sem diferenciar maiúsculas → 409. |
| Listar com filtros | `GET /clients?name=&email=&status=` | ✅ | |
| Buscar por id | `GET /clients/{id}` | ✅ | Id de administrador → 404. |
| Atualizar nome e e-mail | `PUT /clients/{id}` | ✅ | Não aceita senha. |
| Excluir | `DELETE /clients/{id}` | ✅ | Leva junto telefones, endereços, favoritos, carrinho e formas de pagamento. Com pedido ou histórico de status → 400, e nada é apagado. |
| Ativar / inativar | `PUT /clients/{id}/status` | ✅ | Grava o histórico com o administrador e o motivo. |
| Histórico de status | `GET /clients/{id}/status-history` | ✅ | |
| Login, troca e recuperação de senha | — | ❌ | Checkpoint 3 **[F1]**, **[F2]**, **[F3]**. |

**Regra do cliente inativo:** cliente `INACTIVE` recebe 400 ao favoritar, mexer no carrinho, salvar forma de pagamento, fazer pedido, pagar e avaliar. Ele ainda pode consultar os próprios dados e cadastrar endereço e telefone.

### 4.4 Administradores

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar, buscar, criar, atualizar | `/administrators` | ✅ | Mesmas validações do cliente; e-mail único → 409. |
| Excluir | `DELETE /administrators/{id}` | ✅ | Administrador que já alterou algum status → 400. |
| Login, troca e recuperação de senha | — | ❌ | Checkpoint 3. |

### 4.5 Endereços e telefones do cliente

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| CRUD de endereços | `/clients/{id}/addresses` | ✅ | UF com 2 letras maiúsculas; CEP com ou sem hífen. Endereço de outro cliente → 404. |
| Excluir endereço já usado em pedido | `DELETE` | ✅ | O endereço só é desativado: some da lista, não pode ser usado em novo pedido e o pedido antigo continua mostrando o endereço. |
| CRUD de telefones | `/clients/{id}/phones` | ✅ | Só dígitos, 10 ou 11. |

### 4.6 Favoritos

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar e buscar | `GET /clients/{id}/favorites` | ✅ | Traz o resumo do produto, com a avaliação. |
| Favoritar | `POST /clients/{id}/favorites` | ✅ | Aceita produto esgotado ou inativo (lista de desejos). Repetido → 409. |
| Remover | `DELETE /clients/{id}/favorites/{id}` | ✅ | Favorito de outro cliente → 404. |

### 4.7 Formas de pagamento salvas

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Salvar cartão de crédito ou débito | `POST /clients/{id}/payment-methods` | ✅ | Valida pelo algoritmo de Luhn; guarda só `**** 1111`. |
| Salvar chave PIX | `POST` | ✅ | Guarda a chave mascarada (`ana***com`). |
| Listar, buscar, alterar o apelido | `GET`, `PUT` | ✅ | Tentar alterar o dado do cartão → 400. |
| Excluir | `DELETE` | ✅ | Forma já usada em pagamento → 400. |

### 4.8 Carrinho

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Ver o carrinho | `GET /clients/{id}/cart` | ✅ | Criado no primeiro acesso. Mostra o preço atual, o status de cada produto e os totais. |
| Adicionar item | `POST /clients/{id}/cart/items` | ✅ | O mesmo produto soma na mesma linha. Quantidade de 1 a 99, inclusive na soma. Produto esgotado ou inativo → 400. |
| Alterar a quantidade | `PUT /clients/{id}/cart/items/{itemId}` | ✅ | Item de outro cliente → 404. |
| Remover item e esvaziar | `DELETE` | ✅ | |
| Produto que fica indisponível depois de estar no carrinho | — | ✅ | O carrinho mostra o novo status; o checkout desse item dá 400; o item pode ser removido ou deixado de fora com `cartItemIds`. |

### 4.9 Cupons

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar com filtros | `GET /coupons?code=&active=&validOn=` | ✅ | |
| Criar e atualizar | `POST`, `PUT /coupons/{id}` | ✅ | Código salvo em maiúsculas; repetido → 409; percentual acima de 100 → 400; expiração antes do início → 400. |
| Ativar / desativar | `PUT /coupons/{id}/active` | ✅ | Corpo `true` ou `false`. |
| Excluir | `DELETE /coupons/{id}` | ✅ | Cupom já usado em pedido → 400. |
| Simular o desconto | `GET /coupons/validate?code=&subtotal=` | ✅ | Não consome o uso. Informa o motivo quando o cupom não vale. |
| Limite de usos | — | ✅ | Com o limite atingido, o checkout dá 400. Cancelar o pedido devolve o uso. |
| Limite por cliente ou valor mínimo de compra | — | ❌ | Por decisão **[F7]**. |

### 4.10 Pedidos e checkout

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Finalizar a compra | `POST /clients/{id}/orders` | ✅ | Compra o carrinho inteiro ou só os itens de `cartItemIds` (id repetido conta uma vez **[B6]**). Os itens comprados saem do carrinho. |
| Validações do checkout | — | ✅ | Carrinho vazio, endereço de outro cliente ou desativado, cupom inválido, item que não é do carrinho, produto indisponível, cliente inativo: todos dão 400 e nada é gravado. |
| Cálculo dos valores | — | ✅ | Subtotal, desconto e total conferidos. Desconto fixo nunca passa do subtotal. |
| Total zero | — | ✅ | Quando o cupom cobre tudo, o pedido já sai pago **[B10]**. |
| Preço e endereço congelados | — | ✅ | Mudar o preço do produto ou o endereço depois da compra não altera o pedido. |
| Consultar pedido (administração) | `GET /orders/{id}` | ✅ | Traz itens, cupom, valores, endereço de entrega e o `reviewId` de cada item. |
| Consultar pedido (cliente) | `GET /clients/{id}/orders/{orderId}` | ✅ | Pedido de outro cliente → 404 **[F9]**. |
| Histórico de pedidos do cliente | `GET /clients/{id}/orders?status=&from=&to=` | ✅ | Mais recentes primeiro. |
| Listagem administrativa | `GET /orders?clientId=&status=&from=&to=` | ✅ | |
| Mudar status (administrador) | `PUT /orders/{id}/status` | ✅ | Respeita as transições. `PAID` não é aceito aqui: só por pagamento **[B2]**. |
| Histórico de status | `GET /orders/{id}/status-history` | ✅ | Registra "Pedido criado" e as mudanças automáticas sem administrador. |
| Cancelamento pelo administrador | `PUT /orders/{id}/status` | ✅ | Devolve o uso do cupom, estorna o pagamento aprovado (`REFUNDED`) e recusa o PIX pendente (`DECLINED`). |
| Cancelamento pelo próprio cliente | `POST /clients/{id}/orders/{orderId}/cancel` | ✅ | Só enquanto aguarda pagamento; depois → 400 **[F10]**. |
| Frete e prazo de entrega | — | ❌ | Fora dos requisitos. |

**Transições de status**

| De | Para | Resultado |
|---|---|---|
| `AWAITING_PAYMENT` | `PAID` | ✅ só por pagamento aprovado (ou total zero) |
| `AWAITING_PAYMENT` | `CANCELLED` | ✅ administrador ou o próprio cliente |
| `PAID` | `SHIPPED` | ✅ |
| `PAID` | `CANCELLED` | ✅ com estorno |
| `SHIPPED` | `DELIVERED` | ✅ |
| `PAID` | `DELIVERED` | barrado (400) |
| `SHIPPED` | `CANCELLED` | barrado (400) |
| `CANCELLED` ou `DELIVERED` | qualquer outro | barrado (400) |

### 4.11 Pagamentos (simulados)

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Pagar com cartão digitado | `POST /orders/{id}/payments` | ✅ | Número válido → `APPROVED` e pedido `PAID`. Número inválido → `DECLINED` (201, a tentativa fica registrada). |
| Pagar com cartão salvo | `POST /orders/{id}/payments` | ✅ | Cartão de outro cliente, inexistente ou de tipo diferente → 400. |
| Pagar com PIX | `POST /orders/{id}/payments` | ✅ | Fica `PENDING` com um código "copia e cola" fictício. |
| Confirmar o PIX | `POST /payments/{id}/confirm` | ✅ | → `APPROVED` e pedido `PAID`. |
| Cancelar o PIX pendente | `POST /payments/{id}/cancel` | ✅ | → `DECLINED`; libera outra forma de pagamento **[F8]**. |
| Segunda tentativa com PIX pendente | — | ✅ | 400 até o PIX ser confirmado ou cancelado. |
| Pagar pedido já pago ou cancelado | — | ✅ | 400. |
| Consultar | `GET /payments/{id}`, `GET /orders/{id}/payments` | ✅ | |
| Histórico de status | `GET /payments/{id}/status-history` | ✅ | O estorno registra o administrador que cancelou. |
| Expiração automática do PIX | — | ❌ | Não implementado **[F8]**. |

### 4.12 Avaliações

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Avaliar item de pedido entregue | `POST /order-items/{id}/review` | ✅ | Nota de 1 a 5, comentário opcional. Pedido não entregue → 400. Item já avaliado → 409. |
| Avaliações de um produto com a média | `GET /products/{id}/reviews` | ✅ | Paginado. Sem avaliações, a média vem `null`. |
| Buscar, editar, excluir | `/reviews/{id}` | ✅ | A média é recalculada depois da edição. |
| Saber se um item do pedido já foi avaliado | — | ✅ | `reviewId` em cada item do pedido **[F9]**. |

### 4.13 Relatórios de vendas

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Vendas por dia | `GET /reports/sales/by-day?from=&to=` | ✅ | Total do pedido, com desconto. |
| Vendas por produto | `GET /reports/sales/by-product` | ✅ | Soma dos itens, sem desconto. |
| Vendas por categoria | `GET /reports/sales/by-category` | ✅ | Produto com duas categorias conta nas duas. |
| Só conta pedido pago, enviado ou entregue | — | ✅ | Cancelados e aguardando pagamento ficam de fora. |
| Período padrão, período invertido, data inválida | — | ✅ | Padrão: do dia 1 do mês até hoje. Invertido ou inválido → 400. |

## 5. Requisitos não funcionais

| RNF | Requisito | Situação |
|---|---|---|
| RNF01 | API REST separada do frontend | ✅ Com CORS configurado. |
| RNF02 | Banco versionado com Flyway | ✅ V1 a V6; conferido com o banco criado do zero. |
| RNF03 | API testada e documentada com Postman | ⚠️ Usa a coleção `.http` do IntelliJ (`http/`), que cobre todos os endpoints **[O3]**. |
| RNF05 | Desenvolvimento local com MySQL no Docker | ✅ |
| RNF06 | Aplicação conteinerizada para a entrega | ⚠️ API e MySQL prontos (`docker compose --profile full up -d --build`). Falta o container do frontend, que é do outro repositório **[F11]**. |
| RNF07 | Pagamento simulado | ✅ |
| RNF-A01 a A03 | JWT, BCrypt, expiração do token | ❌ Checkpoint 3. |
| RNF-A04 a A06 | Imagem WebP, arquivo em pasta, upload multipart e leitura por URL | ✅ |
| RNF-A07 | Cache HTTP nas imagens ("se der tempo") | ❌ |
| RNF-A08 | Rate limit ("se der tempo") | ❌ |
