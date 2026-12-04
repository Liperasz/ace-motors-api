# Auditoria de lógica: Fase 0 (reconhecimento) e Fase 1 (modelo do domínio)

Data: 2026-11-30. Commit auditado: `cf622f8` (main). Nenhum código ou teste foi alterado.

## Fase 0: reconhecimento

### Stack detectada (pelo projeto, não pela memória)

| Item | Valor | Fonte |
|---|---|---|
| Linguagem | Java 17 | `pom.xml` (`java.version`) |
| Framework | Spring Boot 4.1.1 (Spring Security 7, Hibernate 7, Jackson 3) | `pom.xml` (parent) |
| Build | Maven Wrapper | `mvnw` |
| Banco | MySQL 8.4 (imagem `mysql:8.4`), driver `mysql-connector-j`, InnoDB | `docker-compose.yml`, `pom.xml` |
| Migrations | Flyway V1–V11 + `db/demo/R__demo_data.sql` (repetível, opcional) | `src/main/resources/db` |
| Schema | `ddl-auto=validate` | `application.properties` |
| Autenticação | profile `oauth-security` (padrão): `POST /oauth/token` escrito à mão, JWT HS256 de 15 min, refresh token de 24 h em cookie HttpOnly com rotação e registro no banco; profile `basic-security` (demonstração) | `config/security`, `security/` |
| Autorização | `RouteRules` (perfil + escopo por URL) e `@PreAuthorize` com permissões do banco | `RouteRules.java`, V8/V9 |
| Concorrência | **nenhum** `@Version`, `@Lock` ou `SELECT ... FOR UPDATE` no código; só um handler de `ConcurrencyFailureException` → 409 | `grep` em `src/main/java` |
| Relógio | `Instant.now()` / `LocalDate.now()` direto, sem `Clock` injetável | serviços |
| Datas no banco | `DATETIME(6)` (sem fuso) para instantes; o Hibernate converte pelo fuso da JVM | V1, V11 |
| Arquivos | imagens em disco local (`app.upload-dir`), volume `uploads_data` no container | `ImageStorageService` |
| Variáveis de ambiente | documentadas em `README.md` e `.env.example` (o `.env` não foi lido) | — |

### Onde o banco roda (alvo de produção)

O requisito **RNF06** define o ambiente de entrega: aplicação conteinerizada num servidor próprio (Ubuntu Server), **MySQL continua em container**. O compose usa `mysql:8.4`. Portanto o alvo de produção é **MySQL 8.4 / InnoDB em container**, o mesmo motor do desenvolvimento. Não há indício de banco gerenciado (RDS, Supabase). Consequência para a Fase 4: os testes devem rodar num MySQL 8.4 **descartável** (Testcontainers), nunca no banco do `docker compose`.

Diferenças de ambiente que ainda importam mesmo com o mesmo motor: fuso da JVM e do container (`TZ`), IP real atrás do Nginx (`FORWARD_HEADERS_STRATEGY`) e disco das imagens.

### Requisitos lidos

- `../docs/00` a `08` (fora do repositório).
- Documentos **apagados do histórico** (`git log --diff-filter=D`): o commit `f717e31` removeu `docs/00–08`, `http/*.http` e `scripts/checklist.sh`; o `ca45f1b` removeu `PublicRoutes.java`. Comparados com `git show f717e31^:<arquivo>`: os `docs/00, 01, 03, 04, 08` são idênticos aos de `../docs`; os `02, 05, 06, 07` apagados são versões **anteriores** (antes do checkpoint 3) e não trazem nenhuma regra que tenha sido abandonada: as diferenças são só o status "pendente → feito".
- `CLAUDE.md`, `README.md`, comentários do código, mensagens (`messages.properties`).

### Linha de base da suíte

`./mvnw test` → **1 teste, 1 passou** (`AceMotorsApplicationTests.contextLoads`, 13,9 s). Observação: esse teste sobe a aplicação **contra o banco de desenvolvimento** do `docker compose`, e na subida roda o `AccountAnonymizationJob` (anonimiza contas vencidas). Ou seja, rodar a suíte hoje pode alterar dados do banco de desenvolvimento. Ver achado A-23.

## Fase 1: modelo do domínio (montado a partir do negócio)

### Atores

| Ator | Como se identifica | O que pode fazer |
|---|---|---|
| Visitante | nada | ver catálogo, categorias, avaliações, imagens; cadastrar-se; pedir recuperação de senha |
| Cliente | JWT (`ROLE_CLIENT` + 6 permissões) | conta (`/me`), endereços, telefones, favoritos, carrinho, cupom (simular), checkout, pagamento, confirmar/cancelar PIX, avaliar, desativar/reativar conta |
| Administrador | JWT (`ROLE_ADMINISTRATOR` + 17 permissões, todas iguais para todo admin) | catálogo, clientes (bloquear/ativar), pedidos (status), pagamentos (ler), cupons, relatórios, moderação de avaliações, **criar e excluir outros administradores** |
| Aplicação OAuth | Basic `angular` (read+write) / `mobile` (read) | limita o escopo dos tokens |
| Sistema (jobs) | — | `AccountAnonymizationJob` (diário e na subida da API) |
| "Banco" (simulado) | — | hoje **não existe**: quem confirma o PIX é o próprio cliente |
| Serviço de e-mail | SMTP ou log | entrega o link de recuperação |

### Ativos

