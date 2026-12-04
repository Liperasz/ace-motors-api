# Auditoria de lógica de negócio e segurança — fechamento

Data: 2026-12-01. Motor: MySQL 8.4 (Testcontainers). Branch final: `main` (`cc98b03`), publicada em `origin/main`.

## 1. Resumo

| | Antes (`cf622f8`) | Depois (`main`) |
|---|---|---|
| Testes da suíte `./mvnw clean test` | 1519 (175 falhando) | 1596 (0 falhando) |
| Regras de negócio da auditoria (R-01 a R-26) | 7 sem teste, 17 violadas | todas com teste e cumpridas |
| Achados de segurança (S-01 a S-06) | 6 abertos | 6 corrigidos |
| Endurecimentos (H-01 a H-09) | 9 abertos | 8 aplicados, H-08 parcial (ver limitações) |
| Dependências com vulnerabilidade conhecida (OSV) | 5 (Tomcat com 4 críticas) | 0 |

Cada passo foi feito numa branch própria a partir da `main`, com merge `--no-ff` só depois de: suíte inteira rodada, os testes do passo verdes, nenhum teste verde virando vermelho e um smoke com `curl` contra a API real (nos dois profiles de segurança quando o passo mexia em segurança). O banco local e a pasta `uploads/` foram limpos depois de cada smoke.

## 2. Achado → correção

| Achado | Correção | Merge |
|---|---|---|
| Suíte de auditoria fora da `main` | suíte oficial; tag `postgres` fora da execução padrão | `05e2e1f` |
| R-05 / família E (38 vermelhos): cobrança dupla, cupom além do limite, pedido cancelado com pagamento aprovado | trava do pedido (`findByIdForUpdate`), cupom por `UPDATE` condicional, chave única disputada → 409 | `b2670a7` |
| R-03: pedido aguardando pagamento nunca vencia | prazo de 1 h, recusa no pagamento, `ExpiredOrderJob` | `2a679d7` |
| R-04: cliente confirmava o próprio PIX | confirmação só pelo administrador | `2ae972d` |
| R-08 / família B: sem devolução nem extravio; `status.unchanged` ausente | `RETURN_REQUESTED`/`RETURNED`, `SHIPPED → CANCELLED`, V12 | `11b2a45` |
| R-06: estoque manual permitia vender a mesma peça duas vezes | estoque opcional com baixa no pagamento, V13 | `54070d5` |
| R-07, R-09, família C | `expectedTotal`, teto do pedido, cupom com 2 casas | `27be1ac` |
| R-12, R-16, família D | titular decide a reativação, retenção de 180 dias para bloqueado, comentário apagado, e-mail fora dos logs | `970ac72` |
| R-01, R-02 | administrador `DISABLED`, super administrador, V14/V15 | `db79292` |
| R-11, família H (acento) | troca de e-mail com senha e fim das sessões; collation `utf8mb4_0900_as_ci`, V16 | `3444131` |
| R-13, R-14, família F/I | `PublicReviewResponse`, moderação lógica, V17 | `2ce8abf` |
| R-20 | `INACTIVE` fora do catálogo público | `fdee53f` |
| R-21, R-22, R-24, família I/H | relatório por evento do histórico, 366 dias, `BUSINESS_ZONE` | `ad1c788` |
| Família H: anonimização em várias instâncias | trava da conta antes de anonimizar | `de2e108` |
| Família A (52 casos): 400 antes do 403 | `PermissionCheckInterceptor` | `58a48f1` |
| S-03, S-04, S-05, F-01, I-15, família G (paginação) | `developerMessage` sem internos, código no 500, `@MaxBytes(72)`, ordenação pública restrita, `InvalidDataAccessApiUsageException` → 400 | `a458c76` |
| R-17, R-18, R-19, S-06, H-01*, H-06, H-07, H-08 | limite por e-mail com espera crescente e por IP (mapas com teto), rotação atômica com tolerância de 10 s (V18), logout com a aplicação, limite de simulação de cupom, recuperação recusada em produção sem e-mail, eventos de segurança no log | `b37efa2` |
| R-23, família G (upload) | arquivos acompanham a transação; 5 MB inclusivo com 413 da aplicação | `b5b72a1` |
| S-01, S-02, H-01, H-02, H-03, H-04, H-05, H-09, R-10, R-15 | `ProductionSetup`, BCrypt 12, container sem root, MySQL em `127.0.0.1`, README | `f9dc134` |
| A03 (não verificado na auditoria) | Spring Boot 4.1.3 (Tomcat 11.0.27, Jackson 3.1.8/2.21.8, Security 7.1.3) | `cc98b03` |

\* H-01 (basic-security sem limite de tentativas) foi resolvido recusando esse profile em produção, no passo 18.

