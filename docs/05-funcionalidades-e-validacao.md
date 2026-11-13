# Ace Motors — Funcionalidades existentes e validação

> **Escopo deste documento:** inventário de tudo o que a API (`ace-motors-api`) faz hoje e o resultado da validação de cada funcionalidade.
>
> **Data da varredura:** 2026-11-13, sobre o commit `7d0b1d8` (fim do checkpoint 2).
>
> Os problemas encontrados e as funcionalidades que faltam estão detalhados em `06-problemas-e-pendencias.md`. Os códigos entre colchetes (ex: **[B2]**, **[F1]**) apontam para os itens daquele documento.

## 1. Como a validação foi feita

- O banco MySQL foi iniciado pelo `docker compose` e a API pelo `./mvnw spring-boot:run`.
- Cada endpoint foi chamado com `curl`, comparando o status HTTP esperado com o obtido e conferindo o corpo da resposta. Foram mais de 350 requisições, cobrindo o caminho normal, as validações, as regras de negócio e casos de borda.
- Os valores calculados (totais de pedido, descontos, relatórios) foram conferidos à mão contra os dados gravados no banco.
- O `./mvnw package` foi executado: compila, o teste `contextLoads` passa e o `.jar` é gerado.
- Nenhum código foi alterado. Ao final, o banco voltou a ter só os dados de exemplo (V4) e a pasta `uploads/` foi apagada.
- **Fora do escopo desta varredura:** tudo o que é segurança (senha com hash, JWT, permissões por perfil, cliente acessar dados de outro cliente). Isso fica para o checkpoint 3.

**Legenda**

| Símbolo | Significado |
|---|---|
| ✅ | Funciona como esperado |
| ⚠️ | Funciona, mas com uma ressalva (ver o item indicado) |
| ❌ | Não existe ou não funciona |

## 2. Resumo rápido

| Pergunta | Resposta |
|---|---|
| Dá para cadastrar um cliente? | ✅ Sim (`POST /clients`). |
| Dá para logar um cliente? | ❌ Não. Não existe nenhum endpoint de login **[F1]**. |
| Dá para adicionar item no carrinho? | ✅ Sim. |
| Dá para fazer um pedido? | ✅ Sim, com cupom, preço congelado e cópia do endereço. |
| Dá para pagar o pedido? | ✅ Sim, com cartão e PIX simulados. Há um problema quando o admin marca o pedido como pago à mão **[B2]**. |
| Se o usuário esquecer a senha, há e-mail de redefinição? | ❌ Não. Não existe fluxo de recuperação de senha nem servidor de e-mail **[F2]**. |
| O cliente consegue trocar a própria senha? | ❌ Não existe endpoint **[F3]**. |
| O frontend Angular consegue chamar a API pelo navegador? | ❌ Ainda não: a API não envia os cabeçalhos de CORS **[F4]**. |

**Situação por requisito funcional**

| RF | Requisito | Situação |
|---|---|---|
| RF01 | Catálogo com busca e filtros | ⚠️ Nome, preço, categoria e status funcionam. Não há filtro de "tipo de tecnologia" **[F5]**. |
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
| RF12 | Múltiplos métodos de pagamento (simulados) | ⚠️ Funciona; ver **[B2]** e **[F8]**. |

## 3. Comportamentos gerais da API

