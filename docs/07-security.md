# 7. Segurança

## 7.1 Autenticação

A API tem dois modos de autenticação, escolhidos pela variável `SECURITY_PROFILE`. Os dois usam exatamente as mesmas regras de acesso.

| Profile | Como funciona | Uso |
|---|---|---|
| `oauth-security` (padrão) | **OAuth 2, password flow, com JWT.** A aplicação (`angular` ou `mobile`) se identifica com o próprio Basic, envia e-mail e senha para `POST /oauth/token` e recebe um access token, que vai como `Authorization: Bearer` nas demais requisições. | Frontend, app e produção. |
| `basic-security` | **HTTP Basic:** e-mail e senha do usuário em toda requisição, sem token. | Demonstração e desenvolvimento; recusado com `APP_ENV=production`. |

### Tokens

| | Access token | Refresh token |
|---|---|---|
| Formato | JWT assinado com HS256 (`JWT_SECRET`, mínimo 32 caracteres) | JWT assinado com o mesmo segredo |
| Validade | 15 minutos (`JWT_EXPIRATION_MINUTES`) | 24 horas (`JWT_REFRESH_EXPIRATION_HOURS`) |
| Onde fica | Corpo da resposta; a aplicação guarda **em memória** | Cookie `refreshToken`: `HttpOnly`, `SameSite=Strict`, `Path=/oauth`, `Secure` em produção |
| Claims | `sub` (e-mail), `person_id`, `name`, `user_type`, `authorities`, `scope`, `client_id`, `token_use=access`, `iss=ace-motors-api`, `jti` | `sub`, `person_id`, `client_id`, `token_use=refresh`, `iss`, `jti` |
| Registro no banco | Não (sem estado) | Sim, tabela `refresh_token` (`jti`, revogação, rotação) |

- Cada decodificador confere o `token_use`: um refresh token nunca é aceito como access token, e vice-versa.
- **Rotação:** cada renovação troca o refresh token por um novo com um `UPDATE` atômico (`rotated_at`). O mesmo token ainda é aceito por 10 segundos (várias abas renovando ao mesmo tempo); depois disso, ou se ele foi revogado, reapresentá-lo é tratado como roubo de cookie e **todas** as sessões da pessoa são revogadas.
- **Logout** (`POST /oauth/revoke`, com o Basic da aplicação) revoga o refresh token no banco e apaga o cookie.

### Senhas

| Medida | Detalhe |
|---|---|
| Hash | BCrypt com custo 12 (`BCRYPT_STRENGTH`); 4 nos testes. |
| Tamanho | 8 caracteres a 72 **bytes** (`@MaxBytes`): acima disso o BCrypt ignoraria o resto. |
| Ordem das conferências no login | Primeiro a senha, depois o status da conta: quem não sabe a senha não descobre se a conta está bloqueada ou encerrada. |
| Troca e redefinição | Encerram todas as sessões. A senha nova não pode ser igual à atual. |
| Recuperação | Token aleatório de uso único, válido por 30 minutos; o banco guarda só o SHA-256; resposta sempre 204; no máximo 5 links por conta por hora. |
| Confirmação do e-mail | Código de 6 dígitos, 15 minutos, 5 erros por código, 5 códigos por conta por hora. O banco guarda o **HMAC-SHA256** com o segredo `EMAIL_CODE_SECRET`: um SHA-256 puro de um milhão de códigos possíveis seria revertido testando todos, e o token de recuperação não precisa disso porque é aleatório de 256 bits. Como os limites da conta podem ser gastos por quem sabe o e-mail da vítima, há também limite por IP: 10 códigos errados por hora (o IP travado é recusado antes da conferência e não gasta as tentativas de ninguém) e 3 reenvios por hora (429 + `Retry-After`). |

## 7.2 Autorização

A autorização tem **duas camadas**, e as duas precisam permitir.

```mermaid
flowchart LR
    R[Requisição] --> A{Autenticada?}
    A -->|não, rota protegida| E401[401]
    A -->|sim ou rota pública| B{RouteRules<br/>perfil da área + escopo}
    B -->|não| E403a[403]
    B -->|sim| C{"@PreAuthorize<br/>permissão da ação"}
    C -->|não| E403b[403]
    C -->|sim| D[Controller]
```

