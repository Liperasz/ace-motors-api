# Ace Motors — Checklist de validação

> **Escopo deste documento:** lista de verificações de todas as funcionalidades da API, com o resultado da última execução.
>
> Este arquivo é **gerado** pelo `scripts/checklist.sh --report`. Não edite à mão: altere o script e rode de novo.

## Como rodar

1. `docker compose up -d` (MySQL) e `./mvnw spring-boot:run` (API em `localhost:8080`).
2. `scripts/checklist.sh` mostra o resultado no terminal; com `--report <arquivo>` também grava este documento.

O script limpa o banco no início e no fim, deixando só os dados de exemplo. Os códigos entre parênteses (ex: B2, F9) apontam para os itens de `06-problemas-e-pendencias.md`. Login, recuperação e troca de senha (F1 a F3) não entram aqui: ficam para o checkpoint 3.

## Última execução

| Data | Commit | Verificações | Passaram | Falharam |
|---|---|---|---|---|
| 2026-11-13 01:01 | `f96767e` (docs/validation-checklist) | 312 | 231 | 81 |

**Falharam:** GER-13 CAT-08 CAT-11 CAT-16 CAT-18 PRO-12 PRO-20 PRO-21 PRO-23 PRO-38 PRO-39 PRO-41 FAV-07 PED-08 PED-09 PED-10 PED-11 PED-13 PED-15 PED-16 PED-17 PED-18 PED-19 PED-20 PED-25 PED-27 PED-30 PED-32 PAG-01 PAG-02 PAG-03 PAG-04 PAG-05 PAG-06 PAG-08 PAG-09 PAG-10 PAG-11 PAG-12 PAG-13 PAG-14 PAG-15 PAG-16 PAG-17 PAG-19 PAG-23 PAG-24 PAG-25 PAG-41 PAG-42 PAG-43 PAG-44 PAG-46 PAG-47 PAG-50 PAG-51 PAG-53 PAG-55 STA-01 STA-02 STA-03 STA-04 STA-05 STA-06 STA-08 STA-09 AVA-01 AVA-02 AVA-03 AVA-04 AVA-08 AVA-10 AVA-12 AVA-13 AVA-14 AVA-17 AVA-19 REL-02 REL-04 REL-07 EXC-06

## Verificações

### Comportamentos gerais

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| GER-01 | URL inexistente | `GET /nada` | 404 | 404 | ✅ |
| GER-02 | Método não suportado | `PATCH /categories/1` | 405 | 405 | ✅ |
| GER-03 | JSON com campo desconhecido | `POST /categories` | 400 | 400 | ✅ |
| GER-04 | JSON quebrado | `POST /categories` | 400 | 400 | ✅ |
| GER-05 | Id com letras | `GET /categories/abc` | 400 | 400 | ✅ |
| GER-06 | Ordenação por campo inexistente | `GET /categories?sort=abc` | 400 | 400 | ✅ |
| GER-07 | Erro no formato userMessage/developerMessage | `resposta: .[0] \| has("userMessage") and has("developerMessage")` | true | true | ✅ |
| GER-08 | Content-Type não suportado | `POST /categories` | 415 | 415 | ✅ |
| GER-09 | Paginação | `GET /categories?size=2&sort=name` | 200 | 200 | ✅ |
| GER-10 | Página com o tamanho pedido | `resposta: .page.size == 2 and (.content \| length) == 2` | true | true | ✅ |
| GER-11 | Dados de exemplo com acentos | `GET /categories/2` | 200 | 200 | ✅ |
| GER-12 | Acentos corretos (B3) | `resposta: .name == "Elétricos"` | true | true | ✅ |
| GER-13 | CORS: preflight vindo do frontend (F4) | `OPTIONS /products com Origin` | http://localhost:4200 | ausente | ❌ |

### Categorias

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| CAT-01 | Listar | `GET /categories` | 200 | 200 | ✅ |
| CAT-02 | Filtrar por parte do nome | `GET /categories?name=hiper` | 200 | 200 | ✅ |
| CAT-03 | Filtro devolve só a categoria certa | `resposta: .page.totalElements == 1 and .content[0].id == 1` | true | true | ✅ |
| CAT-04 | Buscar por id | `GET /categories/1` | 200 | 200 | ✅ |
| CAT-05 | Id inexistente | `GET /categories/999` | 404 | 404 | ✅ |
| CAT-06 | Criar | `POST /categories` | 201 | 201 | ✅ |
| CAT-07 | Location da categoria criada | `cabeçalho Location` | http://localhost:8080/categories/5 | http://localhost:8080/categories/5 | ✅ |
| CAT-08 | Nome repetido, mesmo com outra caixa (B9) | `POST /categories` | 409 | 201 | ❌ |
| CAT-09 | Dados inválidos | `POST /categories` | 400 | 400 | ✅ |
| CAT-10 | Atualizar | `PUT /categories/5` | 200 | 200 | ✅ |
| CAT-11 | Atualizar para um nome que já existe (B9) | `PUT /categories/5` | 409 | 200 | ❌ |
| CAT-12 | Excluir categoria ligada a produto | `DELETE /categories/1` | 400 | 400 | ✅ |
| CAT-13 | Excluir categoria livre | `DELETE /categories/5` | 204 | 204 | ✅ |
| CAT-14 | Excluir id inexistente | `DELETE /categories/999` | 404 | 404 | ✅ |
| CAT-15 | Categoria de tipo de tecnologia nos dados de exemplo (F5) | `GET /categories?name=voadores` | 200 | 200 | ✅ |
| CAT-16 | Categoria Voadores existe (F5) | `resposta: .page.totalElements == 1` | true | false | ❌ |
| CAT-17 | Catálogo filtrado pelo tipo de tecnologia (F5) | `GET /products?summary&categoryId=0` | 200 | 200 | ✅ |
| CAT-18 | Há produto nessa tecnologia (F5) | `resposta: .page.totalElements >= 1` | true | false | ❌ |