| Comportamento | Situação | Observação |
|---|---|---|
| `201 Created` + cabeçalho `Location` em todo `POST` de criação | ✅ | Checkout, pagamento e avaliação apontam para `/orders/{id}`, `/payments/{id}` e `/reviews/{id}`. |
| Erros no formato `[{"userMessage", "developerMessage"}]` | ⚠️ | Vale para 400, 404, 405, 409, 413 e 415. O erro 500 sai em outro formato **[B4]**. |
| Mensagens de validação em português, uma por campo | ⚠️ | A mensagem do `@Digits` sai com os números trocados **[B1]**. |
| JSON com campo desconhecido → 400 | ✅ | |
| JSON quebrado, corpo vazio ou de tipo errado → 400 | ✅ | |
| Id inexistente → 404; id com letras → 400 | ✅ | |
| URL inexistente → 404; método não suportado → 405 | ✅ | |
| Paginação (`page`, `size`, `sort`) | ✅ | Resposta em `{content, page:{size, number, totalElements, totalPages}}`. Valores negativos voltam ao padrão. |
| `?sort=` por campo inexistente → 400 | ✅ | |
| `?sort=categories.name` em produtos | ⚠️ | Repete produtos e erra o total **[B5]**. |
| Texto com acentos gravado pela API | ✅ | |
| Texto com acentos dos dados de exemplo | ⚠️ | Estava corrompido no banco por causa do modo de reaplicar o seed **[B3]**. Já corrigido no banco. |
| Build (`./mvnw package`) | ✅ | Precisa do MySQL no ar. |

## 4. Funcionalidades por área

### 4.1 Categorias

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar com paginação e filtro por nome | `GET /categories?name=` | ✅ | Busca por parte do nome, sem diferenciar maiúsculas. |
| Buscar por id | `GET /categories/{id}` | ✅ | |
| Criar | `POST /categories` | ⚠️ | Aceita duas categorias com o mesmo nome **[B9]**. |
| Atualizar | `PUT /categories/{id}` | ✅ | |
| Excluir | `DELETE /categories/{id}` | ✅ | Categoria ligada a produto → 400. |

### 4.2 Produtos (catálogo e administração)

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar com filtros | `GET /products?name=&minPrice=&maxPrice=&categoryId=&status=` | ✅ | Os filtros combinam entre si e respeitam a paginação. |
| Listagem resumida para o catálogo | `GET /products?summary` | ✅ | Devolve id, nome, preço, imagem e status. |
| Buscar por id | `GET /products/{id}` | ✅ | Não traz a média das avaliações **[F9]**. |
| Criar | `POST /products` | ⚠️ | Nasce `ACTIVE`. Categoria inexistente → 400. Aceita nome repetido **[B9]**. |
| Atualizar | `PUT /products/{id}` | ✅ | |
| Excluir | `DELETE /products/{id}` | ✅ | Produto com histórico, carrinho, favorito ou pedido → 400. A imagem é apagada junto. |
| Mudar status | `PUT /products/{id}/status` | ✅ | Grava o histórico. Mesmo status → 400. Administrador inexistente → 400. |
| Histórico de status | `GET /products/{id}/status-history` | ✅ | |
| Enviar imagem | `POST /products/{id}/image` | ✅ | Só WebP (confere os bytes). PNG renomeado e arquivo vazio → 400. Acima de 5 MB → 413. A imagem antiga é apagada ao trocar. |
| Ler imagem | `GET /uploads/products/{arquivo}` | ✅ | Sai com `Content-Type: image/webp`. Tentativas de sair da pasta (`../`) são barradas. |
| Remover a imagem de um produto | — | ❌ | Só é possível trocar, não remover **[F9]**. |
| Controle de estoque | — | ❌ | Não há quantidade em estoque; o status `OUT_OF_STOCK` é manual **[F6]**. |

O `GET /products` devolve também os produtos `INACTIVE` e `OUT_OF_STOCK`. O frontend precisa pedir `?status=ACTIVE` na vitrine (ver **[O1]**).

### 4.3 Clientes

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Cadastrar | `POST /clients` | ✅ | Nome 2–150, e-mail válido, senha 8–100. A senha não volta na resposta. |
| E-mail único | — | ✅ | Vale entre clientes e administradores, sem diferenciar maiúsculas → 409. |
| Listar com filtros | `GET /clients?name=&email=&status=` | ✅ | |
| Buscar por id | `GET /clients/{id}` | ✅ | Id de administrador → 404. |
| Atualizar nome e e-mail | `PUT /clients/{id}` | ✅ | Não aceita senha. |
| Excluir | `DELETE /clients/{id}` | ✅ | Leva junto telefones, endereços, favoritos, carrinho e formas de pagamento. Com pedido ou histórico de status → 400, e nada é apagado (conferido). |
| Ativar / inativar | `PUT /clients/{id}/status` | ✅ | Grava o histórico com o administrador e o motivo. |
| Histórico de status | `GET /clients/{id}/status-history` | ✅ | |
| Login | — | ❌ | **[F1]** |
| Trocar a senha | — | ❌ | **[F3]** |
| Recuperar a senha | — | ❌ | **[F2]** |

