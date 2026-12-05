# 2. Requisitos

Este capítulo lista o que a API faz (requisitos funcionais), com que qualidade (não funcionais) e sob quais regras (regras de negócio). Todos os itens estão **implementados** e cobertos por testes automatizados (capítulo de testes) e pela coleção do Postman (`postman/`).

A coluna **Quem** usa os perfis do [capítulo 1](01-overview.md#15-atores): V (visitante), C (cliente), A (administrador), S (super administrador) e Sis (tarefa agendada).

## 2.1 Requisitos funcionais

### Conta e autenticação

| ID | Requisito | Quem | Endpoints |
|---|---|---|---|
| RF-01 | Cadastrar cliente com nome, e-mail e senha, e confirmar o e-mail pelo código enviado antes do primeiro login. | V | `POST /auth/register`, `POST /auth/email-confirmation`, `POST /auth/email-confirmation/resend` |
| RF-02 | Fazer login com e-mail e senha e receber um token de acesso; renovar o token sem digitar a senha de novo. | V | `POST /oauth/token` |
| RF-03 | Sair (logout), invalidando a sessão no servidor. | C, A | `POST /oauth/revoke` |
| RF-04 | Consultar e alterar o próprio perfil (nome e e-mail). | C, A | `GET`/`PUT /me` |
| RF-05 | Trocar a própria senha. | C, A | `PUT /me/password` |
| RF-06 | Recuperar a senha esquecida por um link enviado por e-mail. | V | `POST /auth/password-recovery`, `POST /auth/password-reset` |
| RF-07 | Desativar a própria conta e reativá-la dentro do prazo. | C | `DELETE /me`, `POST /me/reactivate` |
| RF-08 | Anonimizar automaticamente as contas desativadas ou bloqueadas depois do prazo de retenção. | Sis | (tarefa agendada) |

### Dados do cliente

| ID | Requisito | Quem | Endpoints |
|---|---|---|---|
| RF-09 | Cadastrar, listar, consultar, alterar e excluir endereços de entrega. | C | `/me/addresses` |
| RF-10 | Cadastrar, listar, consultar, alterar e excluir telefones. | C | `/me/phones` |
| RF-11 | Salvar formas de pagamento (cartão de crédito, de débito ou chave PIX), trocar o apelido e excluir. | C | `/me/payment-methods` |
| RF-12 | Favoritar produtos, listar e remover favoritos. | C | `/me/favorites` |

### Catálogo

| ID | Requisito | Quem | Endpoints |
|---|---|---|---|
| RF-13 | Listar produtos com busca por nome, filtros (categoria, tipo de propulsão, faixa de preço, status), paginação e ordenação; versão resumida para listas. | V | `GET /products` |
| RF-14 | Consultar o detalhe de um produto, com categorias, média e quantidade de avaliações. | V | `GET /products/{id}` |
| RF-15 | Listar e consultar categorias (tipos de veículo e de propulsão). | V | `GET /categories` |
| RF-16 | Cadastrar, alterar e excluir categorias. | A | `POST`/`PUT`/`DELETE /categories` |
| RF-17 | Cadastrar, alterar e excluir produtos, com estoque opcional. | A | `POST`/`PUT`/`DELETE /products` |
| RF-18 | Mudar o status do produto (ativo, inativo, esgotado), registrando o histórico. | A | `PUT /products/{id}/status`, `GET /products/{id}/status-history` |
| RF-19 | Manter a galeria de imagens do produto (acrescentar, remover e reordenar; a primeira é a capa) e servir as imagens por URL. | A (envio), V (leitura) | `POST /products/{id}/images`, `DELETE /products/{id}/images/{imageId}`, `PUT /products/{id}/images/order`, `GET /uploads/**` |

### Compra

| ID | Requisito | Quem | Endpoints |
|---|---|---|---|
| RF-20 | Manter um carrinho: adicionar produto, mudar a quantidade, remover item, esvaziar e ver o total com os preços atuais. | C | `/me/cart` |
| RF-21 | Simular o desconto de um cupom antes de comprar. | C | `GET /me/coupons/validate` |
| RF-22 | Finalizar a compra (checkout) do carrinho inteiro ou de itens escolhidos, com endereço de entrega e cupom opcional. | C | `POST /me/orders` |
| RF-23 | Consultar o histórico e o detalhe dos próprios pedidos, com filtros por status e período. | C | `GET /me/orders` |
| RF-24 | Cancelar o próprio pedido enquanto aguarda pagamento. | C | `POST /me/orders/{id}/cancel` |
| RF-25 | Pagar o pedido com cartão digitado, cartão salvo ou PIX (pagamento simulado), e consultar as tentativas. | C | `/me/orders/{id}/payments`, `GET /me/payments/{id}` |
| RF-26 | Cancelar um PIX pendente para tentar outra forma de pagamento. | C | `POST /me/payments/{id}/cancel` |
| RF-27 | Pedir a devolução de um pedido entregue. | C | `POST /me/orders/{id}/return` |
| RF-28 | Cancelar automaticamente os pedidos cujo prazo de pagamento venceu. | Sis | (tarefa agendada) |

### Avaliações

| ID | Requisito | Quem | Endpoints |
|---|---|---|---|
| RF-29 | Avaliar (nota e comentário) um item de pedido entregue; editar e excluir a própria avaliação. | C | `POST /me/order-items/{id}/review`, `/me/reviews/{id}` |
| RF-30 | Ler as avaliações de um produto e o detalhe de uma avaliação, com o autor abreviado. | V | `GET /products/{id}/reviews`, `GET /reviews/{id}` |
| RF-31 | Moderar avaliações, removendo-as com um motivo. | A | `DELETE /reviews/{id}` |

### Administração

| ID | Requisito | Quem | Endpoints |
|---|---|---|---|
| RF-32 | Cadastrar, listar (com filtros), alterar, ativar/desativar e excluir cupons. | A | `/coupons` |
| RF-33 | Listar clientes com filtros e consultar dados, endereços, telefones e histórico de status. | A | `GET /clients/**` |
| RF-34 | Bloquear e desbloquear clientes, registrando o motivo. | A | `PUT /clients/{id}/status` |
| RF-35 | Listar pedidos com filtros (cliente, status, período) e consultar detalhe e histórico. | A | `GET /orders/**` |
| RF-36 | Conduzir o pedido pelo fluxo de status (enviar, entregar, cancelar, aprovar ou recusar devolução). | A | `PUT /orders/{id}/status` |
| RF-37 | Consultar pagamentos e o histórico de cada um; confirmar o recebimento de um PIX. | A | `/payments/**`, `GET /orders/{id}/payments` |
| RF-38 | Ver relatórios de vendas por dia, por produto e por categoria, num período, e baixá-los num PDF formatado. | A | `/reports/sales/*` |
| RF-39 | Cadastrar, listar, alterar, desativar e reativar administradores. | S (escrita), A (leitura) | `/administrators` |

## 2.2 Requisitos não funcionais

### Arquitetura e tecnologia

| ID | Requisito | Como é atendido |
|---|---|---|
| RNF-01 | Backend como API REST, separado do frontend, comunicando-se por HTTP/JSON. | Repositório próprio; CORS liberado só para as origens configuradas. |
| RNF-02 | Java 17 e Spring Boot. | Spring Boot 4.1 (Spring Framework 7, Security 7, Hibernate 7, Jackson 3). |
| RNF-03 | Banco relacional MySQL com schema versionado. | MySQL 8.4; migrations do Flyway V1 a V22; o Hibernate só valida (`ddl-auto=validate`). |
| RNF-04 | Configuração por ambiente, sem segredos no código. | Variáveis de ambiente lidas do `.env` (fora do git); modelo comentado no `.env.example`. |
| RNF-05 | Desenvolvimento com o banco em container. | `docker compose up -d` sobe só o MySQL. |
| RNF-06 | Entrega conteinerizada. | `Dockerfile` (imagem multi-stage, usuário sem privilégios) e `docker compose --profile full`. |

### Segurança

| ID | Requisito | Como é atendido |
|---|---|---|
| RNF-07 | Toda rota, salvo login, cadastro, recuperação de senha e leitura do catálogo, exige autenticação. | Regras por URL (`RouteRules`) e `@PreAuthorize` em cada endpoint. |
| RNF-08 | Autenticação por token com expiração. | OAuth 2 password flow; access token JWT HS256 de 15 min; refresh token de 24 h em cookie HttpOnly, com rotação e revogação. |
| RNF-09 | Autorização por ação, com permissões guardadas no banco. | 23 permissões (17 de administrador, 6 de cliente) nas tabelas `permission` e `person_permission`. |
| RNF-10 | Senhas nunca guardadas nem devolvidas em texto. | BCrypt (custo 12); nenhuma resposta traz senha, hash ou token de recuperação. |
| RNF-11 | Proteção contra força bruta e abuso. | Bloqueio progressivo do login por e-mail, bloqueio de IP, limite de links de recuperação, de códigos de confirmação errados e reenvios por IP e de simulações de cupom (429 + `Retry-After`). |
| RNF-12 | Isolamento dos dados de cada cliente. | A área do cliente usa a pessoa do token; recurso de outro cliente responde 404. |
| RNF-13 | Dados de pagamento protegidos. | Só dados mascarados são guardados (`**** 1234`); o número digitado não é gravado. |
| RNF-14 | Tratamento de dados pessoais compatível com a LGPD. | Desativação com prazo para voltar atrás e anonimização automática; logs sem e-mail. |
| RNF-15 | Configuração insegura não sobe em produção. | Com `APP_ENV=production` a API recusa Basic Auth, dados de demonstração e cookie sem `Secure`, e inutiliza as senhas de exemplo. |

### Qualidade e operação

| ID | Requisito | Como é atendido |
|---|---|---|
| RNF-16 | Respostas de erro padronizadas, em português, sem detalhes internos. | Lista `[{"code", "userMessage", "developerMessage"}]` para todo erro; 500 com código rastreável no log. |
| RNF-17 | Validação de toda entrada. | Bean Validation nos DTOs (um erro por campo); campo desconhecido no JSON → 400. |
| RNF-18 | Listagens paginadas e ordenáveis. | `page`, `size` e `sort`; ordenação só por campos permitidos. |
| RNF-19 | Consistência sob acesso simultâneo. | Trava do pedido (`SELECT ... FOR UPDATE`) e `UPDATE` condicional no estoque e no uso do cupom. |
| RNF-20 | Imagens em WebP, guardadas em disco, com só a URL no banco. | Validação pelos bytes do arquivo, até 5 MB; `multipart/form-data`; nome aleatório. |
| RNF-21 | Cache das imagens. | `Cache-Control: max-age=2592000` (30 dias) em `/uploads/**`. |
| RNF-22 | API documentada. | OpenAPI 3 gerado do código, com Swagger UI em `/swagger-ui.html`. |
| RNF-23 | API testada. | Suíte automatizada (cerca de 1600 testes contra MySQL real em Testcontainers) e coleção do Postman executável pelo Newman. |
| RNF-24 | Datas de negócio no fuso da loja. | O "dia" de cupons, filtros e relatórios segue `BUSINESS_ZONE` (`America/Sao_Paulo`); os instantes ficam em UTC. |
| RNF-25 | Pagamento simulado, sem integração financeira real. | Cartão validado pelo algoritmo de Luhn; PIX com código fictício e confirmação manual. |

## 2.3 Regras de negócio

Cada regra cita a mensagem de erro (`messages.properties`) que a API devolve quando ela é violada.

### Conta

| ID | Regra | Erro |
|---|---|---|
| RN-01 | O e-mail é único entre todas as pessoas (clientes e administradores) e é guardado sem espaços e em minúsculas. Letras acentuadas contam: `joao@` e `joão@` são contas diferentes. | 409 `email.already-in-use` |
| RN-02 | A senha tem no mínimo 8 caracteres e no máximo 72 bytes (limite do BCrypt; letra acentuada conta 2). A senha nova não pode ser igual à atual. | 400, `password.same` |
| RN-03 | Trocar o e-mail exige a senha atual, encerra todas as sessões e avisa o endereço antigo. Trocar só o nome não exige a senha. | 400 `profile.password-required`, `password.current-invalid` |
| RN-04 | Trocar ou redefinir a senha encerra todas as sessões abertas. | |
| RN-05 | A recuperação de senha sempre responde 204 (não revela se a conta existe). O link vale 30 minutos, é de uso único, o banco guarda só o SHA-256 do token, e cada conta recebe no máximo 5 links por hora. Em produção sem e-mail configurado, a recuperação fica indisponível. | 400 `password-recovery.invalid-token`; 503 `password-recovery.unavailable` |
| RN-06 | O cliente pode desativar a conta (`INACTIVE`). Isso é recusado se houver pedido pago ou enviado; pedidos aguardando pagamento são cancelados; as sessões são encerradas. | 400 `account.orders-in-progress` |
| RN-07 | Durante 30 dias depois da desativação, o cliente ainda faz login e pode reativar a conta. Depois disso, o login é recusado e a conta é anonimizada. | 400 `account.reactivation-expired`, `account.not-deactivated` |
| RN-08 | O administrador só aplica `ACTIVE` ou `BLOCKED` ao cliente e não altera conta desativada pelo titular. O bloqueio encerra as sessões e impede o login. | 400 `client.status-not-allowed`, `client.deactivated-by-owner` |
| RN-09 | Conta bloqueada há mais de 180 dias (desde o último bloqueio) e sem pedido pago ou enviado também é anonimizada. | |
| RN-10 | A anonimização troca o nome e o e-mail por valores anônimos e inutiliza a senha; apaga telefones, favoritos, carrinho, links de recuperação e códigos de confirmação; apaga os endereços e as formas de pagamento nunca usados e mascara os que estão ligados a pedidos e pagamentos; apaga o comentário das avaliações (a nota fica). Pedidos, endereço de entrega em texto (obrigação fiscal) e relatórios são mantidos. | |
| RN-11 | Cliente que não está ativo não favorita, não mexe no carrinho, não salva forma de pagamento, não compra, não paga e não avalia. | 400 `client.inactive`, `client.blocked` |
| RN-12 | Bloqueio e encerramento da conta só são revelados no login depois que a senha confere. | |
| RN-54 | No cadastro, a conta só entra depois de confirmar o e-mail com o código de 6 dígitos enviado para ele. O código vale 15 minutos, aceita 5 erros (depois disso precisa de um código novo) e só o HMAC-SHA256 dele (com o segredo `EMAIL_CODE_SECRET` do servidor) fica no banco. Reenvio: no máximo 5 códigos por conta por hora e 204 (salvo o limite por IP da RN-55). Administradores e contas de exemplo já nascem confirmados; redefinir a senha pelo link também confirma o e-mail. Em produção sem e-mail configurado, o cadastro fica indisponível. | 400 `email-confirmation.invalid-code`; 403 `auth.email-not-confirmed`; 503 `email-confirmation.unavailable` |
| RN-55 | Para ninguém gastar as tentativas e os reenvios de outra pessoa: um IP que erra 10 códigos de confirmação numa hora (em quaisquer e-mails, com conta ou não) é recusado antes da conferência, sem gastar as tentativas de nenhuma conta; um IP que pede mais de 3 reenvios numa hora também é recusado (abaixo do limite da conta, então um IP sozinho não esgota os reenvios da vítima). | 429 `email-confirmation.too-many-attempts` / `email-confirmation.too-many-resends` + `Retry-After` |

### Login e sessão

| ID | Regra | Erro |
|---|---|---|
| RN-13 | Cinco senhas erradas para o mesmo e-mail, de qualquer IP, travam o login dessa conta por 1 minuto; cada novo bloqueio dobra a espera, até 15 minutos. | 429 + `Retry-After` |
| RN-14 | Um IP que erra senhas em mais de 20 e-mails diferentes é travado. | 429 + `Retry-After` |
| RN-15 | O refresh token é trocado a cada uso. Reapresentar um token já trocado (fora da tolerância de 10 segundos para abas renovando juntas) ou revogado encerra todas as sessões da pessoa. | 401 |
| RN-16 | O token da aplicação `mobile` só lê (`GET`); qualquer escrita é recusada. | 403 |

### Administradores

| ID | Regra | Erro |
|---|---|---|
| RN-17 | Só o super administrador cria, edita, desativa e reativa administradores. Um administrador novo é comum, salvo se o super pedir `superAdmin: true`. | 403 |
| RN-18 | Excluir um administrador o **desativa** (`DISABLED`): ele não faz login nem renova o token, e o access token que sobrou não executa nenhuma ação registrada. | 400 `administrator.disabled` |
| RN-19 | Ninguém desativa a si mesmo, e o último super administrador ativo não perde o papel nem é desativado. | 400 `administrator.self-disable`, `administrator.last-super` |

### Catálogo

| ID | Regra | Erro |
|---|---|---|
| RN-20 | O nome da categoria é único, sem diferenciar maiúsculas. O tipo de veículo e a propulsão são categorias, separadas pelo grupo (`VEHICLE_TYPE` ou `TECHNOLOGY`); um produto tem várias, e o filtro por várias categorias exige todas. | 409 `category.name-in-use` |
| RN-21 | O preço do produto tem no máximo 8 dígitos inteiros e 2 decimais. | 400 |
| RN-22 | Produto `INACTIVE` só aparece para o administrador (na listagem e no detalhe); `OUT_OF_STOCK` aparece para todos. Só produto `ACTIVE` entra no carrinho e no pedido; qualquer um pode ser favoritado. | 404; 400 `product.unavailable` |
| RN-23 | Toda mudança de status do produto fica no histórico; repetir o status atual é recusado. | 400 `status.unchanged` |
| RN-24 | Estoque é opcional: vazio significa sem controle (status manual). Com estoque, o checkout recusa quantidade maior que a disponível; a baixa acontece no pagamento aprovado e, se outro pedido levou as unidades antes, o pagamento é recusado sem cobrança. Estoque zerado leva o produto a `OUT_OF_STOCK`. | 400 `product.insufficient-stock`; 409 `product.out-of-stock` |
| RN-25 | Cancelar um pedido pago ou enviado, ou aprovar uma devolução, devolve as unidades ao estoque (e o produto esgotado volta a `ACTIVE`). | |
| RN-26 | Cada imagem da galeria é só WebP (conferido pelos bytes do arquivo), até 5 MB, e o produto tem no máximo 12. O arquivo removido só é apagado depois que o banco confirma, e o novo é apagado se a gravação falhar. A reordenação precisa trazer todas as imagens do produto, uma vez cada. | 400 `image.invalid`, `product.image-limit`, `product.image-order-invalid`; 413 `image.too-large` |
| RN-27 | Produto, categoria ou cupom referenciados por outros registros (ex.: produto já vendido, categoria com produtos, cupom usado em pedido) não são excluídos: o certo é mudar o status ou desativar. Endereço usado em pedido só é desativado. Não existe exclusão definitiva de cliente, só a desativação e a anonimização. | 400 `resource.operation-not-allowed` |

### Carrinho e cupom

| ID | Regra | Erro |
|---|---|---|
| RN-28 | O carrinho é criado no primeiro acesso. Adicionar um produto que já está no carrinho soma a quantidade; cada item vai de 1 a 99 unidades. O carrinho mostra sempre o preço **atual**. | 400 `cart.quantity-limit` |
| RN-29 | O código do cupom tem de 3 a 30 letras, números, `_` ou `-`, é guardado em maiúsculas e não muda depois de usado. | 409 `coupon.code-in-use`; 400 `coupon.code-locked` |
| RN-30 | O cupom é percentual (até 100%) ou de valor fixo. A expiração não pode ser anterior ao início, e o limite de usos não pode ficar abaixo dos usos já feitos. | 400 `coupon.invalid-percentage`, `coupon.invalid-period`, `coupon.max-usage-below-current` |
| RN-31 | Para valer, o cupom precisa estar ativo, dentro da validade (no fuso da loja) e com usos sobrando. O desconto percentual é arredondado para centavos (metade para cima) e o desconto fixo nunca passa do subtotal. Não há limite de usos por cliente nem valor mínimo. | 400 `coupon.inactive`, `coupon.not-started`, `coupon.expired`, `coupon.usage-exhausted` |

### Pedido

| ID | Regra | Erro |
|---|---|---|
| RN-32 | O checkout exige cliente ativo, endereço ativo do próprio cliente e itens do carrinho com produtos ativos. Pode levar o carrinho inteiro ou só os itens escolhidos. | 400 `order.address-invalid`, `order.cart-empty`, `order.cart-item-invalid` |
| RN-33 | No checkout, o preço de cada item é **congelado** no pedido, o endereço é copiado em texto, o cupom ganha um uso e os itens saem do carrinho. Tudo acontece numa transação só. | |
| RN-34 | Se o cliente informar o total que viu (`expectedTotal`) e ele for diferente do calculado, nada é gravado. | 409 `order.price-changed` |
| RN-35 | O subtotal não passa de R$ 9.999.999.999,99. | 400 `order.total-too-large` |
| RN-36 | Pedido de total zero já nasce pago. | |
| RN-37 | O pedido tem 60 minutos, desde o checkout, para ser pago. Vencido o prazo, o pagamento é recusado e uma tarefa agendada (todo minuto) cancela o pedido. | 400 `order.payment-expired` |
| RN-38 | O status segue o fluxo: aguardando pagamento → pago ou cancelado; pago → enviado ou cancelado; enviado → entregue ou cancelado (extravio ou recusa); entregue → devolução pedida; devolução pedida → devolvido ou entregue (recusa). Devolvido e cancelado são finais. | 400 `order.invalid-transition`, `status.unchanged` |
| RN-39 | `PAID` só vem de pagamento aprovado (ou do checkout de total zero), e `RETURN_REQUESTED` só do próprio cliente. | 400 `order.paid-only-by-payment` |
| RN-40 | O cliente só cancela o pedido enquanto ele aguarda pagamento. O cancelamento devolve o uso do cupom, estorna o pagamento aprovado e recusa o PIX pendente. | 400 `order.cancel-not-allowed` |
| RN-41 | A devolução pode ser pedida em até 7 dias depois da **primeira** entrega (uma recusa não reabre o prazo). Aprovada, o pagamento é estornado e o cupom **não** volta. | 400 `order.return-not-allowed`, `order.return-expired` |
| RN-42 | Toda mudança de status do pedido fica no histórico, com o administrador que a fez (vazio quando é automática ou do próprio cliente). | |

### Pagamento (simulado)

| ID | Regra | Erro |
|---|---|---|
| RN-43 | Só se paga pedido que aguarda pagamento. Cartão digitado é aprovado se o número passa no algoritmo de Luhn e recusado se não passa; a tentativa recusada fica registrada. | 400 `payment.order-not-awaiting`, `payment.card-required` |
| RN-44 | Cartão salvo é aprovado se for do próprio cliente e do mesmo tipo do pagamento (crédito ou débito). | 400 `payment.saved-method-invalid`, `payment.method-mismatch` |
| RN-45 | PIX gera um código "copia e cola" fictício e fica pendente; enquanto houver um PIX pendente, nenhuma outra tentativa (de PIX ou cartão) é aceita para o pedido. O cliente só pode cancelar o PIX pendente; quem confirma o recebimento é o administrador. | 400 `payment.pending-exists`, `payment.not-pending-pix` |
| RN-46 | Pagamento aprovado leva o pedido a `PAID`. Ao salvar uma forma de pagamento, só os dados mascarados ficam guardados, e o cartão precisa ser válido pelo algoritmo de Luhn; depois de salvo, só o apelido muda. | 400 `card.invalid` |

### Avaliações

| ID | Regra | Erro |
|---|---|---|
| RN-47 | Só se avalia item de pedido **entregue** do próprio cliente, uma vez por item, com nota de 1 a 5. | 400 `review.order-not-delivered`; 409 `review.already-exists` |
| RN-48 | Nas rotas públicas o autor aparece abreviado (ex.: "Ana S.") e sem o id do cliente. As avaliações públicas só ordenam por `id`, `rating` e `createdAt`. | 400 `parameter.invalid` |
| RN-49 | A moderação é lógica e exige motivo: a avaliação some da listagem, do detalhe e da média, mas fica guardada com quem removeu, quando e por quê. O item continua avaliado e o cliente não edita nem apaga a avaliação removida. | 409 `review.already-exists` |
| RN-50 | O produto e os favoritos trazem a média e a quantidade de avaliações visíveis. | |

### Relatórios

| ID | Regra | Erro |
|---|---|---|
| RN-51 | A venda conta no dia em que o pedido passou a `PAID`. O estorno (pedido pago cancelado ou devolvido) entra **negativo** no dia do estorno, sem mudar o período da venda. | |
| RN-52 | O período padrão vai do dia 1 do mês até hoje, no máximo 366 dias, no fuso da loja. | 400 `report.invalid-period`, `report.period-too-long` |
| RN-53 | Por dia: pedidos e total com desconto, líquidos de estornos. Por produto e por categoria: itens vendidos e valor sem desconto; um produto com várias categorias conta em cada uma. | |

## 2.4 Correspondência com os códigos dos testes

Os nomes dos testes automatizados (`@DisplayName`) citam as regras pelos códigos `R-xx`, definidos durante a auditoria de lógica e segurança. A tabela liga cada código às regras e requisitos deste capítulo.

| Código nos testes | Assunto | Regras e requisitos |
|---|---|---|
| R-01 | Administrador desativado em vez de excluído | RN-18 |
| R-02 | Ninguém desativa a si mesmo; último super administrador | RN-19 |
| R-03 | Prazo de pagamento de 60 minutos | RN-37, RF-28 |
| R-04 | PIX confirmado pelo administrador, cancelado pelo cliente | RN-45, RF-26, RF-37 |
| R-05 | Pagamentos e cancelamentos simultâneos sem cobrança dupla | RN-43 a RN-45, RNF-19 |
| R-06 | Estoque opcional, baixa no pagamento | RN-24, RN-25 |
| R-07 | Conferência do total no checkout | RN-34 |
| R-08 | Devolução e cancelamento de pedido enviado (extravio) | RN-38, RN-41 |
| R-09 | Teto do valor do pedido | RN-35 |
| R-11 | Troca de e-mail exige a senha e encerra as sessões | RN-03 |
| R-12 | Anonimização de conta bloqueada há mais de 180 dias | RN-09 |
| R-13 | Avaliação pública sem identificar o comprador | RN-48 |
| R-14 | Moderação lógica de avaliações | RN-49 |
| R-16 | Comentário apagado na anonimização | RN-10 |
| R-17 | Bloqueio progressivo do login por e-mail e por IP | RN-13, RN-14 |
| R-18 | Recuperação de senha em produção sem e-mail | RN-05 |
| R-19 | Rotação do refresh token com tolerância para abas simultâneas | RN-15 |
| R-20 | Produto inativo escondido do catálogo público | RN-22 |
| R-21 | Venda no dia do pagamento e estorno negativo | RN-51 |
| R-22 | Período máximo dos relatórios | RN-52 |
| R-23 | Troca de imagem segura (arquivo segue a transação) | RN-26 |
| R-24 | Instantes em UTC e dia de negócio no fuso da loja | RNF-24 |
| R-25 | Testes contra MySQL 8.4 real | RNF-23 |
| R-26 | Arredondamento do desconto percentual e limite do fixo | RN-31 |

Os códigos R-10 e R-15 não têm testes: foram pontos analisados na auditoria que não mudaram o comportamento da API.
