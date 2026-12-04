# Auditoria de lógica: Fase 2 (achados de requisitos)

Data: 2026-11-30. Commit `cf622f8`. Base: `dominio.md` (Fase 1), `../docs/00–08` (inclusive as versões apagadas do git), `CLAUDE.md`, `README.md` e o código. Nenhum teste foi escrito e nada foi alterado.

**Tipos:** LACUNA (nada define) · REGRA FRACA (definida, mas abusável ou injusta) · CONTRADIÇÃO (documento × código × domínio) · DECISÃO A CONFIRMAR (trade-off legítimo que o dono precisa assumir).
**Impacto:** Alto = dinheiro, acesso indevido ou obrigação legal; Médio = abuso possível ou dado pessoal exposto; Baixo = consistência, UX ou ambiente.
**Evidência:** "código" = lido no fonte; "hipótese" = depende de execução e será provado na Fase 4 (família indicada).

Ordenados por impacto.

---

## Alto

### A-01 · Administrador não tem ciclo de vida nem papéis · LACUNA · Alto
- **Problema:** `Administrator` não tem status. Para tirar o acesso só existe `DELETE /administrators/{id}`, que o banco **recusa** se o admin já registrou qualquer mudança de status (FK dos históricos). Nenhum endpoint troca a senha de outro admin ou revoga as sessões dele. Todo admin recebe as mesmas 17 permissões e **qualquer admin cria e exclui outros admins**. Ao ser excluído, o access token dele continua valendo até 15 min.
- **Dano:** um funcionário demitido que já mudou o status de um pedido não pode ser removido: continua com acesso total (estornar pedidos pagos, criar cupom de 100%, criar outro admin para si). Um único admin comprometido cria admins paralelos.
- **Evidência:** código (`AdministratorService`, `AppUserDetailsService.toAppUser` só trata `Client`, V1 FKs `changed_by_id`).
- **Recomendação:** status do administrador (`ACTIVE`/`DISABLED`) com desativação que revoga as sessões e é conferida no login e no refresh; exclusão lógica no lugar da física. Separar ao menos "super administrador" (gerencia admins) de "administrador".
- **Alternativa:** manter tudo igual e permitir só a desativação (sem papéis).

### A-02 · Pedido aguardando pagamento nunca expira · REGRA FRACA · Alto
- **Problema:** `AWAITING_PAYMENT` dura para sempre (F8 deixou a expiração como opcional). Enquanto isso o pedido segura o uso do cupom e o preço congelado. Não há limite de usos por cliente (F7).
- **Dano:** (1) um cliente faz N checkouts com um cupom como o `ACE10` e esgota o cupom para todos sem pagar nada; cancela depois, quando quiser. (2) O cliente "trava" hoje o preço de um carro de R$ 5 milhões, o admin sobe o preço para R$ 6 milhões, e o cliente paga meses depois pelo preço antigo. (3) Pedido de cliente bloqueado fica preso: ele não pode pagar (`findActive`) nem o sistema cancela.
- **Evidência:** código (`OrderService`, `PaymentService.pay` não confere a idade do pedido) + doc 06 F8.
- **Recomendação:** prazo de pagamento (ex.: 48 h, configurável) com job que cancela pela mesma rotina de cancelamento (devolve cupom, recusa PIX); limite de pedidos `AWAITING_PAYMENT` simultâneos por cliente (ex.: 3); reavaliar limite de 1 uso por cliente nos cupons.
- **Alternativa:** só o prazo (sem limite por cliente).

### A-03 · O próprio cliente confirma o PIX · DECISÃO A CONFIRMAR · Alto
- **Problema:** `POST /me/payments/{id}/confirm` é chamado pelo cliente, e é isso que leva o pedido a `PAID`. Na vida real quem confirma é o banco. Também funciona com o cliente inativo (O4).
- **Dano:** qualquer cliente marca o próprio pedido como pago sem pagar; o admin envia o produto. Aceitável só porque o pagamento é simulado (RNF07), mas o frontend e a documentação passam a tratar isso como fluxo normal.
- **Evidência:** código (`PaymentService.confirmPix`, rota em `/me/**`).
- **Recomendação:** mover a confirmação para um ator "banco": endpoint protegido por segredo próprio (simula o webhook) ou endpoint de administrador; o cliente só consulta o status.
- **Alternativa:** manter, documentando no README e no Swagger que é um atalho da simulação.