### Produtos

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| PRO-01 | Listar | `GET /products?size=5` | 200 | 200 | ✅ |
| PRO-02 | Listagem resumida ordenada por preço | `GET /products?summary&sort=price,desc&size=1` | 200 | 200 | ✅ |
| PRO-03 | Mais caro primeiro | `resposta: .content[0].id == 4` | true | true | ✅ |
| PRO-04 | Filtro por nome e faixa de preço | `GET /products?summary&name=volt&minPrice=800000&maxPrice=900000` | 200 | 200 | ✅ |
| PRO-05 | Só o produto esperado | `resposta: [.content[].id] == [2]` | true | true | ✅ |
| PRO-06 | Filtro por categoria | `GET /products?summary&categoryId=4&size=50` | 200 | 200 | ✅ |
| PRO-07 | Produto da categoria aparece | `resposta: [.content[].id] \| index(4) != null` | true | true | ✅ |
| PRO-08 | Filtro por status | `GET /products?summary&status=INACTIVE` | 200 | 200 | ✅ |
| PRO-09 | Só o produto inativo | `resposta: [.content[].id] == [6]` | true | true | ✅ |
| PRO-10 | Status inválido no filtro | `GET /products?status=XYZ` | 400 | 400 | ✅ |
| PRO-11 | Buscar por id | `GET /products/1` | 200 | 200 | ✅ |
| PRO-12 | Produto traz média e quantidade de avaliações (F9) | `resposta: has("averageRating") and .reviewCount == 0` | true | false | ❌ |
| PRO-13 | Id inexistente | `GET /products/999` | 404 | 404 | ✅ |
| PRO-14 | Criar | `POST /products` | 201 | 201 | ✅ |
| PRO-15 | Produto nasce ativo | `resposta: .status == "ACTIVE"` | true | true | ✅ |
| PRO-16 | Location do produto criado | `cabeçalho Location` | http://localhost:8080/products/7 | http://localhost:8080/products/7 | ✅ |
| PRO-17 | Dados inválidos | `POST /products` | 400 | 400 | ✅ |
| PRO-18 | Categoria inexistente | `POST /products` | 400 | 400 | ✅ |
| PRO-19 | Preço com três casas decimais | `POST /products` | 400 | 400 | ✅ |
| PRO-20 | Mensagem do preço com os limites certos (B1, B8) | `resposta: .[0].userMessage == "Preço deve ter no máximo 8 dígitos inteiros e 2 casas decimais"` | true | false | ❌ |
| PRO-21 | Preço acima do limite (B8) | `POST /products` | 400 | 201 | ❌ |
| PRO-22 | Atualizar | `PUT /products/7` | 200 | 200 | ✅ |
| PRO-23 | Ordenar por categoria é recusado (B5) | `GET /products?sort=categories.name` | 400 | 200 | ❌ |
| PRO-24 | Mudar status | `PUT /products/7/status` | 200 | 200 | ✅ |
| PRO-25 | Mesmo status | `PUT /products/7/status` | 400 | 400 | ✅ |
| PRO-26 | Administrador inexistente | `PUT /products/7/status` | 400 | 400 | ✅ |
| PRO-27 | Histórico de status | `GET /products/7/status-history` | 200 | 200 | ✅ |
| PRO-28 | Histórico com a mudança e o administrador | `resposta: .page.totalElements == 1 and .content[0].changedById == 1` | true | true | ✅ |
| PRO-29 | Excluir produto com histórico | `DELETE /products/7` | 400 | 400 | ✅ |
| PRO-30 | Enviar imagem WebP | `POST /products/1/image (multipart)` | 200 | 200 | ✅ |
| PRO-31 | Produto guarda só a URL da imagem | `resposta: .imageUrl \| startswith("/uploads/products/")` | true | true | ✅ |
| PRO-32 | Ler a imagem pela URL | `GET /uploads/products/54c4dcfa-c0a9-4817-85ae-297d6a79c750.webp` | 200 | 200 | ✅ |
| PRO-33 | Trocar a imagem | `POST /products/1/image (multipart)` | 200 | 200 | ✅ |
| PRO-34 | Imagem antiga é apagada | `GET /uploads/products/54c4dcfa-c0a9-4817-85ae-297d6a79c750.webp` | 404 | 404 | ✅ |
| PRO-35 | PNG renomeado para .webp | `POST /products/1/image (multipart)` | 400 | 400 | ✅ |
| PRO-36 | Arquivo acima de 5 MB | `POST /products/1/image (multipart)` | 413 | 413 | ✅ |
| PRO-37 | Campo do arquivo com nome errado | `POST /products/1/image (multipart)` | 400 | 400 | ✅ |
| PRO-38 | Remover a imagem (F9) | `DELETE /products/1/image` | 204 | 405 | ❌ |
| PRO-39 | Arquivo removido do servidor (F9) | `GET /uploads/products/51f3085e-f284-4711-807e-82089f3a0d68.webp` | 404 | 200 | ❌ |
| PRO-40 | Produto sem imagem depois da remoção | `GET /products/1` | 200 | 200 | ✅ |
| PRO-41 | imageUrl volta a ser nulo (F9) | `resposta: .imageUrl == null` | true | false | ❌ |
| PRO-42 | Criar produto para excluir | `POST /products` | 201 | 201 | ✅ |
| PRO-43 | Excluir produto livre | `DELETE /products/9` | 204 | 204 | ✅ |

