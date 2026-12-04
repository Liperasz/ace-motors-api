# 1. Visão geral

## 1.1 Contexto

A **Ace** é um grupo empresarial fictício do segmento de extremo luxo. A **Ace Motors** é a divisão de mobilidade do grupo e vende **veículos da marca própria Ace**: modelos que não existem no mercado, mas que poderiam existir, com tecnologia atual (elétricos, híbridos e a combustão) e sem nenhuma proposta futurista. Todos os produtos levam o nome Ace seguido de um nome de modelo em inglês (ex.: *Ace Voltage R*, *Ace Whirlwind H6*), e as imagens são geradas por IA.

O catálogo cobre todo tipo de veículo, sempre no segmento premium:

| Tipo | Exemplos |
|---|---|
| Carros | superesportivos, hipercarros e sedãs de luxo |
| Motos | superbikes e motocicletas de luxo |
| Micromobilidade | patinetes e bicicletas elétricas de alto desempenho |
| Helicópteros | executivos e de uso pessoal |
| Jatos executivos | de curto e longo alcance |
| Embarcações | lanchas e iates |

Além do tipo, cada veículo é classificado pela **propulsão**: elétrico, híbrido ou a combustão.

## 1.2 Problema

A Ace Motors precisa de um canal de venda direta, em que:

- o cliente encontre os veículos por tipo, propulsão e faixa de preço, veja as avaliações de quem já comprou e finalize a compra sem intermediários;
- a loja controle o catálogo, os preços, os cupons, o andamento dos pedidos e os pagamentos, e acompanhe as vendas;
- os dados pessoais e de pagamento dos clientes sejam tratados com o cuidado esperado de uma marca de luxo e exigido pela LGPD.

## 1.3 Objetivos

| # | Objetivo |
|---|---|
| O1 | Expor o catálogo publicamente, com busca, filtros, ordenação e paginação. |
| O2 | Permitir que o cliente gerencie a própria conta, monte o carrinho, aplique cupons, compre e pague (de forma simulada) com cartão ou PIX. |
| O3 | Acompanhar o pedido por todo o ciclo de vida: pagamento, envio, entrega, devolução e cancelamento, com histórico de cada mudança. |
| O4 | Dar à administração ferramentas de gestão (catálogo, cupons, clientes, pedidos, pagamentos, administradores, moderação) e relatórios de vendas. |
| O5 | Proteger contas e dados com autenticação por token, permissões por ação, proteção contra força bruta e ciclo de vida da conta compatível com a LGPD. |
| O6 | Entregar uma API documentada, testada automaticamente e pronta para rodar em containers. |

## 1.4 Escopo

**Dentro do escopo (este repositório):**

- API REST em Spring Boot que atende o frontend web e, em modo só leitura, um futuro aplicativo móvel;
- cadastro, login, perfil, recuperação de senha e desativação da conta do cliente;
- catálogo de produtos e categorias, com imagens;
- favoritos, carrinho, cupons, checkout e pedidos;
- pagamento **simulado** por cartão (algoritmo de Luhn), cartão salvo e PIX (com confirmação pelo administrador);
- devolução, estorno e controle opcional de estoque;
- avaliações de produtos e moderação;
- área administrativa e relatórios de vendas;
- tarefas agendadas (cancelamento de pedidos não pagos e anonimização de contas);
- banco versionado com Flyway, documentação OpenAPI, suíte de testes automatizada e coleção do Postman.

**Fora do escopo:**

| Item | Motivo |
|---|---|
| Interface web | Fica no repositório `ace-motors-web` (Angular), que consome esta API. |
| Integração com banco, operadora de cartão ou PSP de PIX | O pagamento é simulado; uma integração real seria uma evolução futura. |
| Cálculo de frete, nota fiscal e logística | A loja trata a entrega fora do sistema; a API só registra o andamento (enviado, entregue). |
| Compra sem cadastro (convidado) | Só clientes autenticados compram. |
| Várias instâncias da API ao mesmo tempo | O limite de tentativas de login e as imagens ficam na memória e no disco de uma instância. |

## 1.5 Atores

| Ator | Quem é | O que faz |
|---|---|---|
| **Visitante** | Qualquer pessoa, sem login | Navega pelo catálogo e pelas avaliações, cria a conta, pede a recuperação de senha. |
| **Cliente** | Pessoa cadastrada pelo próprio site | Gerencia a conta, endereços, telefones e formas de pagamento; favorita; compra; paga; acompanha, cancela e devolve pedidos; avalia o que recebeu. |
| **Administrador** | Funcionário da loja | Mantém o catálogo e os cupons; consulta e bloqueia clientes; conduz os pedidos; confirma PIX; modera avaliações; vê os relatórios. |
| **Super administrador** | Administrador com o papel extra de super | Tudo o que o administrador faz e, além disso, cria, edita, desativa e reativa administradores. |
| **Sistema (tarefas agendadas)** | A própria API, em horários definidos | Cancela pedidos cujo prazo de pagamento venceu e anonimiza contas encerradas ou bloqueadas há muito tempo. |
| **Aplicação cliente** | O frontend `angular` ou o app `mobile` | Identifica-se no login com o próprio segredo; o `mobile` só recebe permissão de leitura. |

## 1.6 Visão da solução

```mermaid
flowchart LR
    V[Visitante / Cliente / Administrador] -->|navegador| WEB[ace-motors-web<br/>Angular]
    WEB -->|HTTP + JSON<br/>Bearer JWT| API[ace-motors-api<br/>Spring Boot]
    APP[App mobile<br/>só leitura] -.->|HTTP + JSON| API
    API -->|JPA / Flyway| DB[(MySQL 8.4)]
    API -->|arquivos WebP| UP[/uploads/]
    API -->|SMTP opcional| MAIL[Servidor de e-mail]
```

- **Arquitetura:** API REST separada do frontend (multirepo), comunicação por HTTP/JSON.
- **Persistência:** MySQL 8.4; o schema é criado e versionado pelo Flyway, e o Hibernate só confere se as entidades batem com as tabelas.
- **Segurança:** OAuth 2 (password flow) com access token JWT de 15 minutos e refresh token em cookie HttpOnly; permissões por ação guardadas no banco.
- **Execução:** em desenvolvimento, só o MySQL roda no Docker; na entrega, MySQL e API rodam em containers com Docker Compose.

Os detalhes de cada parte estão nos capítulos seguintes.
