# 4. Modelagem de dados

O banco é um **MySQL 8.4** com **29 tabelas**, criadas e alteradas só pelas migrations do Flyway (`src/main/resources/db/migration/`, V1 a V22). As entidades JPA (`entity/`) espelham essas tabelas, e a API não sobe se as duas divergirem (`spring.jpa.hibernate.ddl-auto=validate`).

## 4.1 Diagramas entidade-relacionamento

O modelo está dividido em três diagramas para ficar legível. Cada diagrama mostra as chaves e as colunas principais; o [dicionário de dados](#43-dicionário-de-dados) traz todas as colunas. Notação: `||` exatamente um, `o|` zero ou um, `|{` um ou mais, `o{` zero ou mais.

### Pessoas, contas e segurança

```mermaid
erDiagram
    person ||--o| client : "é um"
    person ||--o| administrator : "é um"
    person ||--o{ address : "tem"
    person ||--o{ phone : "tem"
    person ||--o{ person_permission : "recebe"
    permission ||--o{ person_permission : "é dada em"
    person ||--o{ refresh_token : "abre sessão"
    person ||--o{ password_recovery : "pede"
    person ||--o{ email_confirmation : "confirma o e-mail com"
    client ||--o{ client_status_history : "muda de status"
    administrator |o--o{ client_status_history : "registra"
    client ||--o{ saved_payment_method : "salva"

    person {
        bigint id PK
        varchar name
        varchar email UK
        varchar password_hash
        datetime email_confirmed_at
    }
    client {
        bigint id PK, FK
        enum status
        datetime deactivated_at
        datetime anonymized_at
    }
    administrator {
        bigint id PK, FK
        enum status
        boolean super_admin
    }
    address {
        bigint id PK
        bigint person_id FK
        varchar zip_code
        boolean active
    }
    phone {
        bigint id PK
        bigint person_id FK
        varchar number
    }
    permission {
        bigint id PK
        varchar description UK
        enum profile
    }
    person_permission {
        bigint person_id PK, FK
        bigint permission_id PK, FK
    }
    refresh_token {
        bigint id PK
        varchar jti UK
        bigint person_id FK
        datetime revoked_at
        datetime rotated_at
    }
    password_recovery {
        bigint id PK
        bigint person_id FK
        varchar token UK
        boolean used
    }
    email_confirmation {
        bigint id PK
        bigint person_id FK
        varchar code_hash
        int attempts
        boolean used
    }
    client_status_history {
        bigint id PK
        bigint client_id FK
        bigint changed_by_id FK
        enum new_status
    }
    saved_payment_method {
        bigint id PK
        bigint client_id FK
        enum type
        varchar masked_data
    }
```

### Catálogo, favoritos, carrinho e cupom

```mermaid
erDiagram
    product ||--o{ product_category : "pertence a"
    category ||--o{ product_category : "agrupa"
    product ||--o{ product_spec : "tem na ficha"
    product ||--o{ product_image : "tem na galeria"
    category ||--o{ category_spec_template : "sugere rótulos"
    product ||--o{ product_status_history : "muda de status"
    administrator |o--o{ product_status_history : "registra"
    client ||--o{ favorite : "favorita"
    product ||--o{ favorite : "é favoritado"
    client ||--o| cart : "tem"
    cart ||--o{ cart_item : "contém"
    product ||--o{ cart_item : "está em"

    category {
        bigint id PK
        varchar name UK
        enum category_group
        int display_order
    }
    product {
        bigint id PK
        varchar name
        decimal price
        enum status
        int stock_quantity
        varchar long_description
    }
    product_image {
        bigint id PK
        bigint product_id FK
        varchar url
        int position
    }
    product_category {
        bigint product_id PK, FK
        bigint category_id PK, FK
    }
    product_spec {
        bigint product_id PK, FK
        int position PK
        varchar label
        varchar value
    }
    category_spec_template {
        bigint category_id PK, FK
        int position PK
        varchar label
    }
    product_status_history {
        bigint id PK
        bigint product_id FK
        bigint changed_by_id FK
        enum new_status
    }
    favorite {
        bigint id PK
        bigint client_id FK
        bigint product_id FK
    }
    cart {
        bigint id PK
        bigint client_id FK, UK
    }
    cart_item {
        bigint id PK
        bigint cart_id FK
        bigint product_id FK
        int quantity
    }
    coupon {
        bigint id PK
        varchar code UK
        enum type
        decimal value
        int max_usage
        int current_usage
    }
```

O cupom não se liga ao carrinho: ele só é aplicado no checkout e fica registrado no pedido (próximo diagrama).

### Pedido, pagamento e avaliação

```mermaid
erDiagram
    client ||--o{ orders : "faz"
    address ||--o{ orders : "recebe"
    coupon |o--o{ orders : "desconta"
    orders ||--|{ order_item : "contém"
    product ||--o{ order_item : "é vendido em"
    orders ||--|| order_snapshot : "é copiado em"
    orders ||--|{ order_status_history : "muda de status"
    administrator |o--o{ order_status_history : "registra"
    orders ||--o{ payment : "é pago por"
    saved_payment_method |o--o{ payment : "é usada em"
    payment ||--|{ payment_status_history : "muda de status"
    administrator |o--o{ payment_status_history : "registra"
    order_item ||--o| review : "é avaliado em"
    administrator |o--o{ review : "modera"

    orders {
        bigint id PK
        bigint client_id FK
        bigint address_id FK
        bigint coupon_id FK
        enum status
        decimal subtotal
        decimal discount
        decimal total
    }
    order_item {
        bigint id PK
        bigint order_id FK
        bigint product_id FK
        int quantity
        decimal unit_price
    }
    order_snapshot {
        bigint id PK
        bigint order_id FK, UK
        varchar address_snapshot
        decimal total_snapshot
    }
    order_status_history {
        bigint id PK
        bigint order_id FK
        bigint changed_by_id FK
        enum previous_status
        enum new_status
    }
    payment {
        bigint id PK
        bigint order_id FK
        bigint payment_method_id FK
        enum method
        enum status
        decimal amount
        varchar transaction_code
    }
    payment_status_history {
        bigint id PK
        bigint payment_id FK
        bigint changed_by_id FK
        enum new_status
    }
    review {
        bigint id PK
        bigint order_item_id FK, UK
        int rating
        datetime removed_at
        bigint removed_by_id FK
    }
```

## 4.2 Decisões de modelagem

| Decisão | Motivo |
|---|---|
| **Herança `JOINED`**: `person` guarda o que é comum (nome, e-mail, senha) e `client` e `administrator` usam o mesmo `id`. | Um e-mail só, único entre clientes e administradores, e um login só para os dois perfis. Por isso o primeiro cliente dos dados de exemplo tem o id 2 (o 1 é o administrador). |
| **Preço congelado em `order_item.unit_price`** e **cópia do pedido em `order_snapshot`**. | O pedido não pode mudar quando o produto muda de preço, o endereço é editado ou a conta é anonimizada. O endereço de entrega em texto fica guardado por obrigação fiscal. |
| **Tabelas de histórico** (`*_status_history`) para cliente, produto, pedido e pagamento. | Rastreabilidade: quem mudou, quando, de qual status para qual e por quê. É também a fonte dos relatórios de vendas (a venda conta no dia em que o pedido passou a `PAID`). |
| **`changed_by_id` opcional** nos históricos. | Vazio quando a mudança é automática (tarefa agendada, estoque zerado) ou do próprio cliente; preenchido com o administrador do token quando é ele quem age. |
| **Status como `ENUM`** no banco e `@Enumerated(EnumType.STRING)` no Java. | O valor gravado é legível e não depende da ordem das constantes no código. |
| **Valores em `DECIMAL(12,2)`**. | Sem erro de arredondamento de ponto flutuante; o teto de R$ 9.999.999.999,99 é conferido antes de gravar. |
| **Instantes em UTC** (`datetime(6)`, `hibernate.jdbc.time_zone=UTC`) e **datas de calendário em `date`** (validade do cupom). | O "dia" de negócio é calculado no fuso da loja (`BUSINESS_ZONE`), independentemente do fuso do servidor. |
| **Exclusão lógica** onde o histórico importa: `address.active`, `administrator.status = DISABLED`, `review.removed_at`, `client.anonymized_at`. | Pedidos, pagamentos e moderação continuam íntegros e auditáveis. |
| **Chaves únicas compostas**: `cart_item (cart_id, product_id)`, `favorite (client_id, product_id)`, `review (order_item_id)`. | O próprio banco impede item repetido no carrinho, favorito duplicado e duas avaliações do mesmo item, inclusive com requisições simultâneas (que viram 409). |
| **Restrições `CHECK`**: quantidade > 0 no carrinho e no pedido, nota de 1 a 5, estoque vazio ou ≥ 0. | Última barreira contra dado inválido, além da validação da API. |
| **Só o hash** do token de recuperação (SHA-256), do código de confirmação do e-mail (HMAC-SHA256 com segredo do servidor) e da senha (BCrypt); **só o dado mascarado** da forma de pagamento. | Um vazamento do banco não entrega senhas, links válidos nem números de cartão. |
| **Contador de uso do cupom e estoque** alterados só por `UPDATE` condicional (`current_usage < max_usage`, `stock_quantity >= quantidade`). | Duas compras simultâneas nunca passam do limite. |
| **Permissões no banco** (`permission` e `person_permission`). | O conjunto de ações de cada pessoa vem do banco e entra no token no login. |

## 4.3 Dicionário de dados

Gerado a partir do `information_schema` do banco criado pelas migrations. **Chave:** PK (primária), FK (estrangeira, com a tabela de destino) e UK (única; quando composta, as colunas aparecem entre parênteses).

### Pessoas e contas

#### `person`

Dados comuns a toda pessoa que entra no sistema. É a raiz da herança: `client` e `administrator` usam o mesmo `id`.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `name` | varchar(255) | sim |  | Nome completo. |
| `email` | varchar(255) | sim | UK | E-mail de login, sem espaços e em minúsculas; único entre todas as pessoas, diferenciando acento (collation `utf8mb4_0900_as_ci`). |
| `password_hash` | varchar(255) | sim |  | Hash BCrypt da senha. |
| `email_confirmed_at` | datetime | não |  | Quando o e-mail foi confirmado pelo código do cadastro (nulo = ainda não entra). Administradores e contas de exemplo nascem com a data. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |
| `updated_at` | datetime | sim |  | Última alteração (UTC). |

#### `client`

Cliente da loja (especialização de `person`), com o ciclo de vida da conta.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK, FK → `person` | Mesmo id da `person`. |
| `status` | enum | sim |  | `ACTIVE`, `INACTIVE` (desativada pelo titular) ou `BLOCKED` (bloqueada pelo administrador). |
| `deactivated_at` | datetime | não |  | Quando o titular desativou a conta (começa o prazo de reativação). |
| `anonymized_at` | datetime | não |  | Quando a conta foi anonimizada. |

#### `administrator`

Funcionário da loja (especialização de `person`).

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK, FK → `person` | Mesmo id da `person`. |
| `status` | enum | sim |  | `ACTIVE` ou `DISABLED` (desativado, não faz login). |
| `super_admin` | boolean | sim |  | Se pode gerenciar administradores. |

#### `client_status_history`

Cada mudança de status do cliente: desativação, reativação, bloqueio e desbloqueio.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `client_id` | bigint | sim | FK → `client` | Cliente. |
| `changed_by_id` | bigint | não | FK → `administrator` | Administrador que fez a mudança; vazio se foi automática ou do próprio cliente. |
| `previous_status` | enum | sim |  | Status anterior. |
| `new_status` | enum | sim |  | Status novo. |
| `update_notes` | varchar(255) | sim |  | Observação de quem mudou (ou o motivo automático). |
| `update_time` | datetime | sim |  | Quando a mudança aconteceu (UTC). |

#### `address`

Endereços de entrega. Endereço usado em pedido não é apagado, só desativado.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `person_id` | bigint | sim | FK → `person` | Dono do endereço. |
| `street` | varchar(255) | sim |  | Logradouro. |
| `number` | varchar(255) | sim |  | Número. |
| `complement` | varchar(255) | não |  | Complemento. |
| `neighborhood` | varchar(255) | sim |  | Bairro. |
| `city` | varchar(255) | sim |  | Cidade. |
| `state` | varchar(255) | sim |  | UF (duas letras). |
| `zip_code` | varchar(255) | sim |  | CEP. |
| `active` | boolean | sim |  | Falso quando o cliente excluiu um endereço já usado em pedido. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

#### `phone`

Telefones de contato.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `person_id` | bigint | sim | FK → `person` | Dono do telefone. |
| `number` | varchar(255) | sim |  | Número com DDD, 10 ou 11 dígitos. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

#### `saved_payment_method`

Cartões e chaves PIX salvos pelo cliente, só com os dados mascarados.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `client_id` | bigint | sim | FK → `client` | Dono. |
| `type` | enum | sim |  | `CREDIT_CARD`, `DEBIT_CARD` ou `PIX`. |
| `nickname` | varchar(255) | sim |  | Apelido dado pelo cliente (único campo editável). |
| `masked_data` | varchar(255) | sim |  | Dado mascarado: `**** 1234` ou a chave PIX parcialmente escondida. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

### Segurança

#### `permission`

Permissões do sistema (23), cada uma de um perfil.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `description` | varchar(50) | sim | UK | Nome da permissão (ex.: `ROLE_REGISTER_PRODUCT`). |
| `profile` | enum | sim |  | `ADMINISTRATOR` ou `CLIENT`. |

#### `person_permission`

Permissões de cada pessoa, dadas no cadastro conforme o perfil.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `person_id` | bigint | sim | PK, FK → `person` | Pessoa. |
| `permission_id` | bigint | sim | PK, FK → `permission` | Permissão. |

#### `refresh_token`

Sessões abertas: um registro por refresh token emitido, para revogar e detectar reuso.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `jti` | varchar(36) | sim | UK | Identificador único do token (claim `jti` do JWT). |
| `person_id` | bigint | sim | FK → `person` | Dono da sessão. |
| `client_id` | varchar(50) | sim |  | Aplicação que fez o login (`angular` ou `mobile`). |
| `expires_at` | datetime | sim |  | Fim da validade (24 h). |
| `revoked_at` | datetime | não |  | Quando foi revogado (logout, troca de senha, bloqueio...). |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |
| `rotated_at` | datetime | não |  | Quando foi trocado por um novo; reapresentá-lo depois da tolerância revoga todas as sessões. |

#### `password_recovery`

Links de recuperação de senha. Guarda só o hash do token.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `person_id` | bigint | sim | FK → `person` | Pessoa que pediu. |
| `token` | varchar(255) | sim | UK | SHA-256 do token do link (o token em si não é guardado). |
| `used` | boolean | sim |  | Se o link já foi usado. |
| `expires_at` | datetime | sim |  | Fim da validade (30 min). |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

#### `email_confirmation`

Códigos de confirmação do e-mail no cadastro. Guarda só o hash do código.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `person_id` | bigint | sim | FK → `person` | Pessoa que se cadastrou. |
| `code_hash` | varchar(255) | sim |  | HMAC-SHA256 do código de 6 dígitos com o segredo `EMAIL_CODE_SECRET` (o código em si não é guardado; sem o segredo, o hash não revela o código). |
| `attempts` | int | sim |  | Erros de digitação neste código (5 invalidam o código). |
| `used` | boolean | sim |  | Se o código já foi usado ou substituído por um reenvio. |
| `expires_at` | datetime | sim |  | Fim da validade (15 min). |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

### Catálogo

#### `category`

Categorias do catálogo: tipos de veículo e tipos de propulsão.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `name` | varchar(255) | sim | UK | Nome, único sem diferenciar maiúsculas. |
| `description` | varchar(255) | não |  | Descrição. |
| `category_group` | enum | sim |  | `VEHICLE_TYPE` (Carros, Motos...) ou `TECHNOLOGY` (Elétricos, Combustão, Híbridos). |
| `display_order` | int | não |  | Ordem de exibição dentro do grupo (ex.: a faixa de tipos de veículo da página inicial). |

#### `product`

Veículos à venda.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `name` | varchar(255) | sim |  | Nome do modelo (ex.: Ace Voltage R). |
| `description` | varchar(255) | não |  | Descrição curta (uma frase). |
| `long_description` | varchar(5000) | não |  | Texto editorial da página do veículo. |
| `price` | decimal(12,2) | sim |  | Preço atual (até 8 dígitos inteiros). |
| `status` | enum | sim |  | `ACTIVE`, `INACTIVE` (fora do catálogo público) ou `OUT_OF_STOCK`. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |
| `updated_at` | datetime | sim |  | Última alteração (UTC). |
| `stock_quantity` | int | não |  | Estoque; vazio = sem controle de estoque. Nunca negativo. |

#### `product_category`

Ligação muitos-para-muitos entre produto e categoria.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `product_id` | bigint | sim | PK, FK → `product` | Produto. |
| `category_id` | bigint | sim | PK, FK → `category` | Categoria. |

#### `product_image`

Galeria de imagens do produto (exterior, interior, detalhes), até 12 por produto. Os arquivos WebP ficam em disco (`uploads/products/<uuid>.webp`); a tabela guarda só a URL. Os dados de exemplo (V22) trazem as galerias dos produtos 1 a 9 (frente, lateral, traseira e interior ou painel), com nomes fixos (`/uploads/products/ace-voltage-r-front.webp`); os arquivos ficam em `src/main/resources/seed/products/` e o `config/SeedImagesConfig` os copia para a pasta de uploads na subida, quando o banco ainda os usa e faltam no disco.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `product_id` | bigint | sim | FK → `product` | Produto. |
| `url` | varchar(255) | sim |  | URL pública da imagem (`/uploads/products/<uuid>.webp`; nos dados de exemplo, `<modelo>-<vista>.webp`). |
| `alt_text` | varchar(150) | não |  | Texto alternativo, para leitores de tela. |
| `position` | int | sim |  | Ordem na galeria, sem buracos (0, 1, 2...); a 0 é a capa. |
| `created_at` | datetime | sim |  | Quando a imagem foi enviada (UTC). |

#### `product_spec`

Ficha técnica do produto: lista ordenada de rótulo e valor (as especificações mudam conforme o tipo de veículo). O `PUT` do produto substitui a lista inteira.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `product_id` | bigint | sim | PK, FK → `product` | Produto. |
| `position` | int | sim | PK | Ordem de exibição (0, 1, 2...). |
| `label` | varchar(60) | sim |  | Rótulo (ex.: Potência). |
| `value` | varchar(100) | sim |  | Valor (ex.: 2.150 cv). |

#### `category_spec_template`

Rótulos de costume das especificações de uma categoria, para o formulário de produto já começar com eles.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `category_id` | bigint | sim | PK, FK → `category` | Categoria. |
| `position` | int | sim | PK | Ordem do rótulo. |
| `label` | varchar(60) | sim |  | Rótulo (ex.: 0-100 km/h). |

#### `product_status_history`

Cada mudança de status do produto, manual ou automática (estoque).

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `product_id` | bigint | sim | FK → `product` | Produto. |
| `changed_by_id` | bigint | não | FK → `administrator` | Administrador que fez a mudança; vazio se foi automática ou do próprio cliente. |
| `previous_status` | enum | sim |  | Status anterior. |
| `new_status` | enum | sim |  | Status novo. |
| `update_notes` | varchar(255) | sim |  | Observação de quem mudou (ou o motivo automático). |
| `update_time` | datetime | sim |  | Quando a mudança aconteceu (UTC). |

#### `favorite`

Produtos favoritados pelo cliente.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `client_id` | bigint | sim | FK → `client`, UK (client_id, product_id) | Cliente. |
| `product_id` | bigint | sim | FK → `product`, UK (client_id, product_id) | Produto favoritado (único por cliente). |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

### Carrinho e cupom

#### `cart`

Carrinho do cliente (um por cliente), criado no primeiro acesso.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `client_id` | bigint | sim | FK → `client`, UK | Dono (um carrinho por cliente). |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

#### `cart_item`

Produtos no carrinho. Não guarda preço: o carrinho mostra sempre o preço atual.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `cart_id` | bigint | sim | FK → `cart`, UK (cart_id, product_id) | Carrinho. |
| `product_id` | bigint | sim | FK → `product`, UK (cart_id, product_id) | Produto (único por carrinho; adicionar de novo soma a quantidade). |
| `quantity` | int | sim |  | Quantidade, de 1 a 99. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |

#### `coupon`

Cupons de desconto.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `code` | varchar(255) | sim | UK | Código, em maiúsculas e único; não muda depois de usado. |
| `type` | enum | sim |  | `PERCENTAGE` ou `FIXED_VALUE`. |
| `value` | decimal(12,2) | sim |  | Percentual (até 100) ou valor em reais. |
| `start_date` | date | sim |  | Primeiro dia de validade (fuso da loja). |
| `expiration_date` | date | sim |  | Último dia de validade. |
| `max_usage` | int | sim |  | Limite total de usos. |
| `current_usage` | int | sim |  | Usos feitos; só muda por `UPDATE` condicional (nunca passa do limite). |
| `active` | boolean | sim |  | Se o cupom está ligado. |

### Pedido e pagamento

#### `orders`

Pedido (o nome no plural evita a palavra reservada `ORDER` do SQL).

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `client_id` | bigint | sim | FK → `client` | Comprador. |
| `address_id` | bigint | sim | FK → `address` | Endereço de entrega escolhido. |
| `coupon_id` | bigint | não | FK → `coupon` | Cupom aplicado, se houver. |
| `status` | enum | sim |  | Status atual do pedido (ver o diagrama de estados). |
| `subtotal` | decimal(12,2) | sim |  | Soma dos itens com o preço congelado. |
| `discount` | decimal(12,2) | sim |  | Desconto do cupom. |
| `total` | decimal(12,2) | sim |  | Subtotal menos o desconto. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |
| `updated_at` | datetime | sim |  | Última alteração (UTC). |

#### `order_item`

Itens do pedido, com o preço congelado no checkout.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `order_id` | bigint | sim | FK → `orders` | Pedido. |
| `product_id` | bigint | sim | FK → `product` | Produto. |
| `quantity` | int | sim |  | Quantidade. |
| `unit_price` | decimal(12,2) | sim |  | Preço do produto no momento do checkout. |
| `subtotal` | decimal(12,2) | sim |  | Quantidade × preço unitário. |

#### `order_snapshot`

Cópia imutável do pedido no checkout: endereço em texto e total.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `order_id` | bigint | sim | FK → `orders`, UK | Pedido (um snapshot por pedido). |
| `address_snapshot` | varchar(255) | sim |  | Endereço de entrega em texto, preservado mesmo depois de o endereço mudar ou a conta ser anonimizada. |
| `total_snapshot` | decimal(12,2) | sim |  | Total no checkout. |
| `snapshot_date` | datetime | sim |  | Quando o snapshot foi tirado. |

#### `order_status_history`

Cada mudança de status do pedido.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `order_id` | bigint | sim | FK → `orders` | Pedido. |
| `changed_by_id` | bigint | não | FK → `administrator` | Administrador que fez a mudança; vazio se foi automática ou do próprio cliente. |
| `previous_status` | enum | não |  | Status anterior (vazio na criação do pedido). |
| `new_status` | enum | sim |  | Status novo. |
| `update_notes` | varchar(255) | sim |  | Observação de quem mudou (ou o motivo automático). |
| `update_time` | datetime | sim |  | Quando a mudança aconteceu (UTC). |

#### `payment`

Tentativas de pagamento de um pedido (aprovadas, recusadas, pendentes e estornadas).

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `order_id` | bigint | sim | FK → `orders` | Pedido pago. |
| `payment_method_id` | bigint | não | FK → `saved_payment_method` | Forma de pagamento salva usada, se houver. |
| `method` | enum | sim |  | `CREDIT_CARD`, `DEBIT_CARD` ou `PIX`. |
| `status` | enum | sim |  | `PENDING`, `APPROVED`, `DECLINED` ou `REFUNDED`. |
| `amount` | decimal(12,2) | sim |  | Valor cobrado (total do pedido). |
| `transaction_code` | varchar(255) | sim |  | Código da transação simulada; no PIX, o "copia e cola" fictício. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |
| `updated_at` | datetime | sim |  | Última alteração (UTC). |

#### `payment_status_history`

Cada mudança de status de um pagamento.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `payment_id` | bigint | sim | FK → `payment` | Pagamento. |
| `changed_by_id` | bigint | não | FK → `administrator` | Administrador que confirmou o PIX ou cuja mudança no pedido (cancelamento, devolução) gerou o estorno; vazio quando é automática ou do cliente. |
| `previous_status` | enum | não |  | Status anterior (vazio na criação). |
| `new_status` | enum | sim |  | Status novo. |
| `update_time` | datetime | sim |  | Quando a mudança aconteceu (UTC). |

### Avaliação

#### `review`

Avaliações de itens de pedido entregues, com a moderação lógica.

| Coluna | Tipo | Obrigatória | Chave | Descrição |
|---|---|---|---|---|
| `id` | bigint | sim | PK | Identificador. |
| `order_item_id` | bigint | sim | FK → `order_item`, UK | Item avaliado (uma avaliação por item). |
| `rating` | int | sim |  | Nota de 1 a 5. |
| `comment` | varchar(255) | não |  | Comentário; apagado na anonimização. |
| `created_at` | datetime | sim |  | Quando o registro foi criado (UTC). |
| `removed_at` | datetime | não |  | Quando a moderação removeu (vazio = visível). |
| `removed_by_id` | bigint | não | FK → `administrator` | Administrador que removeu. |
| `removal_reason` | varchar(255) | não |  | Motivo da remoção. |
