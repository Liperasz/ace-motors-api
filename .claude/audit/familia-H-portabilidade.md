# Família H: portabilidade de ambiente

Data: 2026-12-01. Branch `test/business-logic-audit`. Nenhuma linha de `src/main` alterada.

## Como foi testado

- **Motores:** MySQL 8.4 (o motor da entrega) e PostgreSQL 17 (a versão dos projetos novos do Supabase; o RDS oferece 18.x, e o comportamento conferido aqui é o mesmo nas duas). Como as migrations de produção só rodam em MySQL, os testes no PostgreSQL usam um schema portado só para teste (`src/test/resources/db/postgresql`), traduzido da forma mais fiel possível (`DATETIME(6)` → `TIMESTAMP(6)`, `ENUM` → `VARCHAR` + `CHECK`, `BIT` → `BOOLEAN`, collation padrão).
- **Chaves de execução** (em `TestcontainersConfiguration`): `-Daudit.db=postgres`, `-Daudit.db.image=...`, `-Daudit.db.timezone=...` (fuso do servidor do banco) e `-DargLine=-Duser.timezone=...` (fuso da JVM).
- **Matriz da família H** (19 testes): MySQL e PostgreSQL × {JVM em São Paulo + banco em UTC; JVM em UTC+14 (`Pacific/Kiritimati`) + banco em UTC; JVM em UTC + banco em São Paulo}.
- **Famílias C, D e E** rodadas nos dois motores. A família D tem SQL de MySQL nos próprios testes (`NOW(6) - INTERVAL`, `used = 0`). Para o PostgreSQL, esse SQL foi traduzido só numa cópia no scratchpad; os arquivos da família D não foram alterados.

## Tabela: aspecto | motor/configuração | comportamento | efeito no negócio