### A-04 · Concorrência sem proteção explícita · CONTRADIÇÃO · Alto
- **Problema:** o doc 06 (B7) diz que "os dados sempre ficaram corretos". O código não tem `@Version`, `@Lock` nem `FOR UPDATE` em nenhum lugar: cupom (`currentUsage + 1`), pagamento (checa status e depois grava) e cancelamento são "lê e depois grava". O 409 observado em B7 provavelmente vem de **deadlock do InnoDB** causado pelo lock que a FK pega na linha do cupom/pedido, ou seja, proteção por acaso, dependente do motor e da ordem das gravações do Hibernate.
- **Dano (hipóteses):** dois cliques em "pagar com PIX" criam **dois PIX pendentes** (só INSERTs, sem deadlock para barrar); confirmar o mesmo PIX duas vezes gera histórico duplicado; cancelar enquanto paga pode deixar pedido `CANCELLED` com pagamento `APPROVED` sem estorno; cancelamento simultâneo a um checkout pode perder um decremento do cupom.
- **Evidência:** código + hipótese (Fase 4, família E, MySQL 8.4 com N ≥ 10 threads).
- **Recomendação:** `@Version` em `Orders`, `Payment` e `Coupon` (409 já tratado); incremento do cupom atômico (`UPDATE ... SET current_usage = current_usage + 1 WHERE id = ? AND current_usage < max_usage`); unicidade de PIX pendente garantida no banco.
- **Alternativa:** lock pessimista (`@Lock(PESSIMISTIC_WRITE)`) só no pedido ao pagar/cancelar e no cupom.

### A-05 · Estoque manual permite vender a mesma peça duas vezes · DECISÃO A CONFIRMAR · Alto
- **Problema:** F6 decidiu "estoque manual" (sem quantidade). Num catálogo de luxo com peças únicas ou séries limitadas, nada impede vários clientes de comprar e pagar o mesmo item até o admin marcar `OUT_OF_STOCK`.
- **Dano:** três clientes pagam R$ 8 milhões pelo único skate flutuante; dois precisam de estorno manual e reclamam.
- **Evidência:** código + doc 06 F6.
- **Recomendação:** quantidade opcional no produto (nula = sem controle), baixada no pagamento aprovado (ou reservada no checkout, junto com o prazo da A-02), com `OUT_OF_STOCK` automático ao zerar.
- **Alternativa:** manter manual e registrar a limitação no README.

## Médio

### A-06 · Avaliação pública expõe nome completo e id de quem comprou · REGRA FRACA · Médio
- **Problema:** `GET /reviews/{id}` e `GET /products/{id}/reviews` são públicos e devolvem `clientName` (nome completo) e `clientId`.
- **Dano:** qualquer visitante descobre que "Fulano de Tal" comprou um carro voador de R$ 9 milhões (risco de segurança pessoal para o público-alvo); o `clientId` sequencial ajuda a enumerar clientes. Contraria a minimização da LGPD.
- **Evidência:** código (`ReviewResponse`).
- **Recomendação:** no público, só o primeiro nome + inicial ("Ana S."), sem `clientId`; nome completo só para o admin.
- **Alternativa:** avaliação anônima por padrão, com opção do cliente de mostrar o nome.

### A-07 · Troca de e-mail sem senha nem confirmação · REGRA FRACA · Médio
- **Problema:** `PUT /me` troca o e-mail (que é o login) só com o access token: não pede a senha atual, não confirma o novo endereço, não avisa o antigo e não encerra as outras sessões.
- **Dano:** quem pegar um access token (15 min) troca o e-mail para o dele, pede a recuperação de senha e toma a conta de vez; o dono não é avisado. Vale também para administradores.
- **Evidência:** código (`ClientService.update`, `AdministratorService`/`MeController.update`).
- **Recomendação:** exigir `currentPassword` para mudar o e-mail; avisar o e-mail antigo; revogar as outras sessões.
- **Alternativa:** confirmação por link enviado ao novo e-mail antes de efetivar.

