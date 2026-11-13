# Ace Motors — Problemas encontrados e funcionalidades pendentes

> **Escopo deste documento:** o que não funciona direito, o que está incompleto e o que deveria existir e não existe na API (`ace-motors-api`), com o motivo de cada item.
>
> **Data da varredura:** 2026-11-13, sobre o commit `7d0b1d8` (fim do checkpoint 2). O inventário completo do que funciona está em `05-funcionalidades-e-validacao.md`.
>
> **Fora do escopo:** segurança (hash de senha, JWT, permissões, um cliente acessar dados de outro). Login e recuperação de senha aparecem aqui apenas como funcionalidades que ainda não existem.

## 1. Visão geral

| Código | Item | Tipo | Prioridade |
|---|---|---|---|
| F1 | Login não existe | Funcionalidade ausente | Alta (checkpoint 3) |
| F2 | Recuperação de senha não existe | Funcionalidade ausente | Alta (checkpoint 3) |
| F3 | Troca de senha não existe | Funcionalidade ausente | Alta |
| F4 | CORS não configurado | Funcionalidade ausente | Alta (bloqueia o frontend) |
| B2 | Pedido marcado como pago sem pagamento; PIX fica preso | Defeito | Alta |
| B4 | Erro 500 sai em outro formato e com stack trace | Defeito | Média |
| B1 | Mensagem do `@Digits` com os números trocados | Defeito | Média (correção de uma linha) |
| B3 | Acentos dos dados de exemplo corrompidos ao reaplicar o seed | Defeito de procedimento | Média |
| F5 | Filtro de "tipo de tecnologia" (RF01) | Requisito a decidir | Média |
| F8 | PIX pendente não pode ser cancelado nem expira | Funcionalidade incompleta | Média |
| F9 | Dados que o frontend vai precisar e a API não entrega | Funcionalidade incompleta | Média |
| F10 | Cliente não consegue cancelar o próprio pedido | Funcionalidade ausente | Média |
| F11 | `Dockerfile` da API para a entrega (RNF06) | Funcionalidade ausente | Média (necessário na entrega final) |
| B5 | Ordenar produtos por categoria repete linhas | Defeito | Baixa |
| B6 | `cartItemIds` repetido dá erro com mensagem enganosa | Defeito | Baixa |
| B7 | Requisições simultâneas causam erros | Defeito | Baixa |
| B8 | Valor muito alto estoura a coluna no checkout | Defeito | Baixa |
| B9 | Nome repetido em categoria e produto | A decidir | Baixa |
| B10 | Pedido com total zero exige pagamento | A decidir | Baixa |
| F6 | Sem controle de estoque | A decidir | Baixa |
| F7 | Cupom sem limite por cliente nem valor mínimo | A decidir | Baixa |

## 2. Defeitos

### B1 — Mensagem do `@Digits` com os números trocados

- **O que acontece:** ao enviar um preço com três casas decimais, a resposta é "Preço deve ter no máximo **2** dígitos inteiros e **10** casas decimais". O certo seria 10 dígitos inteiros e 2 casas decimais.
- **Como reproduzir:** `POST /products` com `"price": 10.123`.
- **Motivo:** em `messages.properties`, a linha `Digits={0} deve ter no máximo {1} dígitos inteiros e {2} casas decimais` supõe que `{1}` é `integer`. O Spring entrega os argumentos da anotação em ordem alfabética do nome, então `{1}` é `fraction` e `{2}` é `integer`. É a mesma razão pela qual a linha do `Size` usa `{2}` antes de `{1}`.
- **Correção sugerida:** trocar `{1}` e `{2}` de lugar nessa linha. Afeta o preço do produto e o valor do cupom.

### B2 — Pedido marcado como pago sem pagamento; PIX fica preso

- **O que acontece:**
  1. O administrador consegue mudar um pedido de `AWAITING_PAYMENT` para `PAID` pelo `PUT /orders/{id}/status` sem existir nenhum pagamento. O pedido passa a contar nos relatórios de vendas sem registro de pagamento.
  2. Se o pedido tinha um PIX pendente, o pagamento continua `PENDING` para sempre. Tentar confirmá-lo depois devolve 400 "Mudança de status não permitida para este pedido" (o pedido tentaria ir de `PAID` para `PAID`).