| Aspecto | Motor / configuração | Comportamento observado | Efeito no negócio |
|---|---|---|---|
| Gravação de `Instant` | MySQL e PostgreSQL, JVM em SP ou UTC, banco em UTC ou SP | Gravado em UTC nas colunas sem fuso (o Hibernate normaliza). Prova: com `preferred_instant_jdbc_type=TIMESTAMP` grava a hora local e o teste fica vermelho | Nenhum: R-24 (instantes em UTC) já é cumprida. **Corrige a hipótese do achado A-22** (não há deslocamento ao trocar o `TZ` da API) |
| "Hoje" do cupom (`LocalDate.now()`) | JVM num fuso com data diferente da de Brasília (UTC+14 a partir das 7h de Brasília; UTC entre 21h e 24h) | Cupom que vence hoje em Brasília → 400 `coupon.expired` | Cliente perde o desconto nas últimas horas do último dia; ao contrário (JVM atrás de Brasília), o cupom vale um dia antes ou depois |
| Relatórios por dia/produto e filtro de pedidos (`ZoneId.systemDefault()`) | Mesmo caso acima, nos dois motores | Venda de agora some do relatório de "hoje", é agrupada no dia seguinte, e o filtro `/orders?from=hoje` não acha o pedido | Fechamento do dia errado: vendas das 21h–24h contam no dia seguinte. O Dockerfile fixa `TZ=America/Sao_Paulo` e esconde isso **só** se a API rodar por ele |
| `NOW()` / `LOCALTIMESTAMP` no SQL | PostgreSQL: o driver abre a sessão no fuso da JVM. MySQL: a sessão fica no fuso do servidor do banco | Com JVM em SP, `LOCALTIMESTAMP` devolve a hora de Brasília enquanto o Hibernate grava UTC (3 h de diferença). No MySQL com o banco em SP, `NOW(6)` também devolve a hora de Brasília | Seeds e `R__demo_data.sql` (que usam `NOW(6)`) e qualquer SQL manual de manutenção gravam datas deslocadas de 3 h. Prazos de 30 dias (reativação, anonimização) calculados por SQL erram a fronteira |
| Unicidade de e-mail com outra caixa | MySQL e PostgreSQL | 409 nos dois. Sem o `toLowerCase` do `PersonService`, o MySQL **continua** recusando (collation `_ci`) e o PostgreSQL aceita duas contas | No MySQL, a normalização é redundante; no PostgreSQL ela é a **única** proteção. Uma refatoração que a remova só quebra fora do MySQL |
| E-mail que só difere no acento (`joão@` × `joao@`) | MySQL (`utf8mb4_0900_ai_ci`) | Cadastro de `joao@` → 409. Login com `maria.jose@` **entra na conta** de `maria.josé@` | Bloqueia o cadastro de uma caixa postal legítima; o login aceita um identificador diferente do cadastrado (é preciso a senha) |
| | PostgreSQL | Endereços diferentes; login com o outro endereço → 400 | Comportamento correto pela regra do e-mail |
| Nome de categoria com outra caixa | MySQL e PostgreSQL (requisições em sequência) | 409 nos dois (checagem no código) | Nenhum |
| Nome de categoria com outra caixa, **ao mesmo tempo** (10 requisições) | MySQL | Sempre uma categoria só (a constraint `_ci` barra; sem a V5, também duplica) | Protegido pelo banco, não pelo código |
| | PostgreSQL | Até **8 categorias** com o mesmo nome em caixas diferentes; vermelho em 6 de 12 rodadas no total | Opções repetidas no filtro do catálogo, exatamente o que a V5 quis impedir |
| Nome de categoria que só difere no acento | MySQL: 409. PostgreSQL: 201 | Regra muda com o motor | Decisão a confirmar (proposta: mesma categoria) |
| Isolamento padrão (família E) | MySQL: REPEATABLE READ + locks de FK do InnoDB. PostgreSQL: READ COMMITTED | Os dois falham; no PostgreSQL bem mais (tabela abaixo) | No MySQL, a proteção que existe é **acidental** (deadlock → 409). No PostgreSQL, cobrança e cupom em dobro quase sempre |
| Precisão numérica (família C) | MySQL e PostgreSQL | Idêntico: 126 testes, os mesmos 2 vermelhos nos dois | Nenhum: `DECIMAL(12,2)` se comporta igual |
| Ciclo de vida (família D) | MySQL e PostgreSQL (SQL dos testes traduzido com "agora" em UTC) | Idêntico: 42 testes, os mesmos 2 vermelhos nos dois | Nenhum, desde que o SQL use UTC (ver a linha do `NOW()`) |
| Migrations | PostgreSQL 17 limpo | V1 falha em `AUTO_INCREMENT` (SQL state 42601) | Trocar o motor exige reescrever o schema (lista abaixo) |
| Configuração de conexão | `application.properties` | URL fixa `jdbc:mysql://host:port/db`, sem parâmetros; driver e `flyway-mysql` só de MySQL | Não dá para apontar para PostgreSQL nem exigir TLS (`sslMode`/`sslmode`) só por variável de ambiente |
| Pooler em modo transação | Supabase (Supavisor compartilhado, porta 6543) | Não testado localmente. A documentação do Supabase diz que esse modo não aceita prepared statements; no JDBC: `prepareThreshold=0` | Com a URL padrão, a API falha ou falha às vezes atrás do pooler; as migrations devem usar conexão direta ou o modo sessão |
| Várias instâncias: tarefa de anonimização | MySQL e PostgreSQL | Duas instâncias anonimizando as mesmas contas → `ObjectOptimisticLockingFailureException` (delete do endereço já apagado): MySQL em 12 de 12 rodadas, PostgreSQL em 9 de 12 | Estado final correto, mas uma transação desfeita e log de erro por conta, a cada execução e a cada subida (`onStartup`) de cada instância |
| Várias instâncias: limite de login | Qualquer motor | `LoginAttemptService` guarda as tentativas num `ConcurrentHashMap` em memória | Com N instâncias, o limite de 5 vira 5×N; reiniciar zera o bloqueio |
| Várias instâncias: imagens | Qualquer motor | `ImageStorageService` grava em `app.upload-dir` (volume local `uploads_data`) | Imagem enviada a uma instância dá 404 nas outras; em container sem volume, some no redeploy |

## Família E: MySQL × PostgreSQL (vermelho/rodadas)