### A-08 · O administrador consegue anular o pedido de exclusão do titular · CONTRADIÇÃO · Médio
- **Problema:** o doc 05 (4.15) e o código dizem que `INACTIVE` é do próprio cliente, mas `PUT /clients/{id}/status` aceita `ACTIVE` em conta `INACTIVE` (reativa contra a vontade do cliente e zera `deactivatedAt`) e `BLOCKED` em conta `INACTIVE` (o job só anonimiza `INACTIVE`, então ela **nunca** é anonimizada). E o cliente bloqueado não pode pedir a exclusão (`DELETE /me` exige `ACTIVE`).
- **Dano:** o direito de eliminação (LGPD art. 18) depende do admin; um bloqueio por fraude mantém dados pessoais para sempre sem prazo definido.
- **Evidência:** código (`ClientService.changeStatus`, `AccountService.deactivate`, `findExpiredIds`).
- **Recomendação:** recusar mudanças do admin em conta `INACTIVE` (400); definir que conta bloqueada também tem prazo de retenção (ex.: anonimizada N dias depois do bloqueio, salvo pendência) ou que pode pedir a exclusão.
- **Alternativa:** permitir o bloqueio de conta inativa, mas o job anonimizar também `BLOCKED` com `deactivatedAt` vencido.

### A-09 · Não há arrependimento, devolução nem extravio · LACUNA · Médio
- **Problema:** depois de pago, o cliente não cancela (só o admin, e só até `PAID`). Não existe transição para devolução depois de `SHIPPED`/`DELIVERED`, nem para extravio ou recusa na entrega.
- **Dano:** o CDC (art. 49) dá 7 dias de arrependimento em compra on-line a partir do recebimento; a API não tem como registrar isso nem estornar. Um pedido extraviado fica `SHIPPED` para sempre.
- **Evidência:** código (`ALLOWED_TRANSITIONS`) + docs 04/05.
- **Recomendação:** status `RETURN_REQUESTED`/`RETURNED` (com estorno) a partir de `DELIVERED` dentro de 7 dias, e `SHIPPED → CANCELLED` pelo admin para extravio. O cliente pede; o admin aprova.
- **Alternativa:** registrar como fora do escopo no README (trabalho acadêmico).

### A-10 · O preço pode mudar entre o carrinho e o checkout sem aviso · REGRA FRACA · Médio
- **Problema:** o carrinho mostra o preço atual; o checkout cobra o preço do momento, sem conferir o que o cliente viu.
- **Dano:** o admin corrige um preço de R$ 1,2 milhão para R$ 1,5 milhão enquanto o cliente está no checkout; o pedido nasce R$ 300 mil mais caro e o cliente só percebe na hora de pagar (ou não percebe, se usar cartão salvo).
- **Evidência:** código (`OrderService.checkout`).
- **Recomendação:** `expectedTotal` opcional no `CheckoutRequest`; se diferente do calculado, 409 `order.price-changed` com o total novo.
- **Alternativa:** manter, já que o pagamento é um passo separado e o pedido pode ser cancelado em `AWAITING_PAYMENT`.

### A-11 · Limite de login contornável e usável para travar contas de terceiros · REGRA FRACA · Médio
- **Problema:** o limite é por IP + e-mail, em memória. Com o padrão `FORWARD_HEADERS_STRATEGY=none` atrás do Nginx (RNF06), todos os usuários têm o IP do proxy. Senha "espalhada" (uma senha contra muitos e-mails) não tem limite. Cadastro, `GET /me/coupons/validate` e o profile `basic-security` não têm limite nenhum.
- **Dano:** atrás do proxy, qualquer pessoa trava o login de qualquer cliente por 15 min com 5 tentativas (negação de serviço dirigida); com `native` mal configurado, `X-Forwarded-For` forjado troca o IP a cada tentativa. Códigos de cupom curtos podem ser descobertos por força bruta.
- **Evidência:** código (`TokenController` usa `getRemoteAddr`, `LoginAttemptService`) + `.env.example`/README.
- **Recomendação:** limite também por e-mail (independente de IP, com atraso progressivo em vez de bloqueio duro) e por IP (todas as contas); documentar `FORWARD_HEADERS_STRATEGY=native` como obrigatório na entrega, com o Nginx sobrescrevendo `X-Forwarded-For`; limite simples na validação de cupom.
- **Alternativa:** só documentar a configuração do proxy.