### Clientes

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| CLI-01 | Cadastrar | `POST /clients` | 201 | 201 | ✅ |
| CLI-02 | Resposta sem a senha | `resposta: (has("password") or has("passwordHash")) \| not` | true | true | ✅ |
| CLI-03 | Location do cliente criado | `cabeçalho Location` | http://localhost:8080/clients/4 | http://localhost:8080/clients/4 | ✅ |
| CLI-04 | E-mail repetido, mesmo com outra caixa | `POST /clients` | 409 | 409 | ✅ |
| CLI-05 | E-mail de administrador | `POST /clients` | 409 | 409 | ✅ |
| CLI-06 | Dados inválidos | `POST /clients` | 400 | 400 | ✅ |
| CLI-07 | Um erro para cada campo inválido | `resposta: length == 3` | true | true | ✅ |
| CLI-08 | Filtrar por nome e status | `GET /clients?name=ana&status=ACTIVE` | 200 | 200 | ✅ |
| CLI-09 | Filtro devolve só a Ana | `resposta: .page.totalElements == 1 and .content[0].id == 2` | true | true | ✅ |
| CLI-10 | Buscar por id | `GET /clients/4` | 200 | 200 | ✅ |
| CLI-11 | Id de administrador não é cliente | `GET /clients/1` | 404 | 404 | ✅ |
| CLI-12 | Atualizar nome e e-mail | `PUT /clients/4` | 200 | 200 | ✅ |
| CLI-13 | Atualizar para e-mail de outra pessoa | `PUT /clients/4` | 409 | 409 | ✅ |
| CLI-14 | Inativar | `PUT /clients/4/status` | 200 | 200 | ✅ |
| CLI-15 | Mesmo status | `PUT /clients/4/status` | 400 | 400 | ✅ |
| CLI-16 | Histórico de status | `GET /clients/4/status-history` | 200 | 200 | ✅ |
| CLI-17 | Histórico com motivo e administrador | `resposta: .content[0].notes == "Teste da checklist" and .content[0].changedById == 1` | true | true | ✅ |
| CLI-18 | Excluir cliente com histórico | `DELETE /clients/4` | 400 | 400 | ✅ |
| CLI-19 | Excluir cliente com endereço, telefone, favorito, carrinho e cartão | `DELETE /clients/5` | 204 | 204 | ✅ |
| CLI-20 | Cliente excluído não existe mais | `GET /clients/5` | 404 | 404 | ✅ |

### Administradores

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| ADM-01 | Listar | `GET /administrators` | 200 | 200 | ✅ |
| ADM-02 | Criar | `POST /administrators` | 201 | 201 | ✅ |
| ADM-03 | E-mail de cliente | `POST /administrators` | 409 | 409 | ✅ |
| ADM-04 | Atualizar | `PUT /administrators/6` | 200 | 200 | ✅ |
| ADM-05 | Excluir administrador sem histórico | `DELETE /administrators/6` | 204 | 204 | ✅ |
| ADM-06 | Excluir administrador que já alterou status | `DELETE /administrators/1` | 400 | 400 | ✅ |
| ADM-07 | Id de cliente não é administrador | `GET /administrators/2` | 404 | 404 | ✅ |