**Regra do cliente inativo** (conferida em todos os pontos): cliente `INACTIVE` recebe 400 ao favoritar, mexer no carrinho, salvar forma de pagamento, fazer pedido, pagar e avaliar. Ele ainda pode consultar os próprios dados e cadastrar endereço e telefone.

### 4.4 Administradores

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar, buscar, criar, atualizar | `/administrators` | ✅ | Mesmas validações do cliente; e-mail único → 409. |
| Excluir | `DELETE /administrators/{id}` | ✅ | Administrador que já alterou algum status → 400. |
| Login, troca e recuperação de senha | — | ❌ | **[F1]**, **[F2]**, **[F3]** |

### 4.5 Endereços e telefones do cliente

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| CRUD de endereços | `/clients/{id}/addresses` | ✅ | UF com 2 letras maiúsculas; CEP com ou sem hífen. |
| Endereço de outro cliente | — | ✅ | 404. |
| Excluir endereço já usado em pedido | `DELETE` | ✅ | O endereço só é desativado: some da lista, não pode ser usado em novo pedido e o pedido antigo continua mostrando o endereço. |
| CRUD de telefones | `/clients/{id}/phones` | ✅ | Só dígitos, 10 ou 11. Aceita o mesmo número duas vezes. |

### 4.6 Favoritos

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar e buscar | `GET /clients/{id}/favorites` | ✅ | Traz o resumo do produto. |
| Favoritar | `POST /clients/{id}/favorites` | ✅ | Aceita produto esgotado ou inativo (lista de desejos). Repetido → 409. Produto inexistente → 404. |
| Remover | `DELETE /clients/{id}/favorites/{id}` | ✅ | Favorito de outro cliente → 404. |

### 4.7 Formas de pagamento salvas

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Salvar cartão de crédito ou débito | `POST /clients/{id}/payment-methods` | ✅ | Valida pelo algoritmo de Luhn; guarda só `**** 1111`. Número inválido → 400. |
| Salvar chave PIX | `POST` | ✅ | Guarda a chave mascarada (`ana***com`). |
| Listar e buscar | `GET` | ✅ | |
| Alterar o apelido | `PUT` | ✅ | Tentar alterar o dado do cartão → 400. |
| Excluir | `DELETE` | ✅ | Forma já usada em pagamento → 400. |

### 4.8 Carrinho

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Ver o carrinho | `GET /clients/{id}/cart` | ✅ | Criado no primeiro acesso. Mostra o preço atual, o status de cada produto, a quantidade total e o valor total. |
| Adicionar item | `POST /clients/{id}/cart/items` | ✅ | O mesmo produto soma na mesma linha. Quantidade de 1 a 99, inclusive na soma. |
| Produto esgotado ou inativo | — | ✅ | 400 ao adicionar. |
| Alterar a quantidade | `PUT /clients/{id}/cart/items/{itemId}` | ✅ | Item de outro cliente → 404. |
| Remover item | `DELETE /clients/{id}/cart/items/{itemId}` | ✅ | |
| Esvaziar | `DELETE /clients/{id}/cart` | ✅ | |
| Produto que fica indisponível depois de estar no carrinho | — | ✅ | O carrinho mostra o novo status; o checkout desse item dá 400; o item pode ser removido ou deixado de fora com `cartItemIds`. |