### A-12 · Relatório usa a data do pedido, e cancelamentos reescrevem meses fechados · DECISÃO A CONFIRMAR · Médio
- **Problema:** a venda entra no dia em que o pedido foi **criado**, não no dia em que foi paga; um pedido pago e depois cancelado some do relatório do período original.
- **Dano:** pedido criado em 30/11 e pago em 02/12 aparece em novembro (depois de novembro "fechado"); o estorno em janeiro de uma venda de novembro muda o relatório de novembro já apresentado.
- **Evidência:** código (`SalesReportRepository.soldBetween`).
- **Recomendação:** contar pela data da aprovação do pagamento (ou da mudança para `PAID`) e mostrar estornos como linha negativa na data do estorno.
- **Alternativa:** manter pela data do pedido e escrever isso no Swagger do relatório.

### A-13 · Link de recuperação de senha vai para o log quando o e-mail está desligado · DECISÃO A CONFIRMAR · Médio
- **Problema:** com `MAIL_ENABLED=false` (padrão), o link com o token válido é escrito no log da API.
- **Dano:** em produção com e-mail desligado, quem lê os logs (ou um agregador de logs) redefine a senha de qualquer conta que pediu recuperação, inclusive de administradores.
- **Evidência:** código/doc (`MailService`, README).
- **Recomendação:** na entrega, exigir `MAIL_ENABLED=true` ou recusar `POST /auth/password-recovery` quando o e-mail estiver desligado fora do ambiente de desenvolvimento.
- **Alternativa:** manter, documentando que o modo log é só para desenvolvimento.

## Baixo

### A-14 · Cadastro revela se o e-mail existe · CONTRADIÇÃO · Baixo
- **Problema:** login e recuperação escondem a existência da conta, mas `POST /auth/register` responde 409 `email.already-in-use`.
- **Dano:** o cuidado do login não protege: qualquer um descobre se um e-mail é cliente da loja (alvo para phishing).
- **Recomendação:** aceitar e documentar (a maioria das lojas faz assim) **ou** cadastro com confirmação por e-mail, sempre 201/202.
- **Evidência:** código.

### A-15 · Avaliação removida pela moderação pode ser publicada de novo · REGRA FRACA · Baixo
- **Problema:** `DELETE /reviews/{id}` apaga a linha; a regra "uma por item" consulta só a existência, então o autor publica de novo na hora. Não fica registro de quem moderou nem por quê.
- **Recomendação:** exclusão lógica (`removedAt`, `removedBy`, motivo); avaliação removida conta como "já avaliado".
- **Evidência:** código (`ReviewService`).

### A-16 · O total do pedido ainda pode estourar a coluna · CONTRADIÇÃO · Baixo
- **Problema:** o doc 06 (B8) diz que "o pior caso cabe na coluna", mas o limite vale por linha: 99 × R$ 99.999.999,99 ≈ R$ 9,9 bilhões por item, e `DECIMAL(12,2)` vai até R$ 9.999.999.999,99. Dois itens caros no carrinho estouram o subtotal.
- **Dano:** o checkout falha com 400 genérico em vez de uma mensagem clara.
- **Recomendação:** validar um teto de valor do pedido no checkout com mensagem própria.
- **Evidência:** código + hipótese (família C).

### A-17 · Pagamento simulado aprova demais · DECISÃO A CONFIRMAR · Baixo
- **Problema:** cartão salvo é sempre aprovado; cartão digitado só passa pelo algoritmo de Luhn (sem validade nem CVV); qualquer número de teste (`4111...`) aprova R$ 99 milhões.
- **Recomendação:** manter (RNF07 pede simulação), mas documentar no Swagger; opcionalmente recusar cartões com final específico para simular recusa.
- **Evidência:** código.

### A-18 · Catálogo público mostra produtos inativos e esgotados · DECISÃO A CONFIRMAR · Baixo
- **Problema:** O1 ficou em aberto: `GET /products` e `GET /products/{id}` mostram `INACTIVE` a visitantes.
- **Recomendação:** para quem não é admin, esconder `INACTIVE` (listagem e detalhe → 404) e mostrar `OUT_OF_STOCK`.
- **Evidência:** código + doc 06 O1.