- **Como reproduzir:** fazer um pedido, gerar um PIX (`POST /orders/{id}/payments`), marcar o pedido como `PAID` pelo admin e chamar `POST /payments/{id}/confirm`.
- **Motivo:** `ALLOWED_TRANSITIONS` em `OrderService` permite `AWAITING_PAYMENT → PAID` para qualquer chamada, porque a mesma regra serve à mudança automática feita pelo pagamento. O método público usado pelo administrador não diferencia os dois casos, e ao entrar em `PAID` os pagamentos pendentes não são tratados.
- **Correção sugerida:** no `changeStatus` chamado pelo administrador, recusar o status `PAID` (ele só deve acontecer por pagamento aprovado). É a opção mais simples e elimina os dois problemas.

### B3 — Acentos dos dados de exemplo corrompidos ao reaplicar o seed

- **O que acontecia:** as categorias e os produtos de exemplo saíam da API como `ElÃ©tricos`, `altÃ­ssimo`, `ParanÃ¡`. Os textos criados pela própria API saíam corretos.
- **Motivo:** o defeito não está no código Java. O passo 5 da seção 4 do `AGENTS.md` reaplica o `V4__seed_data.sql` com o cliente `mysql` de dentro do container, e esse cliente usa `latin1` por padrão (conferido: `character_set_client = latin1`). O arquivo está em UTF-8, então cada letra acentuada era gravada duas vezes codificada. O valor no banco confirmava isso: `é` estava como `C3 83 C2 A9` em vez de `C3 A9`.
- **Situação atual:** ao final desta varredura o seed foi reaplicado com `--default-character-set=utf8mb4` e os textos ficaram corretos no banco.
- **Correção sugerida:** acrescentar `--default-character-set=utf8mb4` ao comando `mysql` do passo 5 do `AGENTS.md`. Sem isso, o problema volta na próxima limpeza.
- **Observação:** em um banco novo, criado pelo Flyway, é esperado que os acentos saiam corretos, porque o Flyway lê as migrations em UTF-8. Isso não foi testado nesta varredura (o banco não foi recriado do zero).

### B4 — Erro 500 sai em outro formato e com stack trace

- **O que acontece:** qualquer erro inesperado devolve o corpo padrão do Spring (`timestamp`, `status`, `error`, `message`, `path`, `trace`), e não a lista de `userMessage`/`developerMessage` usada no resto da API. O campo `trace` traz a pilha de execução inteira.
- **Como foi reproduzido:** dois checkouts ao mesmo tempo usando o mesmo cupom. Um respondeu 201 e o outro 500 (`CannotAcquireLockException`, deadlock no MySQL). Os dados ficaram corretos: o cupom contou um uso só e o carrinho do segundo cliente foi preservado.
- **Motivo:** o `ApiExceptionHandler` não tem um tratamento genérico para `Exception`. O `trace` aparece porque o `spring-boot-devtools` liga a exibição da pilha de execução por padrão em desenvolvimento; rodando pelo `.jar`, o devtools fica desligado.
- **Correção sugerida:** adicionar um `@ExceptionHandler(Exception.class)` que devolva 500 no formato `ApiError`, com uma mensagem genérica.

### B5 — Ordenar produtos por categoria repete linhas

- **O que acontece:** `GET /products?sort=categories.name` devolve produtos repetidos (um por categoria). Na listagem resumida vieram 13 linhas para 7 produtos; na listagem completa o `totalElements` (7) não bate com as linhas geradas.
- **Motivo:** `categories` é uma coleção. Para ordenar por ela, a consulta faz um join que multiplica as linhas, e a contagem do total é feita sem esse join.
- **Correção sugerida:** baixa prioridade. O frontend só deve oferecer ordenação por nome e preço; se quiser fechar a brecha, recusar ordenação por `categories` com 400.