| Teste | MySQL | PostgreSQL | Diferença |
|---|---|---|---|
| `sameOrderPaidByCardOnlyOnce` | 5/5 (2–3 aprovados) | 5/5 (até **10** aprovados) | Cobrança múltipla do mesmo pedido, muito maior no PostgreSQL |
| `lastCouponUseIsTakenOnlyOnce` | 5/5 (2 pedidos) | 5/5 (até **8** pedidos) | Cupom de 1 uso usado várias vezes |
| `cardPaymentRacingClientCancel` | 4/5 | 5/5 (5 aprovados num pedido CANCELLED) | Pedido cancelado com pagamento aprovado e sem estorno |
| `cardPaymentRacingAccountDeactivation` | 4/5 | 5/5 | Idem, com a desativação da conta |
| `samePixConfirmedOnlyOnce` | 5/5 (2 transições) | 5/5 (até 10) | Histórico duplicado |
| `sameOrderGetsOnlyOnePendingPix` | 5/5 (até 10 PIX) | 4/5 (2–3 PIX) | Aqui o MySQL é pior |
| `pixConfirmRacingClientCancel` | 5/5 | 5/5 | Igual |
| `parallelRefreshWithSameTokenIsTolerated` | 2/5 | 3/5 | Igual (intermitente nos dois) |
| `sameEmailInDifferentCasesCreatesOneAccount` | 5/5 (400 em vez de 409) | 5/5 (400 em vez de 409) | Igual: o perdedor recebe 400 genérico com a mensagem do banco |
| `sameItemReviewedOnlyOnce` | 5/5 (400 em vez de 409) | 2/5 | Igual na causa |

Os perdedores recebem 409 `resource.conflict` no MySQL (deadlock) e 400 de regra de negócio no PostgreSQL, depois que o vencedor gravou.

## SQL que só funciona num motor

**Consultas da aplicação:** nenhuma consulta nativa. Tudo é JPQL, Criteria ou consulta derivada do Spring Data, e roda igual nos dois motores (confirmado pelas famílias C, D e E no PostgreSQL).

**Migrations e dados:**

| Arquivo | Construções de MySQL |
|---|---|
| V1 | `AUTO_INCREMENT`, `ENGINE=InnoDB`, `ENUM(...)`, `BIT`, `DATETIME(6)` |
| V2, V3, V11 | `ALTER TABLE ... MODIFY` (no PostgreSQL: `ALTER COLUMN ... TYPE/DROP NOT NULL`); V11 com `ENUM` e `DATETIME(6)` |
| V4, V6 (seeds) | `NOW(6)`; `1` em coluna booleana; ids fixos sem acertar a sequência |
| V8, V10 | `AUTO_INCREMENT`, `ENGINE=InnoDB`, `ENUM`, `DATETIME(6)` |
| V5, V7, V9 | portáveis |
| `db/demo/R__demo_data.sql` | `INSERT IGNORE` (20×), `NOW(6) - INTERVAL n MINUTE` (499×) |
| Testes de outras famílias | `NOW(6) - INTERVAL`, `DATE_SUB`, `used = 0` em lifecycle, state, access e abuse |

## Testes da família H (`src/test/java/.../audit/environment`)

| Teste | Regra | MySQL | PostgreSQL | Prova |
|---|---|---|---|---|
| `TimeZoneTest.shouldStoreInstantInUtc...` | R-24 | verde | verde | mutação `preferred_instant_jdbc_type=TIMESTAMP` → vermelho nos dois |
| `TimeZoneTest` (cupom no último dia, relatório por produto, relatório por dia, filtro de pedidos) | R-24 | vermelho com JVM em UTC+14 | vermelho com JVM em UTC+14 | ambiente real |
| `TimeZoneTest.shouldAcceptCoupon_onItsFirstDay...` | R-24 | verde | verde | só falha com a JVM **atrás** de Brasília (ex.: UTC−12 antes das 9h); não rodado |
| `CaseAndAccent...EmailDiffersOnlyInCase` (cadastro e login) | e-mail único | verde | verde | mutação sem `toLowerCase` → vermelho no PostgreSQL, verde no MySQL |
| `...EmailsDifferOnlyInAccent`, `...NotLogIntoAccentedAccount` | proposta | **vermelho** | verde | — |
| `...CategoryDiffersOnlyInCase` | nome único | verde | verde | mutação sem a checagem → vermelho nos dois |
| `...CaseVariantsAreCreatedConcurrently` | nome único | verde | **vermelho** | sem a V5 → vermelho no MySQL |
| `...NameDiffersOnlyInAccent` | proposta | verde | **vermelho** | mutação sem a checagem → vermelho no MySQL |
| `MultipleInstancesTest` | job idempotente | **vermelho** | **vermelho** | — |
| `ProductionMigrationsPortabilityTest` | migrations no motor alvo | **vermelho** | **vermelho** | (não depende do motor da execução) |