### 4.9 Cupons

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Listar com filtros | `GET /coupons?code=&active=&validOn=` | ✅ | |
| Criar e atualizar | `POST`, `PUT /coupons/{id}` | ✅ | Código salvo em maiúsculas; repetido → 409; percentual acima de 100 → 400; expiração antes do início → 400. |
| Ativar / desativar | `PUT /coupons/{id}/active` | ✅ | Corpo `true` ou `false`. |
| Excluir | `DELETE /coupons/{id}` | ✅ | Cupom já usado em pedido → 400. |
| Simular o desconto | `GET /coupons/validate?code=&subtotal=` | ✅ | Não consome o uso. Informa o motivo quando o cupom está expirado, desativado, ainda não iniciado, esgotado ou não existe. |
| Limite de usos | — | ✅ | Com o limite atingido, o checkout dá 400. Cancelar o pedido devolve o uso. |
| Limite por cliente ou valor mínimo de compra | — | ❌ | Não existe **[F7]**. |

### 4.10 Pedidos e checkout

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Finalizar a compra | `POST /clients/{id}/orders` | ✅ | Compra o carrinho inteiro ou só os itens de `cartItemIds`. Os itens comprados saem do carrinho. |
| Validações do checkout | — | ✅ | Carrinho vazio, endereço de outro cliente ou desativado, cupom inválido, item que não é do carrinho, produto indisponível, cliente inativo: todos dão 400 e nada é gravado. |
| `cartItemIds` com id repetido | — | ⚠️ | Dá 400 com uma mensagem que não explica o motivo **[B6]**. |
| Cálculo dos valores | — | ✅ | Conferido: subtotal 1.790.000,00 com `ACE10` → desconto 179.000,00 e total 1.611.000,00. Desconto fixo nunca passa do subtotal. |
| Preço congelado | — | ✅ | O preço do produto foi alterado depois da compra e o pedido manteve o valor original. |
| Endereço congelado | — | ✅ | O endereço foi editado e depois excluído; o pedido manteve o texto original. |
| Consultar pedido | `GET /orders/{id}` | ✅ | Traz itens, cupom, valores e endereço de entrega. |
| Histórico de pedidos do cliente | `GET /clients/{id}/orders?status=&from=&to=` | ✅ | Mais recentes primeiro. Um `clientId` na URL não troca o cliente. |
| Listagem administrativa | `GET /orders?clientId=&status=&from=&to=` | ✅ | |
| Mudar status | `PUT /orders/{id}/status` | ⚠️ | As transições são respeitadas. O admin consegue marcar `PAID` sem pagamento **[B2]**. |
| Histórico de status | `GET /orders/{id}/status-history` | ✅ | Registra "Pedido criado" e as mudanças automáticas sem administrador. |
| Cancelamento pelo administrador | `PUT /orders/{id}/status` | ✅ | Devolve o uso do cupom, estorna o pagamento aprovado (`REFUNDED`) e recusa o PIX pendente (`DECLINED`). |
| Cancelamento pelo próprio cliente | — | ❌ | Não existe **[F10]**. |
| Frete e prazo de entrega | — | ❌ | Não existe (fora dos requisitos). |

**Transições de status conferidas**

| De | Para | Resultado |
|---|---|---|
| `AWAITING_PAYMENT` | `PAID` (por pagamento aprovado) | ✅ automático |
| `AWAITING_PAYMENT` | `CANCELLED` | ✅ |
| `PAID` | `SHIPPED` | ✅ |
| `PAID` | `CANCELLED` | ✅ com estorno |
| `SHIPPED` | `DELIVERED` | ✅ |
| `PAID` | `DELIVERED` | ✅ barrado (400) |
| `SHIPPED` | `CANCELLED` | ✅ barrado (400) |
| `CANCELLED` | qualquer outro | ✅ barrado (400) |
| `DELIVERED` | qualquer outro | ✅ barrado (400) |