### Endereços e telefones

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| END-01 | Listar endereços | `GET /clients/2/addresses` | 200 | 200 | ✅ |
| END-02 | Criar endereço | `POST /clients/2/addresses` | 201 | 201 | ✅ |
| END-03 | UF e CEP inválidos | `POST /clients/2/addresses` | 400 | 400 | ✅ |
| END-04 | Endereço de outro cliente | `GET /clients/3/addresses/4` | 404 | 404 | ✅ |
| END-05 | Atualizar endereço | `PUT /clients/2/addresses/4` | 200 | 200 | ✅ |
| END-06 | Excluir endereço nunca usado | `DELETE /clients/2/addresses/4` | 204 | 204 | ✅ |
| END-07 | Cliente inexistente | `GET /clients/999/addresses` | 404 | 404 | ✅ |
| TEL-01 | Listar telefones | `GET /clients/2/phones` | 200 | 200 | ✅ |
| TEL-02 | Criar telefone | `POST /clients/2/phones` | 201 | 201 | ✅ |
| TEL-03 | Telefone com máscara | `POST /clients/2/phones` | 400 | 400 | ✅ |
| TEL-04 | Buscar telefone por id | `GET /clients/2/phones/4` | 200 | 200 | ✅ |
| TEL-05 | Atualizar telefone | `PUT /clients/2/phones/4` | 200 | 200 | ✅ |
| TEL-06 | Telefone de outro cliente | `PUT /clients/3/phones/4` | 404 | 404 | ✅ |
| TEL-07 | Excluir telefone | `DELETE /clients/2/phones/4` | 204 | 204 | ✅ |

### Favoritos

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| FAV-01 | Favoritar | `POST /clients/2/favorites` | 201 | 201 | ✅ |
| FAV-02 | Favoritar produto esgotado | `POST /clients/2/favorites` | 201 | 201 | ✅ |
| FAV-03 | Favoritar o mesmo produto | `POST /clients/2/favorites` | 409 | 409 | ✅ |
| FAV-04 | Produto inexistente | `POST /clients/2/favorites` | 404 | 404 | ✅ |
| FAV-05 | Cliente inativo | `POST /clients/4/favorites` | 400 | 400 | ✅ |
| FAV-06 | Listar | `GET /clients/2/favorites` | 200 | 200 | ✅ |
| FAV-07 | Favoritos com o resumo do produto e a avaliação (F9) | `resposta: .page.totalElements == 2 and (.content[0].product \| has("averageRating"))` | true | false | ❌ |
| FAV-08 | Favorito de outro cliente | `DELETE /clients/3/favorites/2` | 404 | 404 | ✅ |
| FAV-09 | Remover | `DELETE /clients/2/favorites/2` | 204 | 204 | ✅ |

### Formas de pagamento salvas

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| FPG-01 | Salvar cartão de crédito | `POST /clients/2/payment-methods` | 201 | 201 | ✅ |
| FPG-02 | Só os 4 últimos dígitos são guardados | `resposta: .maskedData == "**** 1111"` | true | true | ✅ |
| FPG-03 | Salvar chave PIX | `POST /clients/2/payment-methods` | 201 | 201 | ✅ |
| FPG-04 | Chave PIX mascarada | `resposta: .maskedData == "ana***com"` | true | true | ✅ |
| FPG-05 | Cartão que não passa no Luhn | `POST /clients/2/payment-methods` | 400 | 400 | ✅ |
| FPG-06 | Cliente inativo | `POST /clients/4/payment-methods` | 400 | 400 | ✅ |
| FPG-07 | Alterar o apelido | `PUT /clients/2/payment-methods/2` | 200 | 200 | ✅ |
| FPG-08 | Tentar alterar o número do cartão | `PUT /clients/2/payment-methods/2` | 400 | 400 | ✅ |
| FPG-09 | Forma de pagamento de outro cliente | `GET /clients/3/payment-methods/2` | 404 | 404 | ✅ |
| FPG-10 | Listar | `GET /clients/2/payment-methods` | 200 | 200 | ✅ |

### Carrinho

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| CAR-01 | Primeiro acesso cria o carrinho | `GET /clients/2/cart` | 200 | 200 | ✅ |
| CAR-02 | Carrinho novo vazio | `resposta: (.items \| length) == 0 and .total == 0` | true | true | ✅ |
| CAR-03 | Adicionar item | `POST /clients/2/cart/items` | 201 | 201 | ✅ |
| CAR-04 | Adicionar o mesmo produto | `POST /clients/2/cart/items` | 201 | 201 | ✅ |
| CAR-05 | Quantidade somada na mesma linha | `resposta: .id == 2 and .quantity == 3` | true | true | ✅ |
| CAR-06 | Produto esgotado | `POST /clients/2/cart/items` | 400 | 400 | ✅ |
| CAR-07 | Produto inativo | `POST /clients/2/cart/items` | 400 | 400 | ✅ |
| CAR-08 | Produto inexistente | `POST /clients/2/cart/items` | 404 | 404 | ✅ |
| CAR-09 | Quantidade zero | `POST /clients/2/cart/items` | 400 | 400 | ✅ |
| CAR-10 | Soma acima de 99 | `POST /clients/2/cart/items` | 400 | 400 | ✅ |
| CAR-11 | Cliente inativo | `POST /clients/4/cart/items` | 400 | 400 | ✅ |
| CAR-12 | Ver o carrinho | `GET /clients/2/cart` | 200 | 200 | ✅ |
| CAR-13 | Total com o preço atual | `resposta: .totalQuantity == 3 and .total == 1350000` | true | true | ✅ |
| CAR-14 | Alterar a quantidade | `PUT /clients/2/cart/items/2` | 200 | 200 | ✅ |
| CAR-15 | Item de outro cliente | `PUT /clients/3/cart/items/2` | 404 | 404 | ✅ |
| CAR-16 | Remover item | `DELETE /clients/2/cart/items/2` | 204 | 204 | ✅ |
| CAR-17 | Esvaziar | `DELETE /clients/2/cart` | 204 | 204 | ✅ |
| CAR-18 | Carrinho depois de esvaziar | `GET /clients/2/cart` | 200 | 200 | ✅ |
| CAR-19 | Sem itens | `resposta: (.items \| length) == 0` | true | true | ✅ |

