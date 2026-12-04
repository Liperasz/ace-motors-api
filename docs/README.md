# Ace Motors API: documento de análise

Documento de análise e projeto do backend do **Ace Motors**, o e-commerce de veículos de luxo da marca fictícia Ace. Ele descreve o problema, os requisitos, as regras de negócio, os casos de uso, a modelagem do banco, a arquitetura, a segurança e a estratégia de testes da API REST deste repositório.

O documento acompanha o código: quando uma regra muda, o capítulo correspondente muda no mesmo commit. A fonte da verdade do schema são as migrations do Flyway (`src/main/resources/db/migration/`); a do contrato HTTP é o OpenAPI gerado pela própria API (`/v3/api-docs` e `/swagger-ui.html`).

## Capítulos

| # | Capítulo | Conteúdo |
|---|---|---|
| 1 | [Visão geral](01-overview.md) | Contexto, problema, objetivos, escopo, atores e visão da solução |
| 2 | [Requisitos](02-requirements.md) | Requisitos funcionais, não funcionais e regras de negócio |
| 3 | [Casos de uso](03-use-cases.md) | Diagrama de casos de uso e descrição dos principais fluxos |
| 4 | [Modelagem de dados](04-data-model.md) | Diagramas entidade-relacionamento, decisões de modelagem e dicionário de dados |
| 5 | [Diagramas de estados](05-state-diagrams.md) | Ciclo de vida do pedido, do pagamento, da conta do cliente, do produto e do administrador |

Os diagramas estão escritos em [Mermaid](https://mermaid.js.org/): o GitHub e o IntelliJ os desenham a partir do texto.

## Convenções

- **Identificadores:** `RF-xx` (requisito funcional), `RNF-xx` (não funcional), `RN-xx` (regra de negócio) e `UC-xx` (caso de uso). Os números são estáveis: um item removido não tem o número reaproveitado.
- **Nomes técnicos** (tabelas, colunas, classes, endpoints e status) aparecem como estão no código, em inglês e em `monoespaçado`.
- **Perfis:** *visitante* (sem login), *cliente*, *administrador* e *super administrador*.
