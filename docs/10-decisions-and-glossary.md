# 10. Decisões, limitações e glossário

## 10.1 Decisões de projeto

| ID | Decisão | Alternativa descartada | Motivo |
|---|---|---|---|
| D-01 | API REST separada do frontend, em repositórios diferentes. | Aplicação única com páginas renderizadas no servidor. | O mesmo backend atende o site e um futuro app; cada parte evolui e é implantada sozinha. |
| D-02 | Tipo de veículo e propulsão são **categorias** (um produto tem várias). | Campos fixos `tipo` e `propulsao` no produto. | Um filtro só (`categoryId`) serve para os dois; novos agrupamentos não mudam o schema. |
| D-03 | Login OAuth 2 (password flow) escrito à mão, com JWT. | Servidor de autorização separado; sessão no servidor. | O servidor de autorização antigo do Spring não existe nas versões atuais, e um servidor separado seria peso demais para um sistema deste porte; o JWT mantém a API sem estado. |
| D-04 | Refresh token em cookie `HttpOnly` com rotação e registro no banco. | Refresh token no corpo, guardado no `localStorage`. | JavaScript não lê o cookie (proteção contra XSS); o registro permite logout de verdade e detectar reuso. |
| D-05 | Permissões no banco, conferidas por URL **e** por método. | Só papéis fixos no código. | Autorização fina por ação, e a primeira camada barra o perfil errado antes de qualquer outra coisa. |
| D-06 | Área do cliente em `/me/...`, com o usuário vindo do token. | `/clients/{id}/...` com o id na URL. | Impede por construção que um cliente acesse dados de outro mudando o id. |
| D-07 | Preço congelado no item do pedido e snapshot do pedido. | Ler o preço e o endereço atuais. | O pedido é um documento: não pode mudar quando o catálogo ou o cadastro mudam. |
| D-08 | Pagamento simulado (Luhn e PIX fictício confirmado pelo administrador). | Integração com um gateway de pagamento. | Fora do escopo; o fluxo de estados é o mesmo de um gateway real, então a troca futura fica localizada no `PaymentService`. |
| D-09 | Históricos de status em tabelas próprias. | Só a coluna de status atual. | Auditoria (quem, quando, por quê) e fonte dos relatórios. |
| D-10 | Relatórios a partir do histórico de status: venda no dia do `PAID`, estorno negativo no dia do estorno. | Agrupar pela data de criação do pedido. | Reflete o caixa: pedido criado e não pago não é venda, e o estorno não reescreve o passado. |
| D-11 | Agrupamento por dia feito em Java, no fuso da loja. | `CONVERT_TZ` no SQL. | O MySQL do container não tem as tabelas de fuso, e São Paulo teve horário de verão até 2019. |
| D-12 | Exclusão lógica onde há histórico (administrador desativado, endereço inativo, avaliação moderada, conta anonimizada). | Exclusão física. | Mantém pedidos, pagamentos e auditoria íntegros. |
| D-13 | Moderação lógica de avaliações, com motivo e autor. | Apagar a avaliação. | Rastreabilidade da moderação; o item continua avaliado, então o cliente não reescreve uma avaliação removida. |
| D-14 | Prazo de 60 minutos para pagar, com cancelamento automático. | Pedido aguardando para sempre. | Libera o uso do cupom e não deixa pedidos órfãos. |
| D-15 | Estoque opcional (`stock_quantity` vazio = sem controle). | Estoque obrigatório. | Veículos sob encomenda não têm estoque; os de pronta entrega têm. |
| D-16 | Baixa do estoque no pagamento aprovado, não no checkout. | Reservar no checkout. | Pedido não pago não segura unidade; a disputa pela última unidade é resolvida no `UPDATE` condicional. |
| D-17 | Erros em lista `[{code, userMessage, developerMessage}]` com mensagens próprias; o `code` é a chave da mensagem, estável para o frontend decidir sem depender do texto. | Formato padrão do Spring (`ProblemDetail`). | Uma mensagem por campo, pronta para a tela, e nenhuma informação interna. |
| D-18 | `open-in-view` ligado. | Consultas com `JOIN FETCH` em cada service. | Simplicidade: os DTOs leem relacionamentos `LAZY` no controller; o volume do sistema não justifica a otimização. |
| D-19 | Migrations editáveis enquanto não há produção. | Uma migration corretiva para cada ajuste. | Histórico de schema limpo; nenhum banco real depende das versões aplicadas. |
| D-20 | Imagens em disco, com só a URL no banco, e cache de 30 dias. | Imagem em Base64 no banco. | Banco menor e imagem servida como arquivo estático, que o navegador guarda em cache. |
| D-21 | Sem Lombok nem MapStruct. | Geração de código. | Código explícito, fácil de ler e de explicar. |
| D-22 | Testes de integração contra MySQL real (Testcontainers). | Banco em memória (H2). | Os testes pegam o que só o MySQL faz: collation, `FOR UPDATE`, `CHECK`, tipos. |
| D-23 | O cadastro responde 409 para e-mail já usado. | Resposta genérica no cadastro. | Clareza para quem se cadastra; o login e a recuperação continuam sem revelar contas. |
| D-24 | Em desenvolvimento os e-mails vão para o Mailpit (capturador SMTP do compose), de onde os testes do frontend leem o código do cadastro. | Endpoint que devolve o código, ligado só num profile de testes. | A API não ganha uma rota que, ligada por engano, entregaria o código de qualquer conta; o envio testado é o mesmo da produção (SMTP, HTML, banner). A produção recusa `MAIL_HOST=mailpit`. |