### A-19 · Anonimização deixa rastros · REGRA FRACA · Baixo
- **Problema:** o comentário livre das avaliações, as notas dos históricos de status e o `OrderSnapshot` (endereço completo em texto) permanecem; os logs guardam e-mails (ex.: travamento de login).
- **Recomendação:** apagar ou esvaziar os comentários das avaliações; documentar que o endereço do pedido fica por obrigação fiscal (e por quanto tempo); não registrar e-mail em log.
- **Evidência:** código (`AccountService.anonymize`, `LoginAttemptService`).

### A-20 · Renovar o token em duas abas derruba todas as sessões · DECISÃO A CONFIRMAR · Baixo
- **Problema:** o cookie é o mesmo em todas as abas; se duas renovam quase juntas, a segunda manda um token já trocado e a detecção de reuso encerra todas as sessões.
- **Recomendação:** período de tolerância curto (ex.: 10 s) em que o token recém-trocado ainda devolve o mesmo par, ou o frontend sincronizar a renovação entre abas.
- **Evidência:** código (`TokenService.refresh`) + hipótese (família E).

### A-21 · Troca de imagem apaga a antiga antes do commit · REGRA FRACA · Baixo
- **Problema:** em `updateImage`/`removeImage`/`delete` o arquivo antigo é apagado dentro da transação; se o commit falhar, o produto aponta para um arquivo que já não existe.
- **Recomendação:** apagar depois do commit (`TransactionSynchronization.afterCommit`).
- **Evidência:** código.

### A-22 · Ambiente: fuso e datas · DECISÃO A CONFIRMAR · Baixo
- **Problema:** instantes ficam em `DATETIME(6)` sem fuso, convertidos pelo fuso da JVM (`hibernate.jdbc.time_zone` não definido); relatórios e cupons usam `ZoneId.systemDefault()`. Rodar a API com outro `TZ` desloca os horários já gravados.
- **Recomendação:** fixar `spring.jpa.properties.hibernate.jdbc.time_zone=UTC` e o fuso de negócio (`America/Sao_Paulo`) numa propriedade usada pelos relatórios e cupons, em vez do fuso do sistema. (Exige migração cuidadosa dos dados existentes.)
- **Evidência:** código + família H.

### A-23 · Ambiente: o teste atual usa o banco de desenvolvimento · LACUNA · Baixo
- **Problema:** `contextLoads` sobe a aplicação no banco do `docker compose`, e na subida o `AccountAnonymizationJob` anonimiza contas vencidas.
- **Recomendação:** na Fase 4, testes com MySQL 8.4 descartável (Testcontainers) e o job desligado em teste.
- **Evidência:** execução da linha de base.

### A-24 · Relatório sem limite de período · REGRA FRACA · Baixo
- **Problema:** `from=1900-01-01&to=2100-01-01` carrega todos os pedidos vendidos em memória (`soldOrders`) para agrupar por dia.
- **Recomendação:** período máximo (ex.: 366 dias) e agrupamento no banco.
- **Evidência:** código.

---

## Perguntas para o dono do produto

> **Respondidas em 2026-11-30:** P2 → prazo de 1 hora, sem os outros limites; P9 → entra no escopo; as demais aprovadas como recomendadas. Regras oficiais em `regras.md` (R-01 a R-25).

As respostas viram as regras oficiais (`R-xx`) em `.claude/audit/regras.md`. Pergunta sem resposta segue como **regra proposta** (com a recomendação abaixo).