## 3. Decisões tomadas durante a execução

- **S-01:** recusar a subida com conta de senha de exemplo, sem mais nada, deixaria a produção sem como subir (as migrations V4/V7 sempre criam essas contas). Em produção, a API cria o super administrador de `ADMIN_EMAIL`/`ADMIN_PASSWORD` e inutiliza a senha dessas contas; se ainda sobrar alguma, não sobe.
- **R-04:** das duas opções da regra (endpoint do "banco" com segredo **ou** administrador), ficou só o administrador: cumpre a regra sem criar um endpoint público protegido por segredo.
- **R-08:** a data da entrega vem do primeiro registro `DELIVERED` do histórico (sem coluna nova); uma devolução recusada não reabre o prazo.
- **R-21/R-22:** a venda e o estorno vêm do `order_status_history`. O agrupamento por dia ficou em Java, sobre o período limitado a 366 dias, porque o MySQL do container não tem as tabelas de fuso (`CONVERT_TZ`) e São Paulo teve horário de verão até 2019.
- **R-17:** o limite por IP conta e-mails **diferentes** com senha errada (assinatura da pulverização), o que não trava testes nem usuários atrás do mesmo NAT por poucos erros. Nos testes o `X-Forwarded-For` é honrado (`server.forward-headers-strategy=native`), simulando o Nginx da entrega.
- **Família A:** o 403 antes do 400 veio de um interceptor que avalia a própria expressão do `@PreAuthorize`, em vez de repetir no `RouteRules` a permissão de cada rota.
- **Tamanho da imagem:** o limite de 5 MB passou para a aplicação, porque o Tomcat derruba a conexão quando o arquivo passa do limite dele.
- **BCrypt:** custo 12 em produção (login medido em 378 ms no container), 4 nos testes.
- **Dependências:** em vez do OWASP Dependency-Check (exige chave do NVD e horas de download), a base OSV (mesmos avisos GHSA/NVD) foi consultada uma vez, e a correção foi subir o Spring Boot de 4.1.1 para 4.1.3, versão de correção da mesma linha.

## 4. Testes que mudaram (sem afrouxar a regra)

- `PaymentStateMachineTest.clientActionMatrix`: exigia 403 na confirmação do PIX pelo cliente; a R-04 aceita 403 **ou** rota inexistente, como o `PrivilegeRulesTest` já fazia.
- `ErrorDetailsTest.unexpectedError`: o gatilho do 500 (senha de 80 caracteres) virou 400 legítimo; o 500 passou a ser provocado por um `@MockitoSpyBean`, e a senha longa ganhou teste próprio.
- `RoleAccessMatrixTest`: o administrador da matriz é super (R-02); numa rota pública, 401 só é aceito quando falta o Basic da **aplicação** (`/oauth/token`, `/oauth/revoke`).
- `PasswordRecoveryAbuseTest`: localiza o link no log pelo id da pessoa (R-16 proíbe o e-mail no log).
- Testes que usavam a confirmação do PIX pelo cliente como passo auxiliar passaram a usar a do administrador.
- `ProductionMigrationsPortabilityTest`: tag `postgres`, fora da execução padrão (o motor da entrega é MySQL).

Testes novos: `OrderReturnTest`, `ProductStockTest`, `CheckoutPriceGuardTest`, `EmailChangeTest`, `AdministratorLifecycleTest`, `RefreshRotationTest`, `CouponValidationLimitTest`, `PasswordRecoveryProductionTest`, `ProductionSetupTest`, `ProductionConfigurationTest` e casos novos em `TransitionConflictTest`, `ReviewRatingTest` e `ErrorDetailsTest`.

## 5. Limitações (aceitas para uma instância só)

- O limite de tentativas de login e de simulação de cupom fica na memória (reiniciar zera; com N instâncias, o limite vira N vezes maior).
- As imagens ficam no disco da instância (volume `uploads_data`).
- As migrations são de MySQL; o schema portado para PostgreSQL (`src/test/resources/db/postgresql`) não acompanha as migrations V12 em diante.
- O access token de quem foi bloqueado ou desativado vale até expirar (no máximo 15 min), mas nenhuma ação registrada em nome de um administrador desativado é aceita.
- O `R__demo_data.sql` traz um pedido aguardando pagamento antigo, que a tarefa de vencimento cancela logo na subida.

## 6. Como rodar

```
./mvnw clean test                                   # suíte inteira (~5 min, precisa só do Docker)
./mvnw test -Dtest.excludedGroups= -Daudit.db=postgres -Dtest='*Portability*'   # portabilidade (falha por definição)
./mvnw test -Dtest='TimeZoneTest' -DargLine=-Duser.timezone=Pacific/Kiritimati  # fuso da JVM diferente
```