## 10.2 Limitações aceitas

| Limitação | Impacto | Como evoluir |
|---|---|---|
| O limite de tentativas de login fica na memória da API. | Com várias instâncias, cada uma conta separado; reiniciar zera a contagem. | Guardar as tentativas num armazenamento compartilhado (ex.: Redis). |
| As imagens ficam no disco da instância. | Várias instâncias não compartilham os arquivos. | Armazenamento de objetos (ex.: S3) ou volume compartilhado. |
| As migrations são escritas para MySQL. | Trocar de banco exige portar o schema (o schema de teste para PostgreSQL não acompanha as versões mais novas). | Manter o schema portável em paralelo, se a troca virar requisito. |
| Pagamento simulado. | Nenhuma cobrança real. | Integrar um gateway no `PaymentService`, mantendo os mesmos status. |
| Sem frete, nota fiscal ou logística. | A entrega é registrada manualmente pelo administrador. | Integração com transportadoras e emissão de nota. |

## 10.3 Evolução do projeto

O desenvolvimento seguiu quatro etapas, cada passo numa branch própria, com a suíte de testes verde antes de cada merge:

1. **Modelagem:** schema inicial e dados de exemplo versionados com Flyway.
2. **Funcionalidades:** catálogo, conta, carrinho, cupons, checkout, pagamento simulado, avaliações, administração e relatórios; correção dos defeitos encontrados numa varredura de lógica (pedido pago sem pagamento, acentos corrompidos nos dados de exemplo, erro 500 com pilha, ordenação que repetia linhas, valor que estourava a coluna, entre outros).
3. **Segurança:** BCrypt, Basic Auth, permissões no banco, login OAuth 2 com JWT, refresh token em cookie com rotação, CORS, área `/me`, ciclo de vida da conta, recuperação de senha, documentação OpenAPI, cache e limites de tentativas.
4. **Auditoria de lógica e segurança:** cerca de 1500 testes adversariais (permissões, estados, dinheiro, concorrência, vazamento, abuso, ambiente e relatórios) e uma revisão pelo OWASP Top 10, que levaram a 26 regras novas ou corrigidas e 6 correções de segurança: prazo de pagamento, confirmação do PIX pelo administrador, devolução, estoque, conferência do total, super administrador, moderação lógica, relatórios pela data do pagamento, endurecimento do login e da produção, atualização de dependências.

## 10.4 Glossário

| Termo | Significado |
|---|---|
| **Access token** | Token JWT de curta duração (15 min) enviado em toda requisição para provar quem é o usuário. |
| **Anonimização** | Troca irreversível dos dados pessoais de uma conta por valores anônimos, mantendo pedidos e relatórios. |
| **BCrypt** | Algoritmo de hash de senhas, lento de propósito para dificultar ataques de força bruta. |
| **Checkout** | Finalização da compra: transforma itens do carrinho num pedido. |
| **CORS** | Regra do navegador que só deixa um site chamar a API se a API autorizar a origem dele. |
| **DTO** | Objeto que define o formato de entrada ou saída de um endpoint, separado da entidade do banco. |
| **Ficha técnica** | Lista ordenada de especificações do produto (rótulo e valor), diferente para cada tipo de veículo. |
| **Galeria** | Imagens de um produto em ordem; a primeira é a capa mostrada no catálogo. |
| **Estorno** | Devolução simulada do valor de um pagamento aprovado (status `REFUNDED`). |
| **Flyway** | Ferramenta que aplica as migrations do banco em ordem de versão e registra o que já foi aplicado. |
| **JasperReports** | Biblioteca que preenche um modelo (`.jrxml`) com dados e gera o relatório em PDF. |
| **JWT** | *JSON Web Token*: token assinado que carrega informações (claims) sobre o usuário. |
| **Luhn** | Algoritmo de dígito verificador usado nos números de cartão; aqui decide se o pagamento simulado é aprovado. |
| **Migration** | Script SQL versionado que cria ou altera o schema do banco. |
| **Moderação lógica** | Remoção que esconde a avaliação sem apagá-la, guardando quem removeu e por quê. |
| **OAuth 2 (password flow)** | Padrão de autorização em que a aplicação troca e-mail e senha do usuário por um token. |
| **OpenAPI / Swagger** | Descrição padronizada dos endpoints da API, gerada do código, e a interface que a mostra e testa. |
| **Permissão** | Direito de executar uma ação (ex.: `ROLE_REGISTER_PRODUCT`), guardado no banco e copiado para o token. |
| **PIX "copia e cola"** | Código de pagamento PIX; aqui é fictício e o recebimento é confirmado pelo administrador. |
| **Refresh token** | Token de longa duração (24 h), guardado em cookie, usado só para obter um novo access token. |
| **Rotação** | Troca do refresh token por um novo a cada uso; reapresentar um antigo indica roubo. |
| **Snapshot do pedido** | Cópia imutável do endereço e do total no momento da compra. |
| **Super administrador** | Administrador com o papel extra de gerenciar outros administradores. |
| **Testcontainers** | Biblioteca que sobe containers Docker (aqui, um MySQL) durante os testes. |
| **Escopo** | Permissão da aplicação que pediu o token: `read` (só leitura) ou `write` (escrita). |
