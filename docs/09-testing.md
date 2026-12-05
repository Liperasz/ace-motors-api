# 9. Testes e qualidade

A API é testada de duas formas complementares: uma **suíte automatizada** que roda contra um MySQL real, portão de todo merge, e uma **coleção do Postman** que exercita todos os endpoints contra a API em execução.

## 9.1 Suíte automatizada

```bash
./mvnw clean test
```

- **Testes de integração de ponta a ponta:** cada classe sobe a API inteira numa porta aleatória e faz requisições HTTP de verdade, com login, tokens e JSON.
- **Banco real e descartável:** o Testcontainers sobe um **MySQL 8.4** novo por execução (`TestcontainersConfiguration`, `src/test/resources/test.properties`), com as mesmas migrations do Flyway. Os testes não usam o banco do Docker Compose nem o `.env`: só precisam do Docker.
- **Dados próprios:** cada teste cria os clientes, produtos, cupons e pedidos de que precisa (`audit/AuditTestBase`), então a ordem de execução não importa.
- **Regra antes do código:** regra nova ou alterada ganha primeiro um teste na família correspondente; o `@DisplayName` cita a regra quando há uma.

### Famílias

| Família (`audit/...`) | Testes | O que verifica |
|---|---|---|
| `access` | 1003 | Acesso: a matriz de cada endpoint com visitante, cliente, administrador, super administrador e aplicação `mobile` (401, 403 ou permitido, e o 403 antes da validação do corpo); dono do recurso; conta bloqueada ou desativada; regras de privilégio e ciclo do administrador; validade dos tokens e rotação do refresh token. A matriz vem de `src/test/resources/audit/access-matrix.csv`, e o `AccessMatrixCoverageTest` falha se um endpoint do código não tiver linha (ou vice-versa). |
| `abuse` | 175 | Limites e abuso: força bruta no login e bloqueio de IP, recuperação de senha (inclusive em produção sem e-mail), limite por IP na confirmação do e-mail, simulação de cupom, paginação e ordenação absurdas, uploads inválidos, pedido de valor zero. |
| `money` | 129 | Dinheiro: cálculo do pedido conferido contra um cálculo de referência com muitas combinações de itens e cupons, limites de valor e centavos, preço congelado, conferência do total no checkout. |
| `state` | 114 | Máquinas de estado: todas as transições permitidas e proibidas de pedido, pagamento, cliente e produto; devolução; mesmo status e transições disputadas. |
| `leak` | 105 | Vazamento e *mass assignment*: campos que o cliente e o administrador não podem definir pelo corpo, dados sensíveis que não podem sair no JSON, erros sem detalhes internos. |
| `lifecycle` | 64 | Ciclos de vida: conta (desativação, reativação, prazos, anonimização), troca de e-mail, datas limite e usos do cupom, estoque do produto. |
| `concurrency` | 50 | Requisições simultâneas: pagamento duplo, cancelar ou desativar a conta enquanto paga, último uso do cupom, renovação do refresh token, cadastros e avaliações com a mesma chave única. |
| `derived` | 42 | Valores calculados: relatórios por dia, produto e categoria (data da venda, estornos, período) e média e contagem das avaliações. |
| `environment` | 31 | Ambiente: fuso da JVM diferente do fuso da loja, unicidade do e-mail com maiúsculas e acentos, várias instâncias, conferências de produção. |
| Infraestrutura | 5 | A aplicação sobe e o ambiente de testes funciona. |
| **Total** | **1718** | **Última execução: 1718 passando, 0 falhas** (cerca de 5 minutos). |

Os testes marcados com a tag `postgres` (portabilidade para PostgreSQL) ficam fora da execução padrão.

## 9.2 Coleção do Postman

A pasta `postman/` tem a coleção de testes de **todos os endpoints**, executável no Postman ou pela linha de comando com o Newman (dentro de um container Docker, sem instalar nada).

```bash
postman/run-newman.sh      # com a API rodando em localhost:8080
```