| Ativo | Por que é valioso |
|---|---|
| Dinheiro (pagamentos, estornos) | valores altíssimos (preços de até R$ 99.999.999,99 por unidade) |
| Produtos | catálogo de luxo, possivelmente peças únicas; sem estoque numérico |
| Cupons (usos) | benefício limitado; cada uso é dinheiro |
| Contas e sessões | e-mail é o login; refresh token de 24 h |
| Dados pessoais | nome, e-mail, endereços, telefones, chaves PIX mascaradas, **o fato de alguém ter comprado um carro voador** |
| Reputação | avaliações públicas e médias do produto |
| Poder administrativo | qualquer admin cria/exclui admins e mexe em tudo |

### Fluxos de valor

1. **Compra:** carrinho (preço atual) → checkout (preço congelado em `OrderItem`, cupom consome 1 uso, snapshot do endereço e do total) → pedido `AWAITING_PAYMENT`.
2. **Desconto:** percentual (arredondamento HALF_UP, 2 casas) ou fixo (limitado ao subtotal). Total = subtotal − desconto. Total 0 → pedido já nasce `PAID`.
3. **Pagamento:** cartão digitado (Luhn → APPROVED/DECLINED), cartão salvo (sempre APPROVED), PIX (PENDING → o cliente confirma → APPROVED, ou cancela → DECLINED). APPROVED leva o pedido a `PAID`. Valor do pagamento = total do pedido.
4. **Cancelamento:** devolve o uso do cupom; pagamento APPROVED → REFUNDED; PENDING → DECLINED.
5. **Saída de valor:** só o estorno no cancelamento de pedido `PAID`. Não existe devolução depois de enviado/entregue.

### Máquinas de estado

**Pedido (`OrderStatus`)**

| De \ Para | AWAITING_PAYMENT | PAID | SHIPPED | DELIVERED | CANCELLED |
|---|---|---|---|---|---|
| (novo) | checkout | checkout com total 0 | — | — | — |
| AWAITING_PAYMENT | — | sistema (pagamento aprovado) | ✗ | ✗ | cliente, admin, sistema (desativação da conta) |
| PAID | ✗ | — | admin | ✗ | admin (com estorno) |
| SHIPPED | ✗ | ✗ | — | admin | ✗ |
| DELIVERED | final | | | | |
| CANCELLED | final | | | | |

Lacunas do modelo: nenhuma transição automática por tempo (AWAITING_PAYMENT pode durar para sempre); nenhum caminho para devolução/arrependimento, extravio ou recusa na entrega.

**Pagamento (`PaymentStatus`)**: PENDING → APPROVED (cliente confirma) | DECLINED (cliente cancela ou pedido cancelado); APPROVED → REFUNDED (pedido cancelado); DECLINED e REFUNDED finais. Cartão nasce APPROVED ou DECLINED. Invariante implícito: no máximo um PENDING por pedido (checado só no código).

**Cliente (`ClientStatus`)**: ACTIVE → INACTIVE (o próprio cliente, `DELETE /me`); INACTIVE → ACTIVE (cliente dentro do prazo, ou **admin a qualquer momento**); ACTIVE ⇄ BLOCKED (admin); **INACTIVE → BLOCKED (admin)** é permitido; INACTIVE + prazo vencido → anonimizado (job, `anonymizedAt`, estado final de fato, mas o `status` continua INACTIVE).

**Produto (`ProductStatus`)**: ACTIVE ⇄ INACTIVE ⇄ OUT_OF_STOCK, qualquer transição pelo admin, com histórico.

**Cupom**: ativo/inativo (admin) × janela de datas × `currentUsage < maxUsage`. Código imutável depois do primeiro uso.

**Refresh token**: ativo → revogado (uso/rotação, logout, troca de senha, bloqueio, desativação, anonimização); reuso de revogado → revoga todos da pessoa.

**Administrador**: **não tem estado**. Só existe ou é excluído (e a exclusão é barrada se ele já registrou qualquer mudança de status).

### Invariantes (o que nunca pode acontecer)

Dinheiro
- I-01 `order.total = subtotal − discount`, com `0 ≤ discount ≤ subtotal`.
- I-02 `subtotal = Σ item.subtotal` e `item.subtotal = unitPrice × quantity`.
- I-03 Um pedido tem **no máximo um** pagamento APPROVED (sem cobrança dupla).
- I-04 Pedido `PAID/SHIPPED/DELIVERED` ⇔ existe pagamento APPROVED, salvo o pedido de total 0.
- I-05 Pedido `CANCELLED` não tem pagamento APPROVED (todo aprovado virou REFUNDED) nem PENDING.
- I-06 `payment.amount = order.total` no momento do pagamento.
- I-07 Nenhum valor estoura a coluna `DECIMAL(12,2)`.

Benefícios limitados
- I-08 `0 ≤ coupon.currentUsage ≤ coupon.maxUsage` em qualquer ordem de checkouts e cancelamentos, inclusive concorrentes.
- I-09 `currentUsage` = nº de pedidos não cancelados que usam o cupom.
- I-10 Um produto único não é vendido duas vezes (hoje **não há** essa garantia; ver A-05).

Acesso e dados
- I-11 Nenhum cliente lê ou altera recurso de outro cliente (URL ou corpo).
- I-12 Conta bloqueada, encerrada ou anonimizada não obtém token novo nem compra.
- I-13 Quem perdeu o acesso administrativo não consegue mais agir como administrador.
- I-14 Depois da anonimização não sobra dado que identifique a pessoa, exceto o que a lei manda manter.
- I-15 Nenhuma resposta traz senha, hash, token ou dado pessoal de terceiro além do estritamente necessário.

Estado e histórico
- I-16 Toda mudança de status gera exatamente um registro de histórico, com o autor correto.
- I-17 Transições fora da tabela são recusadas sem efeito colateral.
- I-18 Uma avaliação só existe para item de pedido DELIVERED do próprio cliente, uma por item.
- I-19 Relatório de vendas de um período fechado não muda sem um evento explícito (estorno) que o justifique.