### Cupons

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| CUP-01 | Listar | `GET /coupons` | 200 | 200 | ✅ |
| CUP-02 | Filtrar por código, ativo e data | `GET /coupons?code=ace&active=true&validOn=2026-11-13` | 200 | 200 | ✅ |
| CUP-03 | Filtro devolve o ACE10 | `resposta: .page.totalElements == 1 and .content[0].code == "ACE10"` | true | true | ✅ |
| CUP-04 | Simular cupom percentual | `GET /coupons/validate?code=ace10&subtotal=1000` | 200 | 200 | ✅ |
| CUP-05 | 10% de 1000 | `resposta: .discount == 100 and .total == 900` | true | true | ✅ |
| CUP-06 | Simular cupom fixo maior que o subtotal | `GET /coupons/validate?code=MENOS5000&subtotal=3000` | 200 | 200 | ✅ |
| CUP-07 | Desconto limitado ao subtotal | `resposta: .discount == 3000 and .total == 0` | true | true | ✅ |
| CUP-08 | Cupom expirado | `GET /coupons/validate?code=BLACK2025&subtotal=1000` | 400 | 400 | ✅ |
| CUP-09 | Cupom inexistente | `GET /coupons/validate?code=NADA&subtotal=1000` | 400 | 400 | ✅ |
| CUP-10 | Subtotal negativo | `GET /coupons/validate?code=ACE10&subtotal=-1` | 400 | 400 | ✅ |
| CUP-11 | Criar | `POST /coupons` | 201 | 201 | ✅ |
| CUP-12 | Código salvo em maiúsculas | `resposta: .code == "TESTE1"` | true | true | ✅ |
| CUP-13 | Código repetido | `POST /coupons` | 409 | 409 | ✅ |
| CUP-14 | Percentual acima de 100 | `POST /coupons` | 400 | 400 | ✅ |
| CUP-15 | Expiração antes do início | `POST /coupons` | 400 | 400 | ✅ |
| CUP-16 | Atualizar | `PUT /coupons/4` | 200 | 200 | ✅ |
| CUP-17 | Desativar | `PUT /coupons/5/active` | 204 | 204 | ✅ |
| CUP-18 | Cupom desativado não vale | `GET /coupons/validate?code=TEMPORARIO&subtotal=1000` | 400 | 400 | ✅ |
| CUP-19 | Excluir cupom nunca usado | `DELETE /coupons/5` | 204 | 204 | ✅ |

### Checkout

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| PED-01 | Carrinho vazio | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PED-02 | Sem endereço | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PED-03 | Endereço de outro cliente | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PED-04 | Cupom inexistente | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PED-05 | Cupom expirado | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PED-06 | Item que não é do carrinho | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PED-07 | Cliente inativo | `POST /clients/4/orders` | 400 | 400 | ✅ |
| PED-08 | Comprar só um item, com id repetido e cupom (B6) | `POST /clients/2/orders` | 201 | 400 | ❌ |
| PED-09 | Subtotal, desconto de 10% e total | `resposta: .subtotal == 900000 and .discount == 90000 and .total == 810000` | true | erro | ❌ |
| PED-10 | Pedido nasce aguardando pagamento, com o endereço copiado | `resposta: .status == "AWAITING_PAYMENT" and (.deliveryAddress \| startswith("Av. Brasil, 1500"))` | true | erro | ❌ |
| PED-11 | Location aponta para o pedido | `cabeçalho Location` | http://localhost:8080/orders/ | ausente | ❌ |
| PED-12 | Carrinho depois da compra parcial | `GET /clients/2/cart` | 200 | 200 | ✅ |
| PED-13 | Só o item não comprado continua no carrinho | `resposta: [.items[].productId] == [2]` | true | false | ❌ |
| PED-14 | Uso do cupom contado | `GET /coupons/1` | 200 | 200 | ✅ |
| PED-15 | Um uso | `resposta: .currentUsage == 1` | true | false | ❌ |
| PED-16 | Histórico do pedido | `GET /orders//status-history` | 200 | 404 | ❌ |
| PED-17 | Registro de criação sem administrador | `resposta: .content[0].notes == "Pedido criado" and .content[0].changedById == null` | true | erro | ❌ |
| PED-18 | Pedido depois de mudar preço e endereço | `GET /orders/` | 200 | 404 | ❌ |
| PED-19 | Preço congelado | `resposta: .items[0].unitPrice == 450000 and .total == 810000` | true | erro | ❌ |
| PED-20 | Endereço congelado | `resposta: .deliveryAddress \| startswith("Av. Brasil, 1500")` | true | erro | ❌ |
| PED-21 | Excluir endereço usado em pedido | `DELETE /clients/2/addresses/1` | 204 | 204 | ✅ |
| PED-22 | Endereço desativado some da lista | `GET /clients/2/addresses` | 200 | 200 | ✅ |
| PED-23 | Lista sem o endereço | `resposta: .page.totalElements == 0` | true | true | ✅ |
| PED-24 | Checkout com endereço desativado | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PED-25 | Consultar pedido | `GET /orders/` | 200 | 404 | ❌ |
| PED-26 | Pedido inexistente | `GET /orders/999` | 404 | 404 | ✅ |
| PED-27 | Detalhe do pedido pela rota do cliente (F9) | `GET /clients/2/orders/` | 200 | 404 | ❌ |
| PED-28 | Pedido de outro cliente pela rota do cliente (F9) | `GET /clients/3/orders/` | 404 | 404 | ✅ |
| PED-29 | Histórico de pedidos do cliente | `GET /clients/2/orders` | 200 | 200 | ✅ |
| PED-30 | Um pedido no histórico | `resposta: .page.totalElements == 1` | true | false | ❌ |
| PED-31 | Listagem administrativa com filtros | `GET /orders?clientId=2&status=AWAITING_PAYMENT&from=2026-11-13&to=2026-11-13` | 200 | 200 | ✅ |
| PED-32 | Filtros encontram o pedido | `resposta: .content[0].id == ` | true | erro | ❌ |
| PED-33 | Data inválida no filtro | `GET /orders?from=ontem` | 400 | 400 | ✅ |