1. **Por URL (`RouteRules`)**, num filtro do Spring Security, antes do controller:
   - públicas: login, logout, cadastro e confirmação do e-mail, recuperação de senha, `GET` do catálogo, das avaliações e das imagens, e o Swagger;
   - `/me` e `/me/password`: qualquer pessoa logada;
   - `/me/**`: só `ROLE_CLIENT`;
   - `/clients`, `/orders`, `/payments`, `/coupons`, `/reports`, `/administrators`, escrita em `/products` e `/categories`, `DELETE /reviews` e `GET /products/{id}/status-history`: só `ROLE_ADMINISTRATOR`;
   - escrita em `/administrators`: só `ROLE_SUPER_ADMINISTRATOR`;
   - com token, o **escopo** da aplicação também é conferido: `GET` exige `SCOPE_read`, os demais métodos `SCOPE_write`. A aplicação `angular` recebe `read write`; a `mobile`, só `read`.
2. **Por ação (`@PreAuthorize`)**, em cada método de controller, com as permissões do banco. O `PermissionCheckInterceptor` avalia essa expressão **antes** de o corpo ser lido, para que quem não tem a permissão receba 403 e nunca os erros de validação do corpo.

### Permissões

São 23, na tabela `permission`, dadas no cadastro conforme o perfil (tabela `person_permission`) e copiadas para o token no login. O papel de perfil (`ROLE_CLIENT`, `ROLE_ADMINISTRATOR`) e o de super administrador (`ROLE_SUPER_ADMINISTRATOR`) são acrescentados no login.

| Permissão | Perfil | O que libera |
|---|---|---|
| `ROLE_REGISTER_PRODUCT` | Administrador | Cadastrar e editar produtos, mudar status, histórico de status, enviar e remover imagem |
| `ROLE_REMOVE_PRODUCT` | Administrador | Excluir produto |
| `ROLE_REGISTER_CATEGORY` | Administrador | Cadastrar e editar categorias |
| `ROLE_REMOVE_CATEGORY` | Administrador | Excluir categoria |
| `ROLE_SEARCH_CLIENT` | Administrador | Listar e consultar clientes, endereços, telefones e histórico |
| `ROLE_BLOCK_CLIENT` | Administrador | Bloquear e desbloquear clientes |
| `ROLE_SEARCH_ORDER` | Administrador | Listar e consultar pedidos e o histórico |
| `ROLE_UPDATE_ORDER_STATUS` | Administrador | Mudar o status do pedido e confirmar PIX (confirmar leva o pedido a `PAID`) |
| `ROLE_SEARCH_PAYMENT` | Administrador | Consultar pagamentos e o histórico |
| `ROLE_REGISTER_COUPON` | Administrador | Cadastrar, editar, ativar e desativar cupons |
| `ROLE_SEARCH_COUPON` | Administrador | Listar e consultar cupons |
| `ROLE_REMOVE_COUPON` | Administrador | Excluir cupom |
| `ROLE_VIEW_REPORTS` | Administrador | Relatórios de vendas |
| `ROLE_REGISTER_ADMINISTRATOR` | Administrador (+ super) | Cadastrar, editar e reativar administradores |
| `ROLE_SEARCH_ADMINISTRATOR` | Administrador | Listar e consultar administradores |
| `ROLE_REMOVE_ADMINISTRATOR` | Administrador (+ super) | Desativar administradores |
| `ROLE_MODERATE_REVIEW` | Administrador | Remover avaliações (moderação) |
| `ROLE_MANAGE_ACCOUNT` | Cliente | Endereços, telefones, formas de pagamento salvas, desativar e reativar a conta |
| `ROLE_MANAGE_CART` | Cliente | Carrinho |
| `ROLE_MANAGE_FAVORITES` | Cliente | Favoritos |
| `ROLE_PLACE_ORDER` | Cliente | Simular cupom, finalizar compra, consultar, cancelar e devolver pedidos |
| `ROLE_PAY_ORDER` | Cliente | Pagar, consultar pagamentos e cancelar PIX pendente |
| `ROLE_REVIEW_PRODUCT` | Cliente | Avaliar, editar e excluir as próprias avaliações |

A lista de cada endpoint com a permissão exigida está no [catálogo da API](08-api-reference.md). Ela também é testada: a matriz de acesso dos testes (`src/test/resources/audit/access-matrix.csv`) tem uma linha por endpoint, e um teste falha se aparecer um endpoint novo sem linha.

### Isolamento entre clientes

Na área do cliente, a pessoa vem do token (`CurrentUser.personId()`), nunca da URL ou do corpo. Os repositórios buscam o recurso junto com o dono (`findByIdAndClientId`, `...OrderClientId`): recurso de outro cliente responde **404**, como se não existisse. Id de outro dono enviado no **corpo** (ex.: `addressId`, `savedPaymentMethodId`) responde **400**.