| # | Achado | Pergunta | Recomendação |
|---|---|---|---|
| P1 | A-01 | Como se tira o acesso de um administrador, e todo admin pode criar/excluir outros admins? | Status do admin + desativação que revoga sessões; só um "super admin" gerencia admins. |
| P2 | A-02 | Qual o prazo para pagar um pedido antes de ele ser cancelado sozinho? Limite de pedidos pendentes e de usos de cupom por cliente? | 48 h; até 3 pedidos pendentes; 1 uso por cliente por cupom. |
| P3 | A-03 | Quem confirma o PIX na simulação: o cliente, o admin ou um "banco" simulado? | Endpoint de "banco" protegido por segredo (ou do admin); o cliente só consulta. |
| P4 | A-04 | A garantia contra cobrança dupla/cupom acima do limite deve ser explícita no código? | Sim: `@Version` + incremento atômico do cupom. (Pergunta mais de confirmação: a Fase 4 prova o comportamento.) |
| P5 | A-05 | Os produtos são peças únicas/limitadas? Manter o estoque manual? | Quantidade opcional, baixada no pagamento. |
| P6 | A-06 | O nome de quem avaliou pode aparecer publicamente? | "Ana S." no público, sem `clientId`. |
| P7 | A-07 | Trocar o e-mail deve exigir a senha atual? | Sim, e avisar o e-mail antigo e encerrar as outras sessões. |
| P8 | A-08 | O admin pode reativar ou bloquear uma conta que o cliente pediu para excluir? E conta bloqueada é anonimizada algum dia? | Não pode mexer em `INACTIVE`; conta bloqueada é anonimizada depois de um prazo de retenção. |
| P9 | A-09 | Arrependimento (7 dias), devolução e extravio entram no escopo? | Entram: `RETURN_REQUESTED`/`RETURNED` e `SHIPPED → CANCELLED`. Se não houver tempo, documentar como fora do escopo. |
| P10 | A-10 | O checkout deve recusar quando o preço mudou desde o carrinho? | Sim, com `expectedTotal` opcional e 409. |
| P11 | A-11 | O limite de login deve valer também por e-mail (qualquer IP) e por IP (qualquer e-mail)? | Sim, com atraso progressivo; `FORWARD_HEADERS_STRATEGY=native` obrigatório na entrega. |
| P12 | A-12 | Venda conta na data do pedido ou do pagamento? Estorno muda o mês original? | Data do pagamento; estorno como linha negativa na data do estorno. |
| P13 | A-13 | Em produção o e-mail é obrigatório? | Sim; recusar a recuperação com e-mail desligado fora do ambiente de desenvolvimento. |
| P14 | A-14 | Aceita que o cadastro revele se o e-mail existe? | Aceitar e documentar (confirmação por e-mail é trabalho grande para o ganho). |
| P15 | A-15 | Avaliação removida pela moderação pode ser republicada? | Não: exclusão lógica com motivo. |
| P16 | A-18 | Visitante vê produto inativo? | Não (404 no detalhe); esgotado aparece. |
| P17 | A-20 | Duas abas abertas podem derrubar a sessão? | Tolerância de ~10 s na rotação. |
| P18 | A-17, A-19, A-21, A-22, A-24 | Aceita as recomendações dos itens baixos como regras propostas sem discussão? | Sim, seguem como `proposed-rule`. |

Banco alvo de produção: **MySQL 8.4 em container** (RNF06), confirmado pelo projeto; não precisa de resposta, salvo se houver plano de usar banco gerenciado.

## Divergências entre relatórios (anotadas na consolidação de 2026-12-01)

O texto acima foi mantido como estava. Onde ele contradiz um relatório mais recente, vale o mais recente:

- **A-22 (fuso):** a afirmação "rodar a API com outro `TZ` desloca os horários já gravados" foi **refutada** pela família H (`familia-H-portabilidade.md`, 2026-12-01): o Hibernate grava `Instant` em UTC nas colunas sem fuso, em MySQL e PostgreSQL, com qualquer fuso da JVM. O problema real e confirmado é o "dia" de negócio calculado por `ZoneId.systemDefault()`/`LocalDate.now()` (cupons, relatórios, filtro de pedidos) e o `NOW()` em SQL manual/seeds. A primeira metade da recomendação (`hibernate.jdbc.time_zone=UTC`) deixa de ser necessária; a segunda (fuso de negócio configurado, R-24) continua.
- **A-23 (teste no banco de desenvolvimento):** resolvido pela infraestrutura de testes (commit `841f22d`, branch `test/business-logic-audit`): os testes sobem um MySQL 8.4 descartável via Testcontainers e rodam dentro de `target/`, sem ler o `.env` nem usar o banco do compose.