Um teste foi trocado durante o trabalho: "cupom com e sem acento" era um **teste errado**, porque o código do cupom só aceita `[A-Za-z0-9_-]`. Ele virou o teste de categoria com e sem acento.

## Correções sugeridas (não aplicadas)

1. Relógio e fuso de negócio: um `Clock` injetável com zona `app.business-zone=America/Sao_Paulo` em `CouponService`, `SalesReportService` e `OrderRepositoryImpl`, no lugar de `LocalDate.now()` e `ZoneId.systemDefault()`.
2. Fixar `spring.jpa.properties.hibernate.jdbc.time_zone=UTC` (deixa explícito o que hoje é padrão) e usar `UTC_TIMESTAMP(6)` / `now() AT TIME ZONE 'UTC'` em qualquer SQL de dados.
3. Unicidade independente da collation: e-mail continua normalizado no código; categoria com uma coluna `name_key` (minúsculas, sem acento) com `UNIQUE`, ou índice único em `lower(name)` no PostgreSQL. Decidir a regra do acento (e-mail: diferente; categoria: igual, proposta).
4. Concorrência: lock pessimista no pedido (pagar, cancelar, confirmar PIX) e incremento condicional do cupom (`UPDATE ... SET current_usage = current_usage + 1 WHERE current_usage < max_usage`), como já pede a R-05. Não depender do deadlock do InnoDB.
5. Job: lock distribuído (ex.: ShedLock na tabela do banco) ou `SELECT ... FOR UPDATE SKIP LOCKED` na escolha das contas; tirar ou proteger a execução no `onStartup`.
6. Limite de login no banco (ou cache compartilhado) se houver mais de uma instância.
7. Imagens num armazenamento de objetos (S3, Supabase Storage) se houver mais de uma instância ou disco efêmero.
8. Conexão: URL inteira por variável (`DB_URL`), para TLS e para os parâmetros do pooler (`prepareThreshold=0`); migrations pela conexão direta.
9. Se o PostgreSQL virar alvo real: migrations próprias desse motor (o schema portado de `src/test/resources/db/postgresql` serve de ponto de partida).

## Limitações

- O pooler (Supavisor/PgBouncer), o limite de conexões do plano e as réplicas de leitura não foram reproduzidos.
- O relógio não é injetável: as fronteiras de dia só aparecem quando a data da JVM difere da de Brasília no momento da execução.
- A documentação do Hibernate 7 lida não mostra por escrito o mapeamento padrão de `Instant`; a gravação em UTC foi comprovada por teste e mutação. O driver PostgreSQL usar o fuso da JVM na sessão foi comprovado por teste e pelo próprio jar (`ConnectionFactoryImpl` monta o parâmetro `TimeZone` a partir de `TimeZone.getDefault()`); a documentação oficial do pgjdbc não diz isso por escrito.
- O teste `InfrastructureSmokeTest.shouldRunOnDisposableMySql84` falha no PostgreSQL por definição (confere que o banco é MySQL).

## Como rodar de novo

```
./mvnw test -Dtest='io.github.liperasz.acemotors.audit.environment.*Test'
./mvnw test -Dtest='io.github.liperasz.acemotors.audit.environment.*Test' -Daudit.db=postgres
./mvnw test -Dtest='io.github.liperasz.acemotors.audit.environment.*Test' -DargLine=-Duser.timezone=Pacific/Kiritimati
./mvnw test -Dtest='io.github.liperasz.acemotors.audit.environment.*Test' -DargLine=-Duser.timezone=UTC -Daudit.db.timezone=America/Sao_Paulo
./mvnw test -Dtest='io.github.liperasz.acemotors.audit.money.*Test,io.github.liperasz.acemotors.audit.concurrency.*Test' -Daudit.db=postgres
```