## 7.3 Ameaças e proteções

| Ameaça | Proteção |
|---|---|
| Acesso a dados de outro cliente (IDOR) | Dono vindo do token e buscas com o id do dono; 404 para recurso alheio; testes de vazamento (`audit/leak`). |
| Escalada de privilégio | Duas camadas de autorização; papel de super exigido para gerenciar administradores; administrador do histórico vem do token, nunca do corpo; matriz de acesso testada para todos os endpoints. |
| *Mass assignment* | DTOs só com os campos editáveis; campo desconhecido no JSON → 400 (`fail-on-unknown-properties`). |
| Força bruta e *credential stuffing* | Bloqueio progressivo por e-mail (5 erros → 1 min, dobrando até 15 min) e bloqueio de IP que erra senhas em mais de 20 contas (429 + `Retry-After`). Na confirmação do e-mail, limite por IP de códigos errados e de reenvios, para ninguém gastar sozinho as tentativas de outra pessoa. |
| Enumeração de contas | Recuperação de senha sempre 204; status da conta só revelado depois da senha correta. O cadastro responde 409 para e-mail usado (escolha consciente, por clareza para quem se cadastra). |
| Roubo de token | Access token curto e em memória; refresh token em cookie `HttpOnly` (fora do alcance de JavaScript), rotacionado e revogável; reuso detectado encerra todas as sessões. |
| CSRF | API sem sessão de servidor (`STATELESS`) e autenticada por cabeçalho `Authorization`; o único uso do cookie (`/oauth/token` e `/oauth/revoke`) exige também o Basic da aplicação, e o cookie é `SameSite=Strict`. Por isso a proteção CSRF do Spring fica desligada. |
| Origem não autorizada | CORS só para `CORS_ALLOWED_ORIGINS`, com credenciais apenas para elas. |
| Vazamento de informação em erros | Todo erro sai como `[{"code", "userMessage", "developerMessage"}]` com frases próprias, sem nome de classe, SQL, tabela ou pilha; o 500 traz só um código, que também está no log. |
| Vazamento de dados pessoais | Nunca há entidade JPA, senha, hash ou token de recuperação no JSON; avaliações públicas sem id e com o nome abreviado; logs com o id da pessoa, nunca o e-mail. |
| Vazamento do banco | Senhas em BCrypt, tokens de recuperação em SHA-256, códigos de confirmação em HMAC-SHA256 com segredo fora do banco, cartões só mascarados. |
| Upload malicioso | Só WebP, conferido pelos bytes do arquivo; até 5 MB; nome aleatório (UUID) gerado pela API; servido como arquivo estático. |
| Abuso de recursos | `size` de página limitado; ordenação só por campos permitidos; simulação de cupom limitada por minuto; links de recuperação limitados por hora. |
| Condição de corrida (cobrança dupla, cupom além do limite, estoque negativo) | Trava do pedido (`SELECT ... FOR UPDATE`), `UPDATE` condicional no cupom e no estoque, chaves únicas no banco (testes em `audit/concurrency`). |
| Configuração insegura em produção | `ProductionSetup` impede a subida com Basic Auth, dados de demonstração, cookie sem `Secure`, sem `EMAIL_CODE_SECRET`, sem o super administrador inicial ou com o e-mail apontando para o Mailpit (capturador de desenvolvimento); inutiliza as senhas públicas de exemplo. |
| Segredos expostos | Tudo em variáveis de ambiente (`.env` fora do git); imagem Docker sem segredos e rodando sem root; MySQL só em `127.0.0.1`. |
| Dependências vulneráveis | Spring Boot 4.1.3, com Tomcat, Jackson e Spring Security sem vulnerabilidades conhecidas na base OSV na data da atualização. |

## 7.4 Privacidade (LGPD)

- **Minimização:** só os dados necessários para a compra; dados de cartão mascarados.
- **Direito de exclusão:** o cliente desativa a conta (`DELETE /me`) e tem 30 dias para voltar atrás; depois disso, a tarefa agendada anonimiza a conta (RN-07, RN-10). Contas bloqueadas há mais de 180 dias, sem pedido em andamento, também são anonimizadas.
- **Retenção legal:** pedidos, valores e o endereço de entrega em texto são mantidos por obrigação fiscal, desligados da identidade do cliente anonimizado.
- **Registros:** eventos de segurança (bloqueio de login, de IP, reuso de refresh token, bloqueio de cliente) vão para o log com o id da pessoa e o IP, nunca com o e-mail.