### B6 — `cartItemIds` repetido dá erro com mensagem enganosa

- **O que acontece:** `POST /clients/{id}/orders` com `"cartItemIds": [4, 4]` devolve 400 "Um ou mais itens informados não estão no carrinho", embora o item 4 esteja no carrinho.
- **Motivo:** `findItemsToBuy` compara a quantidade de itens encontrados (1) com o tamanho da lista recebida (2).
- **Correção sugerida:** trocar `List<Long>` por `Set<Long>` no `CheckoutRequest`, como já é feito em `categoryIds` do produto.

### B7 — Requisições simultâneas causam erros

- **Primeiro acesso ao carrinho:** quatro requisições ao mesmo tempo para um cliente sem carrinho resultaram em um 201 e três 400 "Operação não permitida". Motivo: cada uma tenta criar o carrinho e a restrição `uk_cart_client` barra as demais. O dado final fica correto.
- **Mesmo cupom em dois checkouts:** ver **B4**.
- **Avaliação:** não acontece no uso normal de um trabalho acadêmico (RNF04 não exige alta concorrência). Fica registrado só como limitação conhecida.

### B8 — Valor muito alto estoura a coluna no checkout

- **O que acontece:** o produto aceita preço de até 9.999.999.999,99 e o carrinho aceita 99 unidades. O carrinho mostra o total normalmente, mas o checkout devolve 400 "Operação não permitida" (`Out of range value for column 'subtotal'`).
- **Motivo:** as colunas de valor são `DECIMAL(12,2)`, e preço máximo × 99 não cabe nelas. A mensagem é genérica porque o erro vem do banco.
- **Correção sugerida:** baixa prioridade. Reduzir o limite do preço no `ProductRequest` (por exemplo, 8 dígitos inteiros) resolve sem mexer no banco.

### B9 — Nome repetido em categoria e produto

- **O que acontece:** é possível criar duas categorias "Voadores" ou dois produtos com o mesmo nome.
- **Motivo:** não há validação no service nem restrição única no banco.
- **A decidir:** para categoria, o nome único faz sentido (evita duas opções iguais no filtro do catálogo). Para produto, é discutível.

### B10 — Pedido com total zero exige pagamento

- **O que acontece:** com um cupom de valor fixo maior que o subtotal, o pedido sai com total R$ 0,00 e fica `AWAITING_PAYMENT`. É preciso registrar um pagamento de R$ 0,00 para ele andar.
- **A decidir:** aceitar como está, limitar o desconto, ou marcar o pedido como pago direto no checkout.

## 3. Funcionalidades ausentes ou incompletas

### F1 — Login

- **Situação:** não existe. `POST /login`, `/auth/login` e `/oauth/token` devolvem 404. O projeto não tem Spring Security nem biblioteca de JWT no `pom.xml`. As propriedades `app.jwt.*` existem, mas nada as usa.
- **Consequência:** hoje ninguém "entra" no sistema. O cliente é identificado pelo id na URL (`/clients/{id}/...`) e o administrador pelo `adminId` no corpo das mudanças de status.
- **Previsto em:** checkpoint 3 (RF02, RNF-A01, RNF-A03).

### F2 — Recuperação de senha e envio de e-mail

- **Situação:** não existe. Há apenas a entidade `PasswordRecovery` e a tabela `password_recovery`. Não há repository, service, controller nem endpoint.
- **Servidor de e-mail:** não há. O projeto não tem `spring-boot-starter-mail` nem configuração de SMTP.
- **O que o requisito pede:** o RF11 pede só a **simulação** do envio, com o token gerado e mostrado no log. O envio real por SMTP está marcado como "funcionalidade futura, apenas se houver tempo".
- **O que falta para o RF11:**
  1. endpoint para pedir a recuperação pelo e-mail, que gera o token com validade e o registra no log;
  2. endpoint para redefinir a senha com o token, que confere a validade, marca o token como usado e grava a nova senha.
- **Previsto em:** checkpoint 3.