O cadastro só entra depois do código enviado por e-mail, que o Newman não lê. Por isso a coleção faz os logins de cliente com duas contas já confirmadas, que o script cria no MySQL do compose antes de rodar (e-mails `login1.<id>@teste.com` e `login2.<id>@teste.com`, senha `senha12345`, únicos por execução) e passa nas variáveis `loginEmail`, `loginId`, `login2Email` e `login2Id`. O cadastro de verdade (`POST /auth/register`) continua testado, junto com a cadeia de confirmação.

**Testes de ponta a ponta do frontend:** com a API em container, os e-mails vão para o Mailpit do compose (`http://localhost:8025`), e o teste lê o código do cadastro pela API HTTP dele (`GET /api/v1/search?query=to:"<e-mail>"`). A API da loja não tem nenhuma rota só para testes. Veja o `docs/11-frontend-integration.md`, seção 7.

| Pasta | Conteúdo |
|---|---|
| 00 Autenticação e cadastro | Login do administrador e de clientes, cadastro, e-mail repetido, confirmação do e-mail (login antes de confirmar, código errado, reenvio), renovação pelo cookie, senha errada, aplicação `mobile`, recuperação de senha |
| 01 Catálogo público | Listagem com filtros, resumo, detalhe, 404, ordenação inválida, categorias, avaliações |
| 02 Administração do catálogo | Categorias e produtos (CRUD), validação, campo desconhecido, status e histórico, produto inativo escondido, upload e download da imagem |
| 03 Cupons | CRUD, período inválido, ativar e desativar |
| 04 Minha conta | Perfil, telefones, endereços, formas de pagamento salvas, favoritos |
| 05 Carrinho | Criar e somar item, quantidade, remover, esvaziar, simular cupom válido e expirado |
| 06 Pedidos e pagamentos (cliente) | Checkout com total desatualizado (409) e com cupom, cartão recusado e aprovado, PIX pendente, cancelamento de PIX e de pedido |
| 07 Pedidos e pagamentos (administrador) | Filtros, confirmação de PIX, fluxo de status, transições inválidas, históricos |
| 08 Avaliações e devolução | Avaliar, repetir (409), nota inválida, editar, leitura pública, moderação, devolução aprovada |
| 09 Clientes | Filtros, dados sem senha, bloqueio e desbloqueio, login bloqueado |
| 10 Administradores | CRUD, administrador comum sem permissão (403), desativação e reativação |
| 11 Relatórios | Por dia, produto e categoria; período longo demais |
| 12 Segurança e isolamento | 401, 403, `mobile` escrevendo, pedido e endereço de outro cliente, token inválido |
| 13 Senha, desativação e logout | Troca de senha e de e-mail, desativação e reativação da conta, logout e renovação depois dele |
| 14 Exclusões | Exclusões recusadas por referência e exclusões permitidas |

- **175 requisições, 301 verificações** (status HTTP e, quando faz sentido, o corpo e os cabeçalhos), cobrindo os 93 endpoints.
- A coleção cria os próprios dados com um sufixo único por execução: pode rodar várias vezes no mesmo banco. Os ids criados passam de uma requisição para a outra por variáveis da coleção.
- **Última execução: 175 requisições e 301 verificações passando, 0 falhas** (cerca de 10 segundos).

## 9.3 Verificação manual

Para o que muda, além da suíte e da coleção, a API é exercitada com `curl` contra o banco do Docker Compose: caminho normal, validação, regras de negócio, 404, 401, 403 e aplicação `mobile`, paginação e filtros. Mudanças de segurança são conferidas também com `SECURITY_PROFILE=basic-security`. Depois dos testes, o banco é devolvido ao estado inicial (dados de exemplo e de demonstração).

## 9.4 Documentação como verificação

- O Hibernate valida o schema na subida (`ddl-auto=validate`): entidade e migration divergentes impedem a API de subir.
- O OpenAPI é gerado do código, então a documentação dos endpoints não fica desatualizada.
- O dicionário de dados ([capítulo 4](04-data-model.md#43-dicionário-de-dados)) foi gerado do `information_schema` do banco criado pelas migrations.