### 4.11 Pagamentos (simulados)

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Pagar com cartão digitado | `POST /orders/{id}/payments` | ✅ | Número válido → `APPROVED` e pedido `PAID`. Número inválido → `DECLINED` (201, a tentativa fica registrada) e o pedido continua aguardando. |
| Pagar com cartão salvo | `POST /orders/{id}/payments` | ✅ | Cartão de outro cliente, inexistente ou de tipo diferente → 400. |
| Pagar com PIX | `POST /orders/{id}/payments` | ✅ | Fica `PENDING` com um código "copia e cola" fictício. |
| Confirmar o PIX | `POST /payments/{id}/confirm` | ⚠️ | → `APPROVED` e pedido `PAID`. Falha se o admin já marcou o pedido como pago **[B2]**. |
| Nova tentativa depois de recusado | — | ✅ | |
| Segunda tentativa com PIX pendente | — | ⚠️ | 400. Não há como desistir do PIX e pagar com cartão **[F8]**. |
| Pagar pedido já pago ou cancelado | — | ✅ | 400. |
| Consultar | `GET /payments/{id}`, `GET /orders/{id}/payments` | ✅ | |
| Histórico de status | `GET /payments/{id}/status-history` | ✅ | O estorno registra o administrador que cancelou. |
| Pedido com total R$ 0,00 | — | ⚠️ | Continua exigindo um pagamento de R$ 0,00 **[B10]**. |

### 4.12 Avaliações

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Avaliar item de pedido entregue | `POST /order-items/{id}/review` | ✅ | Nota de 1 a 5, comentário opcional. |
| Pedido ainda não entregue | — | ✅ | 400. |
| Avaliar o mesmo item duas vezes | — | ✅ | 409. |
| Avaliações de um produto com a média | `GET /products/{id}/reviews` | ✅ | Paginado. Sem avaliações, a média vem `null`. |
| Buscar, editar, excluir | `/reviews/{id}` | ✅ | A média é recalculada depois da edição. |
| Saber se um item do pedido já foi avaliado | — | ❌ | O pedido não informa isso **[F9]**. |

### 4.13 Relatórios de vendas

| Funcionalidade | Endpoint | Situação | Observação |
|---|---|---|---|
| Vendas por dia | `GET /reports/sales/by-day?from=&to=` | ✅ | Conferido: 3 pedidos, total 3.251.000,00 (com desconto). |
| Vendas por produto | `GET /reports/sales/by-product` | ✅ | Conferido: quantidades e somas batem com os itens. |
| Vendas por categoria | `GET /reports/sales/by-category` | ✅ | Produto com duas categorias conta nas duas. |
| Só conta pedido pago, enviado ou entregue | — | ✅ | Pedidos cancelados e aguardando pagamento ficaram de fora. |
| Período padrão, período invertido, data inválida | — | ✅ | Padrão: do dia 1 do mês até hoje. Invertido ou inválido → 400. |

## 5. Requisitos não funcionais

| RNF | Requisito | Situação |
|---|---|---|
| RNF01 | API REST separada do frontend | ⚠️ A API existe; falta o CORS para o navegador aceitar **[F4]**. |
| RNF02 | Banco versionado com Flyway | ✅ V1 a V4 aplicadas; `ddl-auto=validate`. |
| RNF03 | API testada e documentada com Postman | ⚠️ Foi usada a coleção `.http` do IntelliJ (`http/`), que cobre 75 dos 76 endpoints **[O3]**. |
| RNF05 | Desenvolvimento local com MySQL no Docker | ✅ |
| RNF06 | Aplicação conteinerizada para a entrega | ❌ Só o MySQL está no `docker-compose`; não há `Dockerfile` da API **[F11]**. |
| RNF07 | Pagamento simulado | ✅ |
| RNF-A01 a A03 | JWT, BCrypt, expiração do token | ❌ Checkpoint 3 (fora desta varredura). |
| RNF-A04 | Imagem em WebP | ✅ |
| RNF-A05 | Arquivo em pasta, banco guarda só a URL | ✅ |
| RNF-A06 | Upload por multipart, leitura por URL estática | ✅ |
| RNF-A07 | Cache HTTP nas imagens ("se der tempo") | ❌ Sem `Cache-Control`. |
| RNF-A08 | Rate limit ("se der tempo") | ❌ |