### F3 — Troca de senha

- **Situação:** não existe. O `PUT /clients/{id}` e o `PUT /administrators/{id}` só aceitam nome e e-mail; enviar `password` devolve 400. Depois do cadastro, não há como alterar a senha.
- **Sugestão:** um endpoint próprio que receba a senha atual e a nova. Faz sentido implementar junto com o login.

### F4 — CORS

- **Situação:** a API não envia `Access-Control-Allow-Origin`. Conferido com uma requisição e um preflight `OPTIONS` vindos de `http://localhost:4200`.
- **Consequência:** o Angular roda em outra origem (porta 4200 em desenvolvimento) e o navegador vai bloquear todas as chamadas. Com `curl` e com o cliente HTTP do IntelliJ isso não aparece.
- **Observação:** no projeto de referência do professor, o CORS entra junto com a segurança. Mesmo assim, é pré-requisito para o frontend funcionar.

### F5 — Filtro de "tipo de tecnologia" (RF01)

- **Situação:** o RF01 e o RF-W01 pedem filtro por categoria, faixa de preço e **tipo de tecnologia**. O produto não tem esse campo e o filtro não existe. Os filtros atuais são nome, preço mínimo e máximo, categoria e status.
- **A decidir:**
  1. tratar "tipo de tecnologia" como categoria (por exemplo "Elétricos", "Autônomos", "Voadores") e considerar o requisito atendido pelo filtro `categoryId`; ou
  2. criar um campo próprio no produto, com migration V5 e um filtro novo.
- **Observação:** o documento de conceito descreve skates flutuantes, veículos autônomos e carros voadores, mas os dados de exemplo são carros convencionais (hipercarros, esportivos).

### F6 — Controle de estoque

- **Situação:** o produto não tem quantidade em estoque. Comprar não reduz nada, e o status `OUT_OF_STOCK` só muda quando o administrador altera à mão.
- **A decidir:** a modelagem (`04-modelagem-banco-de-dados.md`) não prevê quantidade, então o comportamento atual segue o que foi desenhado. Como são produtos de luxo sob encomenda, pode ficar assim; só precisa ser uma decisão consciente.

### F7 — Regras extras de cupom

- **Situação:** o cupom tem tipo, valor, validade, limite total de usos e ativo/inativo. Não há limite por cliente (o mesmo cliente pode usar o cupom várias vezes) nem valor mínimo de compra.
- **A decidir:** o RF10 ainda está marcado como "a confirmar". O que existe já cobre percentual, valor fixo, validade e limite de uso.

### F8 — PIX pendente não pode ser cancelado nem expira

- **Situação:** depois de gerar um PIX, qualquer outra tentativa de pagamento devolve 400 "Este pedido já tem um pagamento pendente". O cliente que desistir do PIX e quiser pagar com cartão não consegue. A única saída é o administrador cancelar o pedido inteiro.
- **Relacionado:** pedidos em `AWAITING_PAYMENT` também nunca expiram e continuam segurando o uso do cupom.
- **Sugestão:** um endpoint para cancelar o PIX pendente (o pagamento vai para `DECLINED` e libera nova tentativa).

### F9 — Dados que o frontend vai precisar e a API não entrega

| O que falta | Por que faz falta | Requisito do frontend |
|---|---|---|
| Média e quantidade de avaliações no produto (`GET /products/{id}` e `?summary`) | Para mostrar as estrelas no catálogo é preciso chamar `/products/{id}/reviews` para cada produto. | RF-W01, RF-W02 |
| Indicação de que um item do pedido já foi avaliado | O `OrderItemResponse` não traz o id da avaliação. A tela não sabe se mostra "avaliar" ou "ver avaliação" sem tentar e receber 409. | RF-W02, RF-W07 |
| Pagamentos dentro do pedido | Para mostrar a situação do pagamento no histórico é preciso uma segunda chamada (`/orders/{id}/payments`). É aceitável, mas vale saber. | RF-W07 |
| Remover a imagem de um produto | Só é possível trocar por outra. | RF-W08 |
| Consulta do pedido pela rota do cliente (`/clients/{id}/orders/{orderId}`) | Hoje o detalhe só existe em `/orders/{id}`, que é a rota administrativa. Com a segurança, o cliente vai precisar de uma rota própria ou de uma checagem de dono. | RF-W07 |