### Pagamentos

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| PAG-01 | Sem forma de pagamento | `POST /orders//payments` | 400 | 404 | ❌ |
| PAG-02 | Cartão sem número | `POST /orders//payments` | 400 | 404 | ❌ |
| PAG-03 | Cartão inválido fica registrado como recusado | `POST /orders//payments` | 201 | 404 | ❌ |
| PAG-04 | Pagamento recusado | `resposta: .status == "DECLINED" and .amount == 810000` | true | erro | ❌ |
| PAG-05 | Cartão salvo de outro cliente | `POST /orders//payments` | 400 | 404 | ❌ |
| PAG-06 | Cartão salvo de tipo diferente | `POST /orders//payments` | 400 | 404 | ❌ |
| PAG-07 | Pedido inexistente | `POST /orders/999/payments` | 404 | 404 | ✅ |
| PAG-08 | Cartão válido | `POST /orders//payments` | 201 | 404 | ❌ |
| PAG-09 | Pagamento aprovado | `resposta: .status == "APPROVED"` | true | erro | ❌ |
| PAG-10 | Location aponta para o pagamento | `cabeçalho Location` | http://localhost:8080/payments/ | ausente | ❌ |
| PAG-11 | Pedido depois do pagamento aprovado | `GET /orders/` | 200 | 404 | ❌ |
| PAG-12 | Pedido pago automaticamente | `resposta: .status == "PAID"` | true | erro | ❌ |
| PAG-13 | Pagar pedido já pago | `POST /orders//payments` | 400 | 404 | ❌ |
| PAG-14 | Tentativas de pagamento do pedido | `GET /orders//payments` | 200 | 404 | ❌ |
| PAG-15 | Duas tentativas registradas | `resposta: .page.totalElements == 2` | true | erro | ❌ |
| PAG-16 | Histórico do pagamento | `GET /payments//status-history` | 200 | 404 | ❌ |
| PAG-17 | Confirmar pagamento que não é PIX | `POST /payments//confirm` | 400 | 404 | ❌ |
| PAG-18 | Checkout com cupom de 50% | `POST /clients/2/orders` | 201 | 201 | ✅ |
| PAG-19 | Desconto de 50% | `resposta: .subtotal == 890000 and .total == 445000` | true | false | ❌ |
| PAG-20 | Pagar com PIX | `POST /orders/1/payments` | 201 | 201 | ✅ |
| PAG-21 | PIX pendente com código copia e cola | `resposta: .status == "PENDING" and (.transactionCode \| startswith("000201"))` | true | true | ✅ |
| PAG-22 | Outra tentativa com PIX pendente | `POST /orders/1/payments` | 400 | 400 | ✅ |
| PAG-23 | Administrador não marca como pago à mão (B2) | `PUT /orders/1/status` | 400 | 200 | ❌ |
| PAG-24 | Confirmar o PIX | `POST /payments/1/confirm` | 200 | 400 | ❌ |
| PAG-25 | PIX aprovado | `resposta: .status == "APPROVED"` | true | erro | ❌ |
| PAG-26 | Pedido depois do PIX confirmado | `GET /orders/1` | 200 | 200 | ✅ |
| PAG-27 | Pedido pago | `resposta: .status == "PAID"` | true | true | ✅ |
| PAG-28 | Confirmar o mesmo PIX de novo | `POST /payments/1/confirm` | 400 | 400 | ✅ |
| PAG-29 | Cupom que atingiu o limite de usos | `POST /clients/2/orders` | 400 | 400 | ✅ |
| PAG-30 | Checkout com cupom de valor fixo | `POST /clients/2/orders` | 201 | 201 | ✅ |
| PAG-31 | Desconto fixo | `resposta: .discount == 5000 and .total == 3495000` | true | true | ✅ |
| PAG-32 | Pagar com cartão salvo | `POST /orders/2/payments` | 201 | 201 | ✅ |
| PAG-33 | Aprovado com a forma salva | `resposta: .status == "APPROVED" and .savedPaymentMethodId == 2` | true | true | ✅ |
| PAG-34 | Excluir forma de pagamento já usada | `DELETE /clients/2/payment-methods/2` | 400 | 400 | ✅ |
| PAG-35 | Administrador cancela pedido pago | `PUT /orders/2/status` | 200 | 200 | ✅ |
| PAG-36 | Pagamento do pedido cancelado | `GET /payments/2` | 200 | 200 | ✅ |
| PAG-37 | Pagamento estornado | `resposta: .status == "REFUNDED"` | true | true | ✅ |
| PAG-38 | Cupom do pedido cancelado | `GET /coupons/2` | 200 | 200 | ✅ |
| PAG-39 | Uso do cupom devolvido | `resposta: .currentUsage == 0` | true | true | ✅ |
| PAG-40 | Pagar pedido cancelado | `POST /orders/2/payments` | 400 | 400 | ✅ |
| PAG-41 | Cancelar PIX pendente (F8) | `POST /payments/3/cancel` | 200 | 404 | ❌ |
| PAG-42 | PIX cancelado fica recusado (F8) | `resposta: .status == "DECLINED"` | true | erro | ❌ |
| PAG-43 | Cancelar PIX que não está pendente (F8) | `POST /payments/3/cancel` | 400 | 404 | ❌ |
| PAG-44 | Nova tentativa liberada depois de cancelar o PIX (F8) | `POST /orders/3/payments` | 201 | 400 | ❌ |
| PAG-45 | Outro cliente tenta cancelar o pedido (F10) | `POST /clients/3/orders/3/cancel` | 404 | 404 | ✅ |
| PAG-46 | Cliente cancela o próprio pedido (F10) | `POST /clients/2/orders/3/cancel` | 200 | 404 | ❌ |
| PAG-47 | Pedido cancelado (F10) | `resposta: .status == "CANCELLED"` | true | erro | ❌ |
| PAG-48 | Cupom depois do cancelamento pelo cliente | `GET /coupons/1` | 200 | 200 | ✅ |
| PAG-49 | Uso devolvido (resta o do pedido 1) | `resposta: .currentUsage == 1` | true | true | ✅ |
| PAG-50 | Cliente tenta cancelar pedido já pago (F10) | `POST /clients/2/orders//cancel` | 400 | 404 | ❌ |
| PAG-51 | Cancelar pedido com PIX pendente (F10) | `POST /clients/3/orders/4/cancel` | 200 | 404 | ❌ |
| PAG-52 | PIX do pedido cancelado | `GET /payments/4` | 200 | 200 | ✅ |
| PAG-53 | PIX pendente recusado | `resposta: .status == "DECLINED"` | true | false | ❌ |
| PAG-54 | Checkout com total zero | `POST /clients/2/orders` | 201 | 201 | ✅ |
| PAG-55 | Pedido sem valor a pagar já sai pago (B10) | `resposta: .total == 0 and .status == "PAID"` | true | false | ❌ |