### F10 — Cliente cancelar o próprio pedido

- **Situação:** não existe. O cancelamento só acontece por `PUT /orders/{id}/status`, que exige `adminId`.
- **Sugestão:** permitir que o cliente cancele enquanto o pedido estiver `AWAITING_PAYMENT`, reaproveitando a lógica que já devolve o cupom e recusa o PIX pendente. Já estava anotado como ideia em aberto no `AGENTS.md`.

### F11 — Conteinerização da API (RNF06)

- **Situação:** o `docker-compose.yml` só sobe o MySQL. Não há `Dockerfile` para a API. O `.jar` é gerado normalmente pelo `./mvnw package`.
- **Observação:** a pasta `uploads/` vai precisar de um volume, senão as imagens se perdem quando o container for recriado.

## 4. Observações (não são defeitos)

| Código | Observação |
|---|---|
| O1 | `GET /products` devolve produtos inativos e esgotados. A vitrine do frontend precisa pedir `?status=ACTIVE`. Quando o catálogo virar rota pública, vale avaliar se produto inativo deve aparecer para quem não é administrador. |
| O2 | Cliente ou administrador com qualquer registro de histórico de status não pode mais ser excluído (400). É consequência das chaves estrangeiras e está de acordo com a regra "o certo é inativar". |
| O3 | O RNF03 fala em Postman; o projeto usa a coleção `.http` do IntelliJ. Ela cobre 75 dos 76 endpoints (falta só `GET /clients/{id}/phones/{id}`). Vale confirmar com o professor se a troca é aceita. |
| O4 | `POST /payments/{id}/confirm` funciona mesmo com o cliente inativo, enquanto criar um pagamento exige cliente ativo. Faz sentido (o dinheiro já teria sido enviado), mas é uma diferença em relação à regra geral. |
| O5 | Endereço e telefone pertencem a `Person` na modelagem, mas só existem endpoints para clientes. Administrador não tem como cadastrar os seus. |
| O6 | `POST /clients/{id}/cart/items` responde 201 com `Location` mesmo quando só soma a quantidade de um item que já existia. |
| O7 | `spring.jpa.show-sql=true` deixa o log muito extenso. É útil em desenvolvimento, mas vale desligar na entrega. |
| O8 | Testes automatizados: só existe o `contextLoads`. Está fora do escopo por enquanto, por decisão do projeto. |

## 5. Divergências entre a documentação e o código

| Onde | O que diz | O que o código faz |
|---|---|---|
| `04-modelagem-banco-de-dados.md`, Cliente | status `ativo` ou `bloqueado` | `ACTIVE` ou `INACTIVE` |
| `02-requisitos-api.md`, stack | cita Lombok entre as dependências | o projeto não usa Lombok (decisão registrada no `AGENTS.md`) |
| `04-modelagem-banco-de-dados.md`, cabeçalho | cita o arquivo `ace-motors-schema.dbml` | o arquivo não existe no repositório |
| `AGENTS.md`, seção 1 | cita `docs/prints-videos/` e `docs/transcricoes/` | as pastas não existem no repositório |
| `AGENTS.md`, seção 4 | comando de reaplicar o seed | corrompe os acentos (ver **B3**) |

## 6. Ordem sugerida de trabalho

1. **Antes da segurança (rápido):** B1, B2, B3 (ajuste no `AGENTS.md`), B4 e B6.
2. **Decisões a tomar:** F5 (tipo de tecnologia), F6 (estoque), B9 (nome único), B10 (total zero), F7 (regras de cupom).
3. **Complementos para o frontend:** F9, F10 e F8.
4. **Checkpoint 3:** F1, F2, F3 e F4, junto com BCrypt, JWT e permissões.
5. **Entrega final:** F11.