### Status do pedido

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| STA-01 | Pago direto para entregue | `PUT /orders//status` | 400 | 404 | ❌ |
| STA-02 | Sem administrador | `PUT /orders//status` | 400 | 404 | ❌ |
| STA-03 | Pago para enviado | `PUT /orders//status` | 200 | 404 | ❌ |
| STA-04 | Enviado para cancelado | `PUT /orders//status` | 400 | 404 | ❌ |
| STA-05 | Avaliar antes da entrega | `POST /order-items//review` | 400 | 404 | ❌ |
| STA-06 | Enviado para entregue | `PUT /orders//status` | 200 | 404 | ❌ |
| STA-07 | Reabrir pedido cancelado | `PUT /orders/2/status` | 400 | 400 | ✅ |
| STA-08 | Histórico completo do pedido | `GET /orders//status-history` | 200 | 404 | ❌ |
| STA-09 | Quatro registros: criado, pago, enviado, entregue | `resposta: .page.totalElements == 4` | true | erro | ❌ |
| STA-10 | Carrinho com produto que esgotou | `GET /clients/3/cart` | 200 | 200 | ✅ |
| STA-11 | Carrinho mostra o novo status | `resposta: .items[0].productStatus == "OUT_OF_STOCK"` | true | true | ✅ |
| STA-12 | Checkout com item indisponível | `POST /clients/3/orders` | 400 | 400 | ✅ |
| STA-13 | Checkout depois que o produto volta | `POST /clients/3/orders` | 201 | 201 | ✅ |

### Avaliações

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| AVA-01 | Avaliar item de pedido entregue | `POST /order-items//review` | 201 | 404 | ❌ |
| AVA-02 | Location aponta para a avaliação | `cabeçalho Location` | http://localhost:8080/reviews/ | ausente | ❌ |
| AVA-03 | Avaliar o mesmo item de novo | `POST /order-items//review` | 409 | 404 | ❌ |
| AVA-04 | Nota acima de 5 | `POST /order-items//review` | 400 | 404 | ❌ |
| AVA-05 | Item de pedido ainda não entregue | `POST /order-items/1/review` | 400 | 400 | ✅ |
| AVA-06 | Item inexistente | `POST /order-items/999/review` | 404 | 404 | ✅ |
| AVA-07 | Avaliações do produto | `GET /products/5/reviews` | 200 | 200 | ✅ |
| AVA-08 | Lista com a média | `resposta: .averageRating == 5 and .reviews.page.totalElements == 1` | true | false | ❌ |
| AVA-09 | Produto avaliado | `GET /products/5` | 200 | 200 | ✅ |
| AVA-10 | Produto traz a média e a quantidade (F9) | `resposta: .averageRating == 5 and .reviewCount == 1` | true | false | ❌ |
| AVA-11 | Catálogo resumido com avaliação | `GET /products?summary&name=spark` | 200 | 200 | ✅ |
| AVA-12 | Resumo traz a média e a quantidade (F9) | `resposta: .content[0].averageRating == 5 and .content[0].reviewCount == 1` | true | false | ❌ |
| AVA-13 | Pedido com item avaliado | `GET /orders/` | 200 | 404 | ❌ |
| AVA-14 | Item do pedido aponta para a avaliação (F9) | `resposta: .items[0].reviewId == ` | true | erro | ❌ |
| AVA-15 | Pedido com item não avaliado | `GET /orders/1` | 200 | 200 | ✅ |
| AVA-16 | Item sem avaliação vem nulo (F9) | `resposta: .items[0].reviewId == null` | true | true | ✅ |
| AVA-17 | Editar avaliação | `PUT /reviews/` | 200 | 404 | ❌ |
| AVA-18 | Média depois da edição | `GET /products/5/reviews` | 200 | 200 | ✅ |
| AVA-19 | Média recalculada | `resposta: .averageRating == 4` | true | false | ❌ |
| AVA-20 | Produto sem avaliações | `GET /products/1/reviews` | 200 | 200 | ✅ |
| AVA-21 | Média nula e lista vazia | `resposta: .averageRating == null and .reviews.page.totalElements == 0` | true | true | ✅ |

### Relatórios de vendas

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| REL-01 | Vendas por dia | `GET /reports/sales/by-day` | 200 | 200 | ✅ |
| REL-02 | Três pedidos vendidos, total com desconto | `resposta: length == 1 and .[0].orders == 3 and .[0].total == 1255000` | true | false | ❌ |
| REL-03 | Vendas por produto | `GET /reports/sales/by-product` | 200 | 200 | ✅ |
| REL-04 | Produto 5: 3 unidades, sem desconto | `resposta: (map(select(.productId == 5))[0]) \| .quantity == 3 and .total == 1350000` | true | false | ❌ |
| REL-05 | Produto 2: 1 unidade | `resposta: (map(select(.productId == 2))[0]) \| .quantity == 1 and .total == 890000` | true | true | ✅ |
| REL-06 | Vendas por categoria | `GET /reports/sales/by-category` | 200 | 200 | ✅ |
| REL-07 | Elétricos soma os dois produtos | `resposta: (map(select(.categoryId == 2))[0]) \| .quantity == 4 and .total == 2240000` | true | false | ❌ |
| REL-08 | Período sem vendas | `GET /reports/sales/by-day?from=2025-01-01&to=2025-01-31` | 200 | 200 | ✅ |
| REL-09 | Lista vazia | `resposta: length == 0` | true | true | ✅ |
| REL-10 | Período invertido | `GET /reports/sales/by-product?from=2026-11-30&to=2026-11-01` | 400 | 400 | ✅ |
| REL-11 | Data inválida | `GET /reports/sales/by-day?from=abc` | 400 | 400 | ✅ |

### Exclusões com vínculo

| Id | Verificação | Requisição | Esperado | Obtido | Situação |
|---|---|---|---|---|---|
| EXC-01 | Excluir cupom usado em pedido | `DELETE /coupons/1` | 400 | 400 | ✅ |
| EXC-02 | Excluir produto que está em pedido | `DELETE /products/5` | 400 | 400 | ✅ |
| EXC-03 | Excluir cliente com pedidos | `DELETE /clients/2` | 400 | 400 | ✅ |
| EXC-04 | Dados do cliente continuam lá depois da tentativa | `GET /clients/2/payment-methods` | 200 | 200 | ✅ |
| EXC-05 | Nada foi apagado pela metade | `resposta: .page.totalElements == 2` | true | true | ✅ |
| EXC-06 | Excluir avaliação | `DELETE /reviews/` | 204 | 404 | ❌ |
| EXC-07 | Avaliação excluída | `GET /reviews/` | 404 | 404 | ✅ |
