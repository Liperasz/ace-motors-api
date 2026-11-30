#!/usr/bin/env bash
#
# checklist de validação da API: chama cada funcionalidade com curl e compara com o esperado
#
# uso:
#   docker compose up -d && ./mvnw spring-boot:run     (em outro terminal)
#   scripts/checklist.sh                               (só mostra o resultado no terminal)
#   scripts/checklist.sh --report docs/07-checklist-de-validacao.md
#
# precisa de curl, jq e do container do MySQL no ar (o banco é limpo no início e no fim)

set -u
cd "$(dirname "$0")/.."

BASE=${BASE_URL:-http://localhost:8080}
# tipo de segurança da API: oauth (padrão, token JWT pedido em /oauth/token) ou basic (SECURITY_MODE=basic)
MODE=${SECURITY_MODE:-oauth}
# aplicação (client OAuth) que pede os tokens; CLIENT_ID=mobile pede token só de leitura
CLIENT_ID=angular

# usuário das requisições.
# AUTH=auto (padrão): rotas /me/... vão com o login do cliente dono do recurso (ou da Ana), o resto com o administrador.
# AUTH="" faz a requisição sem login; AUTH="email:senha" usa esse login; BEARER=<token> manda esse token
ADMIN_AUTH="admin@acemotors.com:senha12345"
ANA_AUTH="ana@email.com:senha12345"
BRUNO_AUTH="bruno@email.com:senha12345"
AUTH=auto
ORIGIN=${CORS_ORIGIN:-http://localhost:4200}
REPORT=""
if [ "${1-}" = "--report" ]; then
    REPORT="${2:?informe o arquivo do relatório}"
fi

TMP=$(mktemp -d)
ROWS="$TMP/rows.md"
PASS=0
FAIL=0
FAILED=()
CODE=""

# funções de apoio

# roda SQL dentro do container (utf8mb4 para não corromper os acentos)
sql() {
    docker compose exec -T mysql sh -c \
        'mysql --default-character-set=utf8mb4 -N -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" 2>/dev/null'
}

# deixa o banco só com os dados de exemplo e apaga as imagens enviadas
reset_db() {
    local tables
    tables=$(echo "select table_name from information_schema.tables
                   where table_schema = database() and table_name <> 'flyway_schema_history';" | sql)

    {
        echo "SET FOREIGN_KEY_CHECKS=0;"
        for table in $tables; do
            echo "TRUNCATE TABLE \`$table\`;"
        done
        echo "SET FOREIGN_KEY_CHECKS=1;"
    } | sql

    # na ordem das versões (V4, V6, V7, V9...); "sort -V" evita que V10 venha antes de V4
    for seed in $(ls src/main/resources/db/migration/V*seed_data.sql | sort -V); do
        sql < "$seed"
    done

    rm -rf uploads
}

# login de um cliente pelo id: os dos dados de exemplo usam senha12345 e os criados aqui, segredo123
client_auth() {
    local email
    email=$(echo "select p.email from person p join client c on c.id = p.id where p.id = $1;" | sql)

    if [ -z "$email" ]; then
        echo "$ANA_AUTH"
    elif [ "$1" -le 3 ]; then
        echo "$email:senha12345"
    else
        echo "$email:segredo123"
    fi
}

# escolhe o login de uma requisição com AUTH=auto (ver o começo do arquivo)
auto_auth() {
    local method="$1" path="${2%%\?*}" owner=""

    # área do cliente: pedido, pagamento, item e avaliação vão com o login do dono; o resto com a Ana
    if [[ $path =~ ^/me/orders/([0-9]+) ]]; then
        owner=$(echo "select client_id from orders where id = ${BASH_REMATCH[1]};" | sql)
    elif [[ $path =~ ^/me/payments/([0-9]+) ]]; then
        owner=$(echo "select o.client_id from payment p join orders o on o.id = p.order_id
                      where p.id = ${BASH_REMATCH[1]};" | sql)
    elif [[ $path =~ ^/me/order-items/([0-9]+) ]]; then
        owner=$(echo "select o.client_id from order_item i join orders o on o.id = i.order_id
                      where i.id = ${BASH_REMATCH[1]};" | sql)
    elif [[ $path =~ ^/me/reviews/([0-9]+) ]]; then
        owner=$(echo "select o.client_id from review r join order_item i on i.id = r.order_item_id
                      join orders o on o.id = i.order_id where r.id = ${BASH_REMATCH[1]};" | sql)
    elif [[ $path == /me* ]]; then
        echo "$ANA_AUTH"
        return
    else
        echo "$ADMIN_AUTH"
        return
    fi

    # recurso inexistente (teste de 404): qualquer cliente serve
    if [ -n "$owner" ]; then client_auth "$owner"; else echo "$ANA_AUTH"; fi
}

# segredo de uma aplicação: da variável OAUTH_<ID>_SECRET ou do .env (nunca é impresso)
client_secret() {
    local var="OAUTH_${1^^}_SECRET"
    if [ -n "${!var-}" ]; then
        echo "${!var}"
    else
        grep "^$var=" .env | cut -d= -f2-
    fi
}

# token de um login ("email:senha"), pedido uma vez só por aplicação e guardado em TOKENS
declare -A TOKENS
token_for() {
    local key="$CLIENT_ID|$1"

    if [ -z "${TOKENS[$key]+x}" ]; then
        TOKENS[$key]=$(curl -s -u "$CLIENT_ID:$(client_secret "$CLIENT_ID")" "$BASE/oauth/token" \
            -d grant_type=password --data-urlencode "username=${1%%:*}" --data-urlencode "password=${1#*:}" \
            | jq -r '.access_token // empty' 2>/dev/null)
    fi

    TOKEN=${TOKENS[$key]}
}

# monta em AUTH_OPTS as opções de login do curl para a requisição atual
set_auth() {
    AUTH_OPTS=()

    if [ -n "${BEARER-}" ]; then
        AUTH_OPTS=(-H "Authorization: Bearer $BEARER")
        return
    fi

    local login="$AUTH"
    [ "$login" = auto ] && login=$(auto_auth "$1" "$2")
    [ -z "$login" ] && return

    if [ "$MODE" = basic ]; then
        AUTH_OPTS=(-u "$login")
        return
    fi

    # login que não gera token (senha errada) segue sem o cabeçalho, como um usuário não logado
    token_for "$login"
    [ -n "$TOKEN" ] && AUTH_OPTS=(-H "Authorization: Bearer $TOKEN")
}

# pede um token: token_req <aplicação:segredo ou ""> <campos do formulário...>
token_req() {
    local client="$1" opts=()
    shift
    [ -n "$client" ] && opts=(-u "$client")
    CODE=$(curl -s -o "$TMP/body" -D "$TMP/head" -w '%{http_code}' "$BASE/oauth/token" "${opts[@]}" "$@")
}

# parte do meio (payload) de um JWT, como JSON
jwt_payload() {
    local part
    part=$(echo "$1" | cut -d. -f2 | tr '_-' '/+')
    while [ $((${#part} % 4)) -ne 0 ]; do part="$part="; done
    echo "$part" | base64 -d 2>/dev/null
}

# assina um JWT com o segredo informado (para testar tokens forjados, vencidos ou de outro tipo)
base64url() {
    base64 -w0 | tr '+/' '-_' | tr -d '='
}
forge_jwt() {
    local payload="$1" secret="$2" header body signature
    header=$(printf '{"alg":"HS256"}' | base64url)
    body=$(printf '%s' "$payload" | base64url)
    signature=$(printf '%s.%s' "$header" "$body" | openssl dgst -sha256 -hmac "$secret" -binary | base64url)
    echo "$header.$body.$signature"
}

# faz a requisição e guarda status, corpo e cabeçalhos (CT troca o Content-Type)
req() {
    local method="$1" path="$2" body="${3-}"
    set_auth "$method" "$path"
    local auth=("${AUTH_OPTS[@]}")

    if [ -n "$body" ]; then
        CODE=$(curl -s -o "$TMP/body" -D "$TMP/head" -w '%{http_code}' -X "$method" "$BASE$path" "${auth[@]}" \
            -H "Content-Type: ${CT:-application/json}" -d "$body")
    else
        CODE=$(curl -s -o "$TMP/body" -D "$TMP/head" -w '%{http_code}' -X "$method" "$BASE$path" "${auth[@]}")
    fi
}

# valor de um campo da última resposta
val() {
    jq -r "$1" "$TMP/body" 2>/dev/null
}

section() {
    echo
    echo "== $1"
    printf '\n### %s\n\n| Id | Verificação | Requisição | Esperado | Obtido | Situação |\n|---|---|---|---|---|---|\n' "$1" >> "$ROWS"
}

# registra o resultado de uma verificação
record() {
    local id="$1" desc="$2" request="$3" expected="$4" got="$5" mark

    if [ "$expected" = "$got" ]; then
        PASS=$((PASS + 1))
        mark="✅"
        echo "[ OK   ] $id $desc"
    else
        FAIL=$((FAIL + 1))
        FAILED+=("$id")
        mark="❌"
        echo "[FALHOU] $id $desc (esperado: $expected, obtido: $got)"
    fi

    # o "|" quebraria a tabela do markdown
    request=${request//|/\\|}
    printf '| %s | %s | `%s` | %s | %s | %s |\n' "$id" "$desc" "$request" "$expected" "$got" "$mark" >> "$ROWS"
}

# check <id> <descrição> <status esperado> <método> <caminho> [corpo]
check() {
    req "$4" "$5" "${6-}"
    record "$1" "$2" "$4 $5" "$3" "$CODE"
}

# expect <id> <descrição> <expressão jq que deve dar true na última resposta>
expect() {
    local got
    got=$(jq -r "$3" "$TMP/body" 2>/dev/null)
    record "$1" "$2" "resposta: $3" "true" "${got:-erro}"
}

# confere o cabeçalho Location da última resposta
expect_location() {
    local location
    location=$(grep -i '^location:' "$TMP/head" | tr -d '\r' | sed 's/^[Ll]ocation: //')
    record "$1" "$2" "cabeçalho Location" "$BASE$3" "${location:-ausente}"
}

# upload <id> <descrição> <status esperado> <caminho> <arquivo> [nome do campo]
upload() {
    set_auth POST "$4"
    local auth=("${AUTH_OPTS[@]}")
    CODE=$(curl -s -o "$TMP/body" -w '%{http_code}' -X POST "$BASE$4" "${auth[@]}" -F "${6:-file}=@$5")
    record "$1" "$2" "POST $4 (multipart)" "$3" "$CODE"
}

# preparação

if ! curl -s -o /dev/null "$BASE/categories"; then
    echo "A API não respondeu em $BASE. Suba o banco e a aplicação antes de rodar a checklist."
    exit 2
fi

reset_db

# arquivos para o teste de imagem: um WebP mínimo, um PNG disfarçado e um arquivo grande demais
printf 'RIFF\x24\x00\x00\x00WEBPVP8 \x18\x00\x00\x000\x01\x00\x9d\x01\x2a\x01\x00\x01\x00\x02\x00\x34\x25\xa4\x00\x03\x70\x00\xfe\xfb\x94\x00\x00' > "$TMP/ok.webp"
printf '\x89PNG\r\n\x1a\n0000000000000000' > "$TMP/fake.webp"
head -c 6000000 /dev/zero > "$TMP/big.webp"

# comportamentos gerais

section "Comportamentos gerais"

check GER-01 "URL inexistente" 404 GET /nada
check GER-02 "Método não suportado" 405 PATCH /categories/1 '{}'
check GER-03 "JSON com campo desconhecido" 400 POST /categories '{"name":"Teste","foo":1}'
check GER-04 "JSON quebrado" 400 POST /categories '{"name":'
check GER-05 "Id com letras" 400 GET /categories/abc
check GER-06 "Ordenação por campo inexistente" 400 GET "/categories?sort=abc"
expect GER-07 "Erro no formato userMessage/developerMessage" '.[0] | has("userMessage") and has("developerMessage")'
CT=text/plain check GER-08 "Content-Type não suportado" 415 POST /categories 'abc'
check GER-09 "Paginação" 200 GET "/categories?size=2&sort=name"
expect GER-10 "Página com o tamanho pedido" '.page.size == 2 and (.content | length) == 2'
check GER-11 "Dados de exemplo com acentos" 200 GET /categories/2
expect GER-12 "Acentos corretos (B3)" '.name == "Elétricos"'

cors=$(curl -s -o /dev/null -D - -X OPTIONS "$BASE/products" -H "Origin: $ORIGIN" \
    -H 'Access-Control-Request-Method: POST' | tr -d '\r' | grep -i '^access-control-allow-origin:' | sed 's/^[^:]*: //')
record GER-13 "CORS: preflight vindo do frontend (F4)" "OPTIONS /products com Origin" "$ORIGIN" "${cors:-ausente}"

# contrato da API (Swagger / OpenAPI), público para o time do frontend
AUTH="" check GER-19 "Contrato OpenAPI sem login" 200 GET /v3/api-docs
expect GER-20 "Contrato traz o login e a área do cliente" '.paths["/oauth/token"].post != null and .paths["/me/orders"].post != null and .components.securitySchemes.bearer != null'
expect GER-21 "Rotas públicas sem cadeado, protegidas com" '.paths["/products"].get.security == [] and .paths["/me/cart"].get.security == null'
AUTH="" check GER-22 "Tela do Swagger" 200 GET /swagger-ui/index.html

# CORS na configuração do Spring Security (aula 10): cabeçalhos de uma resposta vinda do frontend
cors_header() {
    local name="$1"
    shift
    curl -s -o /dev/null -D - "$@" | tr -d '\r' | grep -i "^$name:" | sed 's/^[^:]*: //'
}
got=$(cors_header access-control-allow-credentials -X OPTIONS "$BASE/oauth/token" -H "Origin: $ORIGIN" \
    -H 'Access-Control-Request-Method: POST' -H 'Access-Control-Request-Headers: authorization,content-type')
record GER-14 "CORS: preflight do login libera credenciais (cookie)" "OPTIONS /oauth/token com Origin" "true" "${got:-ausente}"
got=$(cors_header access-control-allow-headers -X OPTIONS "$BASE/oauth/token" -H "Origin: $ORIGIN" \
    -H 'Access-Control-Request-Method: POST' -H 'Access-Control-Request-Headers: authorization,content-type')
record GER-15 "CORS: cabeçalho Authorization liberado" "OPTIONS /oauth/token com Origin" "true" \
    "$([[ ${got,,} == *authorization* ]] && echo true || echo false)"
got=$(cors_header access-control-allow-origin "$BASE/clients" -H "Origin: $ORIGIN")
record GER-16 "CORS: erro 401 também volta com CORS (o frontend consegue ler)" "GET /clients sem login, com Origin" "$ORIGIN" "${got:-ausente}"
got=$(cors_header access-control-expose-headers "$BASE/products" -H "Origin: $ORIGIN")
record GER-17 "CORS: cabeçalho Location exposto" "GET /products com Origin" "true" \
    "$([[ ${got,,} == *location* ]] && echo true || echo false)"
CODE=$(curl -s -o /dev/null -w '%{http_code}' -X OPTIONS "$BASE/products" -H "Origin: http://site-estranho.example" \
    -H 'Access-Control-Request-Method: POST')
record GER-18 "CORS: origem desconhecida é recusada" "OPTIONS /products com outra Origin" 403 "$CODE"

# categorias

section "Categorias"

check CAT-01 "Listar" 200 GET /categories
check CAT-02 "Filtrar por parte do nome" 200 GET "/categories?name=hiper"
expect CAT-03 "Filtro devolve só a categoria certa" '.page.totalElements == 1 and .content[0].id == 1'
check CAT-04 "Buscar por id" 200 GET /categories/1
check CAT-05 "Id inexistente" 404 GET /categories/999
check CAT-06 "Criar" 201 POST /categories '{"name":"Categoria Teste","description":"Criada pela checklist"}'
CATEGORY=$(val .id)
expect_location CAT-07 "Location da categoria criada" "/categories/$CATEGORY"
check CAT-08 "Nome repetido, mesmo com outra caixa (B9)" 409 POST /categories '{"name":"categoria teste"}'
check CAT-09 "Dados inválidos" 400 POST /categories '{"name":"","description":"x"}'
check CAT-10 "Atualizar" 200 PUT "/categories/$CATEGORY" '{"name":"Categoria Teste 2","description":"Alterada"}'
check CAT-11 "Atualizar para um nome que já existe (B9)" 409 PUT "/categories/$CATEGORY" '{"name":"Hipercarros"}'
check CAT-12 "Excluir categoria ligada a produto" 400 DELETE /categories/1
check CAT-13 "Excluir categoria livre" 204 DELETE "/categories/$CATEGORY"
check CAT-14 "Excluir id inexistente" 404 DELETE /categories/999
check CAT-15 "Categoria de tipo de tecnologia nos dados de exemplo (F5)" 200 GET "/categories?name=voadores"
expect CAT-16 "Categoria Voadores existe (F5)" '.page.totalElements == 1'
TECHNOLOGY=$(val '.content[0].id // 0')
check CAT-17 "Catálogo filtrado pelo tipo de tecnologia (F5)" 200 GET "/products?summary&categoryId=$TECHNOLOGY"
expect CAT-18 "Há produto nessa tecnologia (F5)" '.page.totalElements >= 1'

# produtos

section "Produtos"

check PRO-01 "Listar" 200 GET "/products?size=5"
check PRO-02 "Listagem resumida ordenada por preço" 200 GET "/products?summary&sort=price,desc&size=1"
expect PRO-03 "Mais caro primeiro" '.content[0].id == 4'
check PRO-04 "Filtro por nome e faixa de preço" 200 GET "/products?summary&name=volt&minPrice=800000&maxPrice=900000"
expect PRO-05 "Só o produto esperado" '[.content[].id] == [2]'
check PRO-06 "Filtro por categoria" 200 GET "/products?summary&categoryId=4&size=50"
expect PRO-07 "Produto da categoria aparece" '[.content[].id] | index(4) != null'
check PRO-08 "Filtro por status" 200 GET "/products?summary&status=INACTIVE"
expect PRO-09 "Só o produto inativo" '[.content[].id] == [6]'
check PRO-10 "Status inválido no filtro" 400 GET "/products?status=XYZ"
check PRO-11 "Buscar por id" 200 GET /products/1
expect PRO-12 "Produto traz média e quantidade de avaliações (F9)" 'has("averageRating") and .reviewCount == 0'
check PRO-13 "Id inexistente" 404 GET /products/999
check PRO-14 "Criar" 201 POST /products '{"name":"Produto Teste","description":"Criado pela checklist","price":120000.50,"categoryIds":[4]}'
PRODUCT=$(val .id)
expect PRO-15 "Produto nasce ativo" '.status == "ACTIVE"'
expect_location PRO-16 "Location do produto criado" "/products/$PRODUCT"
check PRO-17 "Dados inválidos" 400 POST /products '{"name":"A","price":-1,"categoryIds":[]}'
check PRO-18 "Categoria inexistente" 400 POST /products '{"name":"Produto X","price":10,"categoryIds":[999]}'
check PRO-19 "Preço com três casas decimais" 400 POST /products '{"name":"Produto X","price":10.123,"categoryIds":[1]}'
expect PRO-20 "Mensagem do preço com os limites certos (B1, B8)" '.[0].userMessage == "Preço deve ter no máximo 8 dígitos inteiros e 2 casas decimais"'
check PRO-21 "Preço acima do limite (B8)" 400 POST /products '{"name":"Produto X","price":999999999,"categoryIds":[1]}'
check PRO-22 "Atualizar" 200 PUT "/products/$PRODUCT" '{"name":"Produto Teste 2","description":"Alterado","price":130000,"categoryIds":[4,2]}'
check PRO-23 "Ordenar por categoria é recusado (B5)" 400 GET "/products?sort=categories.name"
check PRO-24 "Mudar status" 200 PUT "/products/$PRODUCT/status" '{"status":"OUT_OF_STOCK","notes":"Esgotou"}'
check PRO-25 "Mesmo status" 400 PUT "/products/$PRODUCT/status" '{"status":"OUT_OF_STOCK","notes":"Esgotou"}'
check PRO-27 "Histórico de status" 200 GET "/products/$PRODUCT/status-history"
expect PRO-28 "Histórico com a mudança e o administrador" '.page.totalElements == 1 and .content[0].changedById == 1'
check PRO-29 "Excluir produto com histórico" 400 DELETE "/products/$PRODUCT"

upload PRO-30 "Enviar imagem WebP" 200 /products/1/image "$TMP/ok.webp"
IMAGE=$(val .imageUrl)
expect PRO-31 "Produto guarda só a URL da imagem" '.imageUrl | startswith("/uploads/products/")'
check PRO-32 "Ler a imagem pela URL" 200 GET "$IMAGE"
cache=$(grep -i '^cache-control:' "$TMP/head" | tr -d '\r' | sed 's/^[^:]*: //')
record PRO-44 "Imagem com cache HTTP de 30 dias (RNF-A07)" "cabeçalho Cache-Control" "true" \
    "$([[ $cache == *max-age=2592000* && $cache == *public* ]] && echo true || echo false)"
upload PRO-33 "Trocar a imagem" 200 /products/1/image "$TMP/ok.webp"
NEW_IMAGE=$(val .imageUrl)
check PRO-34 "Imagem antiga é apagada" 404 GET "$IMAGE"
upload PRO-35 "PNG renomeado para .webp" 400 /products/1/image "$TMP/fake.webp"
upload PRO-36 "Arquivo acima de 5 MB" 413 /products/1/image "$TMP/big.webp"
upload PRO-37 "Campo do arquivo com nome errado" 400 /products/1/image "$TMP/ok.webp" image
check PRO-38 "Remover a imagem (F9)" 204 DELETE /products/1/image
check PRO-39 "Arquivo removido do servidor (F9)" 404 GET "$NEW_IMAGE"
check PRO-40 "Produto sem imagem depois da remoção" 200 GET /products/1
expect PRO-41 "imageUrl volta a ser nulo (F9)" '.imageUrl == null'

check PRO-42 "Criar produto para excluir" 201 POST /products '{"name":"Produto Descartável","price":10,"categoryIds":[1]}'
check PRO-43 "Excluir produto livre" 204 DELETE "/products/$(val .id)"

# clientes

section "Clientes"

AUTH="" check CLI-01 "Cadastrar (público)" 201 POST /auth/register '{"name":"Carla Dias","email":"carla@email.com","password":"segredo123"}'
CARLA=$(val .id)
expect CLI-02 "Resposta sem a senha" '(has("password") or has("passwordHash")) | not'
expect_location CLI-03 "Location aponta para a conta do cliente" "/me"
AUTH="" check CLI-04 "E-mail repetido, mesmo com outra caixa" 409 POST /auth/register '{"name":"Carla Dois","email":"CARLA@EMAIL.COM","password":"segredo123"}'
AUTH="" check CLI-05 "E-mail de administrador" 409 POST /auth/register '{"name":"Outra Pessoa","email":"admin@acemotors.com","password":"segredo123"}'
AUTH="" check CLI-06 "Dados inválidos" 400 POST /auth/register '{"name":"C","email":"naoemail","password":"123"}'
expect CLI-07 "Um erro para cada campo inválido" 'length == 3'
check CLI-08 "Filtrar por nome e status" 200 GET "/clients?name=ana&status=ACTIVE"
expect CLI-09 "Filtro devolve só a Ana" '.page.totalElements == 1 and .content[0].id == 2'
check CLI-10 "Buscar por id" 200 GET "/clients/$CARLA"
check CLI-11 "Id de administrador não é cliente" 404 GET /clients/1
AUTH=$(client_auth $CARLA) check CLI-12 "Cliente atualiza o próprio nome e e-mail" 200 PUT /me '{"name":"Carla Dias Silva","email":"Carla.Dias@Email.com"}'
expect CLI-21 "E-mail salvo em minúsculas" '.email == "carla.dias@email.com"'
AUTH=$(client_auth $CARLA) check CLI-13 "Atualizar para e-mail de outra pessoa" 409 PUT /me '{"name":"Carla","email":"ana@email.com"}'
AUTH=$(client_auth $CARLA) check CLI-14 "Cliente desativa a própria conta" 204 DELETE /me
AUTH=$(client_auth $CARLA) check CLI-15 "Desativar de novo" 400 DELETE /me
check CLI-16 "Histórico de status" 200 GET "/clients/$CARLA/status-history"
expect CLI-17 "Histórico da desativação, sem administrador" '.content[0].notes == "Conta desativada pelo cliente" and .content[0].changedById == null and .content[0].newStatus == "INACTIVE"'
check CLI-18 "Endereços do cliente (atendimento)" 200 GET /clients/2/addresses
expect CLI-19 "Endereços da Ana" '.page.totalElements >= 1'
check CLI-20 "Telefones do cliente (atendimento)" 200 GET /clients/2/phones

# administradores

section "Administradores"

check ADM-01 "Listar" 200 GET /administrators
check ADM-02 "Criar" 201 POST /administrators '{"name":"Admin Dois","email":"admin2@acemotors.com","password":"segredo123"}'
ADMIN=$(val .id)
check ADM-03 "E-mail de cliente" 409 POST /administrators '{"name":"Admin Três","email":"ana@email.com","password":"segredo123"}'
check ADM-04 "Atualizar" 200 PUT "/administrators/$ADMIN" '{"name":"Admin Dois B","email":"admin2@acemotors.com"}'
# o administrador novo (com as permissões padrão) tenta excluir o 1, que tem histórico
AUTH="admin2@acemotors.com:segredo123" check ADM-06 "Excluir administrador que já alterou status" 400 DELETE /administrators/1
check ADM-05 "Excluir administrador sem histórico" 204 DELETE "/administrators/$ADMIN"
check ADM-07 "Id de cliente não é administrador" 404 GET /administrators/2

# endereços e telefones

section "Endereços e telefones"

AUTH=$ANA_AUTH check END-01 "Listar endereços" 200 GET /me/addresses
AUTH=$ANA_AUTH check END-02 "Criar endereço" 201 POST /me/addresses '{"street":"Rua das Flores","number":"10","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-100"}'
ADDRESS=$(val .id)
AUTH=$ANA_AUTH check END-03 "UF e CEP inválidos" 400 POST /me/addresses '{"street":"Rua A","number":"1","neighborhood":"C","city":"C","state":"pr","zipCode":"123"}'
AUTH=$BRUNO_AUTH check END-04 "Endereço de outro cliente" 404 GET "/me/addresses/$ADDRESS"
AUTH=$ANA_AUTH check END-05 "Atualizar endereço" 200 PUT "/me/addresses/$ADDRESS" '{"street":"Rua das Flores","number":"11","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-100"}'
AUTH=$ANA_AUTH check END-06 "Excluir endereço nunca usado" 204 DELETE "/me/addresses/$ADDRESS"

AUTH=$ANA_AUTH check TEL-01 "Listar telefones" 200 GET /me/phones
AUTH=$ANA_AUTH check TEL-02 "Criar telefone" 201 POST /me/phones '{"number":"45911112222"}'
PHONE=$(val .id)
AUTH=$ANA_AUTH check TEL-03 "Telefone com máscara" 400 POST /me/phones '{"number":"(45) 9111-2222"}'
AUTH=$ANA_AUTH check TEL-04 "Buscar telefone por id" 200 GET "/me/phones/$PHONE"
AUTH=$ANA_AUTH check TEL-05 "Atualizar telefone" 200 PUT "/me/phones/$PHONE" '{"number":"4532223333"}'
AUTH=$BRUNO_AUTH check TEL-06 "Telefone de outro cliente" 404 PUT "/me/phones/$PHONE" '{"number":"4532223333"}'
AUTH=$ANA_AUTH check TEL-07 "Excluir telefone" 204 DELETE "/me/phones/$PHONE"

# favoritos

section "Favoritos"

AUTH=$ANA_AUTH check FAV-01 "Favoritar" 201 POST /me/favorites '{"productId":1}'
FAVORITE=$(val .id)
AUTH=$ANA_AUTH check FAV-02 "Favoritar produto esgotado" 201 POST /me/favorites '{"productId":4}'
AUTH=$ANA_AUTH check FAV-03 "Favoritar o mesmo produto" 409 POST /me/favorites '{"productId":1}'
AUTH=$ANA_AUTH check FAV-04 "Produto inexistente" 404 POST /me/favorites '{"productId":999}'
AUTH=$(client_auth $CARLA) check FAV-05 "Cliente inativo" 400 POST "/me/favorites" '{"productId":1}'
AUTH=$ANA_AUTH check FAV-06 "Listar" 200 GET /me/favorites
expect FAV-07 "Favoritos com o resumo do produto e a avaliação (F9)" '.page.totalElements == 2 and (.content[0].product | has("averageRating"))'
AUTH=$BRUNO_AUTH check FAV-08 "Favorito de outro cliente" 404 DELETE "/me/favorites/$FAVORITE"
AUTH=$ANA_AUTH check FAV-09 "Remover" 204 DELETE "/me/favorites/$FAVORITE"

# formas de pagamento

section "Formas de pagamento salvas"

AUTH=$ANA_AUTH check FPG-01 "Salvar cartão de crédito" 201 POST /me/payment-methods '{"type":"CREDIT_CARD","nickname":"Visa","data":"4111-1111-1111-1111"}'
CARD=$(val .id)
expect FPG-02 "Só os 4 últimos dígitos são guardados" '.maskedData == "**** 1111"'
AUTH=$ANA_AUTH check FPG-03 "Salvar chave PIX" 201 POST /me/payment-methods '{"type":"PIX","nickname":"Chave","data":"ana@email.com"}'
expect FPG-04 "Chave PIX mascarada" '.maskedData == "ana***com"'
AUTH=$ANA_AUTH check FPG-05 "Cartão que não passa no Luhn" 400 POST /me/payment-methods '{"type":"CREDIT_CARD","nickname":"Ruim","data":"4111111111111112"}'
AUTH=$(client_auth $CARLA) check FPG-06 "Cliente inativo" 400 POST "/me/payment-methods" '{"type":"PIX","nickname":"x","data":"chavepix123"}'
AUTH=$ANA_AUTH check FPG-07 "Alterar o apelido" 200 PUT "/me/payment-methods/$CARD" '{"nickname":"Visa Black"}'
AUTH=$ANA_AUTH check FPG-08 "Tentar alterar o número do cartão" 400 PUT "/me/payment-methods/$CARD" '{"nickname":"x","data":"5555555555554444"}'
AUTH=$BRUNO_AUTH check FPG-09 "Forma de pagamento de outro cliente" 404 GET "/me/payment-methods/$CARD"
AUTH=$ANA_AUTH check FPG-10 "Listar" 200 GET /me/payment-methods
AUTH=$BRUNO_AUTH req POST /me/payment-methods '{"type":"CREDIT_CARD","nickname":"Master","data":"5555555555554444"}'
BRUNO_CARD=$(val .id)

# carrinho

section "Carrinho"

AUTH=$ANA_AUTH check CAR-01 "Primeiro acesso cria o carrinho" 200 GET /me/cart
expect CAR-02 "Carrinho novo vazio" '(.items | length) == 0 and .total == 0'
AUTH=$ANA_AUTH check CAR-03 "Adicionar item" 201 POST /me/cart/items '{"productId":5,"quantity":1}'
ITEM=$(val .id)
AUTH=$ANA_AUTH check CAR-04 "Adicionar o mesmo produto (só soma: 200)" 200 POST /me/cart/items '{"productId":5,"quantity":2}'
expect CAR-05 "Quantidade somada na mesma linha" ".id == $ITEM and .quantity == 3"
AUTH=$ANA_AUTH check CAR-06 "Produto esgotado" 400 POST /me/cart/items '{"productId":4,"quantity":1}'
AUTH=$ANA_AUTH check CAR-07 "Produto inativo" 400 POST /me/cart/items '{"productId":6,"quantity":1}'
AUTH=$ANA_AUTH check CAR-08 "Produto inexistente" 404 POST /me/cart/items '{"productId":999,"quantity":1}'
AUTH=$ANA_AUTH check CAR-09 "Quantidade zero" 400 POST /me/cart/items '{"productId":1,"quantity":0}'
AUTH=$ANA_AUTH check CAR-10 "Soma acima de 99" 400 POST /me/cart/items '{"productId":5,"quantity":97}'
AUTH=$(client_auth $CARLA) check CAR-11 "Cliente inativo" 400 POST "/me/cart/items" '{"productId":5,"quantity":1}'
AUTH=$ANA_AUTH check CAR-12 "Ver o carrinho" 200 GET /me/cart
expect CAR-13 "Total com o preço atual" '.totalQuantity == 3 and .total == 1350000'
AUTH=$ANA_AUTH check CAR-14 "Alterar a quantidade" 200 PUT "/me/cart/items/$ITEM" '{"quantity":1}'
AUTH=$BRUNO_AUTH check CAR-15 "Item de outro cliente" 404 PUT "/me/cart/items/$ITEM" '{"quantity":1}'
AUTH=$ANA_AUTH check CAR-16 "Remover item" 204 DELETE "/me/cart/items/$ITEM"
AUTH=$ANA_AUTH req POST /me/cart/items '{"productId":2,"quantity":1}'
AUTH=$ANA_AUTH check CAR-17 "Esvaziar" 204 DELETE /me/cart
AUTH=$ANA_AUTH check CAR-18 "Carrinho depois de esvaziar" 200 GET /me/cart
expect CAR-19 "Sem itens" '(.items | length) == 0'

# cupons

section "Cupons"

check CUP-01 "Listar" 200 GET /coupons
check CUP-02 "Filtrar por código, ativo e data" 200 GET "/coupons?code=ace&active=true&validOn=$(date +%F)"
expect CUP-03 "Filtro devolve o ACE10" '.page.totalElements == 1 and .content[0].code == "ACE10"'
check CUP-04 "Simular cupom percentual" 200 GET "/me/coupons/validate?code=ace10&subtotal=1000"
expect CUP-05 "10% de 1000" '.discount == 100 and .total == 900'
check CUP-06 "Simular cupom fixo maior que o subtotal" 200 GET "/me/coupons/validate?code=MENOS5000&subtotal=3000"
expect CUP-07 "Desconto limitado ao subtotal" '.discount == 3000 and .total == 0'
check CUP-08 "Cupom expirado" 400 GET "/me/coupons/validate?code=BLACK2025&subtotal=1000"
check CUP-09 "Cupom inexistente" 400 GET "/me/coupons/validate?code=NADA&subtotal=1000"
check CUP-10 "Subtotal negativo" 400 GET "/me/coupons/validate?code=ACE10&subtotal=-1"
check CUP-11 "Criar" 201 POST /coupons '{"code":"teste1","type":"PERCENTAGE","value":50,"startDate":"2026-01-01","expirationDate":"2030-12-31","maxUsage":1}'
COUPON=$(val .id)
expect CUP-12 "Código salvo em maiúsculas" '.code == "TESTE1"'
check CUP-13 "Código repetido" 409 POST /coupons '{"code":"TESTE1","type":"PERCENTAGE","value":50,"startDate":"2026-01-01","expirationDate":"2030-12-31","maxUsage":1}'
check CUP-14 "Percentual acima de 100" 400 POST /coupons '{"code":"PCT200","type":"PERCENTAGE","value":200,"startDate":"2026-01-01","expirationDate":"2030-12-31","maxUsage":1}'
check CUP-15 "Expiração antes do início" 400 POST /coupons '{"code":"INVERTIDO","type":"PERCENTAGE","value":5,"startDate":"2030-12-01","expirationDate":"2030-11-01","maxUsage":1}'
check CUP-16 "Atualizar" 200 PUT "/coupons/$COUPON" '{"code":"TESTE1","type":"PERCENTAGE","value":50,"startDate":"2026-01-01","expirationDate":"2030-12-31","maxUsage":1}'
req POST /coupons '{"code":"TEMPORARIO","type":"FIXED_VALUE","value":100,"startDate":"2026-01-01","expirationDate":"2030-12-31","maxUsage":5}'
TEMPORARY=$(val .id)
check CUP-17 "Desativar" 204 PUT "/coupons/$TEMPORARY/active" 'false'
check CUP-18 "Cupom desativado não vale" 400 GET "/me/coupons/validate?code=TEMPORARIO&subtotal=1000"
check CUP-19 "Excluir cupom nunca usado" 204 DELETE "/coupons/$TEMPORARY"
req POST /coupons '{"code":"GRATIS","type":"FIXED_VALUE","value":9999999999,"startDate":"2026-01-01","expirationDate":"2030-12-31","maxUsage":5}'

# checkout

section "Checkout"

AUTH=$ANA_AUTH check PED-01 "Carrinho vazio" 400 POST /me/orders '{"addressId":1}'
AUTH=$ANA_AUTH req POST /me/cart/items '{"productId":5,"quantity":2}'
ITEM_A=$(val .id)
AUTH=$ANA_AUTH req POST /me/cart/items '{"productId":2,"quantity":1}'
AUTH=$ANA_AUTH check PED-02 "Sem endereço" 400 POST /me/orders '{}'
AUTH=$ANA_AUTH check PED-03 "Endereço de outro cliente" 400 POST /me/orders '{"addressId":2}'
AUTH=$ANA_AUTH check PED-04 "Cupom inexistente" 400 POST /me/orders '{"addressId":1,"couponCode":"NADA"}'
AUTH=$ANA_AUTH check PED-05 "Cupom expirado" 400 POST /me/orders '{"addressId":1,"couponCode":"BLACK2025"}'
AUTH=$ANA_AUTH check PED-06 "Item que não é do carrinho" 400 POST /me/orders '{"addressId":1,"cartItemIds":[999]}'
AUTH=$(client_auth $CARLA) check PED-07 "Cliente inativo" 400 POST "/me/orders" '{"addressId":1}'
AUTH=$ANA_AUTH check PED-08 "Comprar só um item, com id repetido e cupom (B6)" 201 POST /me/orders "{\"addressId\":1,\"couponCode\":\"ace10\",\"cartItemIds\":[$ITEM_A,$ITEM_A]}"
ORDER1=$(val .id)
ORDER1_ITEM=$(val '.items[0].id')
expect PED-09 "Subtotal, desconto de 10% e total" '.subtotal == 900000 and .discount == 90000 and .total == 810000'
expect PED-10 "Pedido nasce aguardando pagamento, com o endereço copiado" '.status == "AWAITING_PAYMENT" and (.deliveryAddress | startswith("Av. Brasil, 1500"))'
expect_location PED-11 "Location aponta para o pedido" "/me/orders/$ORDER1"
AUTH=$ANA_AUTH check PED-12 "Carrinho depois da compra parcial" 200 GET /me/cart
expect PED-13 "Só o item não comprado continua no carrinho" '[.items[].productId] == [2]'
check PED-14 "Uso do cupom contado" 200 GET /coupons/1
expect PED-15 "Um uso" '.currentUsage == 1'
check CUP-20 "Cupom usado não muda de código" 400 PUT /coupons/1 '{"code":"ACE15","type":"PERCENTAGE","value":10,"startDate":"2026-01-01","expirationDate":"2027-12-31","maxUsage":100}'
check CUP-21 "Cupom usado ainda edita os outros campos" 200 PUT /coupons/1 '{"code":"ace10","type":"PERCENTAGE","value":10,"startDate":"2026-01-01","expirationDate":"2027-12-31","maxUsage":150}'
check PED-16 "Histórico do pedido" 200 GET "/orders/$ORDER1/status-history"
expect PED-17 "Registro de criação sem administrador" '.content[0].notes == "Pedido criado" and .content[0].changedById == null'

# preço e endereço mudam depois da compra; o pedido não pode mudar
req PUT /products/5 '{"name":"Ace Spark GT","description":"Esportivo elétrico de entrada","price":999999,"categoryIds":[2,3]}'
AUTH=$ANA_AUTH req PUT /me/addresses/1 '{"street":"Rua Nova","number":"9","neighborhood":"Outro","city":"Curitiba","state":"PR","zipCode":"80000-000"}'
check PED-18 "Pedido depois de mudar preço e endereço" 200 GET "/orders/$ORDER1"
expect PED-19 "Preço congelado" '.items[0].unitPrice == 450000 and .total == 810000'
expect PED-20 "Endereço congelado" '.deliveryAddress | startswith("Av. Brasil, 1500")'
req PUT /products/5 '{"name":"Ace Spark GT","description":"Esportivo elétrico de entrada","price":450000,"categoryIds":[2,3]}'
AUTH=$ANA_AUTH check PED-21 "Excluir endereço usado em pedido" 204 DELETE /me/addresses/1
AUTH=$ANA_AUTH check PED-22 "Endereço desativado some da lista" 200 GET /me/addresses
expect PED-23 "Lista sem o endereço" '.page.totalElements == 0'
AUTH=$ANA_AUTH check PED-24 "Checkout com endereço desativado" 400 POST /me/orders '{"addressId":1}'
AUTH=$ANA_AUTH req POST /me/addresses '{"street":"Av. Brasil","number":"1500","complement":"Ap 12","neighborhood":"Centro","city":"Cascavel","state":"PR","zipCode":"85800-000"}'
ADDRESS=$(val .id)

check PED-25 "Consultar pedido" 200 GET "/orders/$ORDER1"
check PED-26 "Pedido inexistente" 404 GET /orders/999
AUTH=$ANA_AUTH check PED-27 "Detalhe do pedido pela rota do cliente (F9)" 200 GET "/me/orders/$ORDER1"
AUTH=$BRUNO_AUTH check PED-28 "Pedido de outro cliente pela rota do cliente (F9)" 404 GET "/me/orders/$ORDER1"
AUTH=$ANA_AUTH check PED-29 "Histórico de pedidos do cliente" 200 GET /me/orders
expect PED-30 "Um pedido no histórico" '.page.totalElements == 1'
check PED-31 "Listagem administrativa com filtros" 200 GET "/orders?clientId=2&status=AWAITING_PAYMENT&from=$(date +%F)&to=$(date +%F)"
expect PED-32 "Filtros encontram o pedido" ".content[0].id == $ORDER1"
check PED-33 "Data inválida no filtro" 400 GET "/orders?from=ontem"

# pagamentos

section "Pagamentos"

check PAG-01 "Sem forma de pagamento" 400 POST "/me/orders/$ORDER1/payments" '{}'
check PAG-02 "Cartão sem número" 400 POST "/me/orders/$ORDER1/payments" '{"method":"CREDIT_CARD"}'
check PAG-03 "Cartão inválido fica registrado como recusado" 201 POST "/me/orders/$ORDER1/payments" '{"method":"CREDIT_CARD","cardNumber":"4111111111111112"}'
expect PAG-04 "Pagamento recusado" '.status == "DECLINED" and .amount == 810000'
check PAG-05 "Cartão salvo de outro cliente" 400 POST "/me/orders/$ORDER1/payments" "{\"method\":\"CREDIT_CARD\",\"savedPaymentMethodId\":$BRUNO_CARD}"
check PAG-06 "Cartão salvo de tipo diferente" 400 POST "/me/orders/$ORDER1/payments" "{\"method\":\"DEBIT_CARD\",\"savedPaymentMethodId\":$CARD}"
check PAG-07 "Pedido inexistente" 404 POST /me/orders/999/payments '{"method":"PIX"}'
check PAG-08 "Cartão válido" 201 POST "/me/orders/$ORDER1/payments" '{"method":"CREDIT_CARD","cardNumber":"4111 1111 1111 1111"}'
PAYMENT1=$(val .id)
expect PAG-09 "Pagamento aprovado" '.status == "APPROVED"'
expect_location PAG-10 "Location aponta para o pagamento" "/me/payments/$PAYMENT1"
check PAG-11 "Pedido depois do pagamento aprovado" 200 GET "/orders/$ORDER1"
expect PAG-12 "Pedido pago automaticamente" '.status == "PAID"'
check PAG-13 "Pagar pedido já pago" 400 POST "/me/orders/$ORDER1/payments" '{"method":"PIX"}'
check PAG-14 "Tentativas de pagamento do pedido" 200 GET "/orders/$ORDER1/payments"
expect PAG-15 "Duas tentativas registradas" '.page.totalElements == 2'
check PAG-16 "Histórico do pagamento" 200 GET "/payments/$PAYMENT1/status-history"
check PAG-17 "Confirmar pagamento que não é PIX" 400 POST "/me/payments/$PAYMENT1/confirm"

# pedido 2: o item que sobrou no carrinho, com o cupom de um uso só, pago com PIX
AUTH=$ANA_AUTH check PAG-18 "Checkout com cupom de 50%" 201 POST /me/orders "{\"addressId\":$ADDRESS,\"couponCode\":\"TESTE1\"}"
ORDER2=$(val .id)
ORDER2_ITEM=$(val '.items[0].id')
expect PAG-19 "Desconto de 50%" '.subtotal == 890000 and .total == 445000'
check PAG-20 "Pagar com PIX" 201 POST "/me/orders/$ORDER2/payments" '{"method":"PIX"}'
PIX=$(val .id)
expect PAG-21 "PIX pendente com código copia e cola" '.status == "PENDING" and (.transactionCode | startswith("000201"))'
check PAG-22 "Outra tentativa com PIX pendente" 400 POST "/me/orders/$ORDER2/payments" '{"method":"CREDIT_CARD","cardNumber":"4111111111111111"}'
check PAG-23 "Administrador não marca como pago à mão (B2)" 400 PUT "/orders/$ORDER2/status" '{"status":"PAID","notes":"manual"}'
check PAG-24 "Confirmar o PIX" 200 POST "/me/payments/$PIX/confirm"
expect PAG-25 "PIX aprovado" '.status == "APPROVED"'
check PAG-26 "Pedido depois do PIX confirmado" 200 GET "/orders/$ORDER2"
expect PAG-27 "Pedido pago" '.status == "PAID"'
check PAG-28 "Confirmar o mesmo PIX de novo" 400 POST "/me/payments/$PIX/confirm"

# pedido 3: cupom esgotado, cartão salvo e cancelamento com estorno
AUTH=$ANA_AUTH req POST /me/cart/items '{"productId":1,"quantity":1}'
AUTH=$ANA_AUTH check PAG-29 "Cupom que atingiu o limite de usos" 400 POST /me/orders "{\"addressId\":$ADDRESS,\"couponCode\":\"TESTE1\"}"
AUTH=$ANA_AUTH check PAG-30 "Checkout com cupom de valor fixo" 201 POST /me/orders "{\"addressId\":$ADDRESS,\"couponCode\":\"MENOS5000\"}"
ORDER3=$(val .id)
expect PAG-31 "Desconto fixo" '.discount == 5000 and .total == 3495000'
check PAG-32 "Pagar com cartão salvo" 201 POST "/me/orders/$ORDER3/payments" "{\"method\":\"CREDIT_CARD\",\"savedPaymentMethodId\":$CARD}"
PAYMENT3=$(val .id)
expect PAG-33 "Aprovado com a forma salva" ".status == \"APPROVED\" and .savedPaymentMethodId == $CARD"
AUTH=$ANA_AUTH check PAG-34 "Excluir forma de pagamento já usada" 400 DELETE "/me/payment-methods/$CARD"
check PAG-35 "Administrador cancela pedido pago" 200 PUT "/orders/$ORDER3/status" '{"status":"CANCELLED","notes":"Arrependimento"}'
check PAG-36 "Pagamento do pedido cancelado" 200 GET "/payments/$PAYMENT3"
expect PAG-37 "Pagamento estornado" '.status == "REFUNDED"'
check PAG-38 "Cupom do pedido cancelado" 200 GET /coupons/2
expect PAG-39 "Uso do cupom devolvido" '.currentUsage == 0'
check PAG-40 "Pagar pedido cancelado" 400 POST "/me/orders/$ORDER3/payments" '{"method":"PIX"}'

# pedido 4: o cliente desiste do PIX e depois cancela o próprio pedido
AUTH=$ANA_AUTH req POST /me/cart/items '{"productId":5,"quantity":1}'
AUTH=$ANA_AUTH req POST /me/orders "{\"addressId\":$ADDRESS,\"couponCode\":\"ACE10\"}"
ORDER4=$(val .id)
req POST "/me/orders/$ORDER4/payments" '{"method":"PIX"}'
PIX4=$(val .id)
check PAG-41 "Cancelar PIX pendente (F8)" 200 POST "/me/payments/$PIX4/cancel"
expect PAG-42 "PIX cancelado fica recusado (F8)" '.status == "DECLINED"'
check PAG-43 "Cancelar PIX que não está pendente (F8)" 400 POST "/me/payments/$PIX4/cancel"
check PAG-44 "Nova tentativa liberada depois de cancelar o PIX (F8)" 201 POST "/me/orders/$ORDER4/payments" '{"method":"CREDIT_CARD","cardNumber":"4111111111111112"}'
AUTH=$BRUNO_AUTH check PAG-45 "Outro cliente tenta cancelar o pedido (F10)" 404 POST "/me/orders/$ORDER4/cancel"
AUTH=$ANA_AUTH check PAG-46 "Cliente cancela o próprio pedido (F10)" 200 POST "/me/orders/$ORDER4/cancel"
expect PAG-47 "Pedido cancelado (F10)" '.status == "CANCELLED"'
check PAG-48 "Cupom depois do cancelamento pelo cliente" 200 GET /coupons/1
expect PAG-49 "Uso devolvido (resta o do pedido 1)" '.currentUsage == 1'
AUTH=$ANA_AUTH check PAG-50 "Cliente tenta cancelar pedido já pago (F10)" 400 POST "/me/orders/$ORDER1/cancel"

# pedido 5: PIX pendente é recusado quando o pedido é cancelado
AUTH=$BRUNO_AUTH req POST /me/cart/items '{"productId":2,"quantity":1}'
AUTH=$BRUNO_AUTH req POST /me/orders '{"addressId":2}'
ORDER5=$(val .id)
req POST "/me/orders/$ORDER5/payments" '{"method":"PIX"}'
PIX5=$(val .id)
AUTH=$BRUNO_AUTH check PAG-51 "Cancelar pedido com PIX pendente (F10)" 200 POST "/me/orders/$ORDER5/cancel"
check PAG-52 "PIX do pedido cancelado" 200 GET "/payments/$PIX5"
expect PAG-53 "PIX pendente recusado" '.status == "DECLINED"'

# pedido 6: cupom cobre o valor inteiro
AUTH=$ANA_AUTH req POST /me/cart/items '{"productId":5,"quantity":1}'
AUTH=$ANA_AUTH check PAG-54 "Checkout com total zero" 201 POST /me/orders "{\"addressId\":$ADDRESS,\"couponCode\":\"GRATIS\"}"
ORDER6=$(val .id)
expect PAG-55 "Pedido sem valor a pagar já sai pago (B10)" '.total == 0 and .status == "PAID"'

# status do pedido

section "Status do pedido"

check STA-01 "Pago direto para entregue" 400 PUT "/orders/$ORDER1/status" '{"status":"DELIVERED","notes":"x"}'
check STA-03 "Pago para enviado" 200 PUT "/orders/$ORDER1/status" '{"status":"SHIPPED","notes":"Enviado"}'
check STA-04 "Enviado para cancelado" 400 PUT "/orders/$ORDER1/status" '{"status":"CANCELLED","notes":"x"}'
check STA-05 "Avaliar antes da entrega" 400 POST "/me/order-items/$ORDER1_ITEM/review" '{"rating":5}'
check STA-06 "Enviado para entregue" 200 PUT "/orders/$ORDER1/status" '{"status":"DELIVERED","notes":"Entregue"}'
check STA-07 "Reabrir pedido cancelado" 400 PUT "/orders/$ORDER3/status" '{"status":"AWAITING_PAYMENT","notes":"x"}'
check STA-08 "Histórico completo do pedido" 200 GET "/orders/$ORDER1/status-history"
expect STA-09 "Quatro registros: criado, pago, enviado, entregue" '.page.totalElements == 4'

# produto que fica indisponível depois de entrar no carrinho
AUTH=$BRUNO_AUTH req POST /me/cart/items '{"productId":3,"quantity":1}'
req PUT /products/3/status '{"status":"OUT_OF_STOCK","notes":"Esgotou"}'
AUTH=$BRUNO_AUTH check STA-10 "Carrinho com produto que esgotou" 200 GET /me/cart
expect STA-11 "Carrinho mostra o novo status" '.items[0].productStatus == "OUT_OF_STOCK"'
AUTH=$BRUNO_AUTH check STA-12 "Checkout com item indisponível" 400 POST /me/orders '{"addressId":2}'
req PUT /products/3/status '{"status":"ACTIVE","notes":"Voltou"}'
AUTH=$BRUNO_AUTH check STA-13 "Checkout depois que o produto volta" 201 POST /me/orders '{"addressId":2}'

# avaliações

section "Avaliações"

check AVA-01 "Avaliar item de pedido entregue" 201 POST "/me/order-items/$ORDER1_ITEM/review" '{"rating":5,"comment":"Excelente"}'
REVIEW=$(val .id)
expect_location AVA-02 "Location aponta para a avaliação" "/reviews/$REVIEW"
check AVA-03 "Avaliar o mesmo item de novo" 409 POST "/me/order-items/$ORDER1_ITEM/review" '{"rating":4}'
check AVA-04 "Nota acima de 5" 400 POST "/me/order-items/$ORDER1_ITEM/review" '{"rating":6}'
check AVA-05 "Item de pedido ainda não entregue" 400 POST "/me/order-items/$ORDER2_ITEM/review" '{"rating":3}'
check AVA-06 "Item inexistente" 404 POST /me/order-items/999/review '{"rating":3}'
check AVA-07 "Avaliações do produto" 200 GET /products/5/reviews
expect AVA-08 "Lista com a média" '.averageRating == 5 and .reviews.page.totalElements == 1'
check AVA-09 "Produto avaliado" 200 GET /products/5
expect AVA-10 "Produto traz a média e a quantidade (F9)" '.averageRating == 5 and .reviewCount == 1'
check AVA-11 "Catálogo resumido com avaliação" 200 GET "/products?summary&name=spark"
expect AVA-12 "Resumo traz a média e a quantidade (F9)" '.content[0].averageRating == 5 and .content[0].reviewCount == 1'
check AVA-13 "Pedido com item avaliado" 200 GET "/orders/$ORDER1"
expect AVA-14 "Item do pedido aponta para a avaliação (F9)" ".items[0].reviewId == $REVIEW"
check AVA-15 "Pedido com item não avaliado" 200 GET "/orders/$ORDER2"
expect AVA-16 "Item sem avaliação vem nulo (F9)" '.items[0].reviewId == null'
check AVA-17 "Editar avaliação" 200 PUT "/me/reviews/$REVIEW" '{"rating":4,"comment":"Muito bom"}'
AUTH=$BRUNO_AUTH check AVA-22 "Cliente não edita avaliação de outro cliente" 404 PUT "/me/reviews/$REVIEW" '{"rating":1}'
AUTH=$ANA_AUTH check AVA-23 "Cliente não modera avaliação pela rota do administrador" 403 DELETE "/reviews/$REVIEW"
check AVA-18 "Média depois da edição" 200 GET /products/5/reviews
expect AVA-19 "Média recalculada" '.averageRating == 4'
check AVA-20 "Produto sem avaliações" 200 GET /products/1/reviews
expect AVA-21 "Média nula e lista vazia" '.averageRating == null and .reviews.page.totalElements == 0'

# relatórios

section "Relatórios de vendas"

# vendidos: pedido 1 (entregue, 810.000), pedido 2 (pago, 445.000) e pedido 6 (pago, 0)
# ficam de fora: pedidos 3, 4 e 5 (cancelados) e o último do Bruno (aguardando pagamento)
check REL-01 "Vendas por dia" 200 GET /reports/sales/by-day
expect REL-02 "Três pedidos vendidos, total com desconto" 'length == 1 and .[0].orders == 3 and .[0].total == 1255000'
check REL-03 "Vendas por produto" 200 GET /reports/sales/by-product
expect REL-04 "Produto 5: 3 unidades, sem desconto" '(map(select(.productId == 5))[0]) | .quantity == 3 and .total == 1350000'
expect REL-05 "Produto 2: 1 unidade" '(map(select(.productId == 2))[0]) | .quantity == 1 and .total == 890000'
check REL-06 "Vendas por categoria" 200 GET /reports/sales/by-category
expect REL-07 "Elétricos soma os dois produtos" '(map(select(.categoryId == 2))[0]) | .quantity == 4 and .total == 2240000'
check REL-08 "Período sem vendas" 200 GET "/reports/sales/by-day?from=2025-01-01&to=2025-01-31"
expect REL-09 "Lista vazia" 'length == 0'
check REL-10 "Período invertido" 400 GET "/reports/sales/by-product?from=2026-11-30&to=2026-11-01"
check REL-11 "Data inválida" 400 GET "/reports/sales/by-day?from=abc"

# exclusões com vínculo

section "Exclusões com vínculo"

check EXC-01 "Excluir cupom usado em pedido" 400 DELETE /coupons/1
check EXC-02 "Excluir produto que está em pedido" 400 DELETE /products/5
check EXC-06 "Excluir avaliação" 204 DELETE "/reviews/$REVIEW"
check EXC-07 "Avaliação excluída" 404 GET "/reviews/$REVIEW"

# troca e recuperação de senha (RF11)

section "Senha"

AUTH="" req POST /auth/register '{"name":"Iara Melo","email":"iara@email.com","password":"segredo123"}'
IARA=$(val .id)
if [ "$MODE" = oauth ]; then
    rm -f "$TMP/jar.iara"
    token_req "angular:$(client_secret angular)" -c "$TMP/jar.iara" -d grant_type=password \
        -d username=iara@email.com -d password=segredo123
fi
AUTH="iara@email.com:segredo123" check SEN-01 "Trocar com a senha atual errada" 400 PUT /me/password '{"currentPassword":"errada123","newPassword":"novaSenha123"}'
expect SEN-02 "Mensagem de senha atual incorreta" '.[0].userMessage == "Senha atual incorreta"'
AUTH="iara@email.com:segredo123" check SEN-03 "Senha nova igual à atual" 400 PUT /me/password '{"currentPassword":"segredo123","newPassword":"segredo123"}'
AUTH="iara@email.com:segredo123" check SEN-04 "Senha nova curta demais" 400 PUT /me/password '{"currentPassword":"segredo123","newPassword":"123"}'
expect SEN-05 "Erro no campo da senha nova" '.[0].userMessage | startswith("Senha nova")'
AUTH="iara@email.com:segredo123" check SEN-06 "Trocar a senha" 204 PUT /me/password '{"currentPassword":"segredo123","newPassword":"novaSenha123"}'
TOKENS=()
AUTH="iara@email.com:segredo123" check SEN-07 "Senha antiga não entra mais" 401 GET /me
AUTH="iara@email.com:novaSenha123" check SEN-08 "Senha nova entra" 200 GET /me
if [ "$MODE" = oauth ]; then
    token_req "angular:$(client_secret angular)" -b "$TMP/jar.iara" -d grant_type=refresh_token
    record SEN-09 "Sessão aberta antes da troca não renova" "POST /oauth/token grant_type=refresh_token" 400 "$CODE"
fi
AUTH=$ADMIN_AUTH check SEN-10 "Administrador troca a própria senha" 204 PUT /me/password '{"currentPassword":"senha12345","newPassword":"adminNova123"}'
TOKENS=()
AUTH="admin@acemotors.com:adminNova123" check SEN-11 "Administrador volta para a senha original" 204 PUT /me/password '{"currentPassword":"adminNova123","newPassword":"senha12345"}'
TOKENS=()

AUTH="" check SEN-12 "Recuperação para e-mail sem conta (não revela)" 204 POST /auth/password-recovery '{"email":"ninguem@email.com"}'
AUTH="" check SEN-13 "Recuperação com e-mail inválido" 400 POST /auth/password-recovery '{"email":"naoemail"}'
AUTH="" check SEN-14 "Pedir recuperação" 204 POST /auth/password-recovery '{"email":"IARA@email.com"}'
count=$(echo "select count(*) from password_recovery where person_id = $IARA and used = 0;" | sql)
record SEN-15 "Pedido registrado no banco" "SELECT count(*)" "1" "$count"
AUTH="" check SEN-16 "Token inexistente" 400 POST /auth/password-reset '{"token":"token-que-nao-existe","newPassword":"outraSenha123"}'
expect SEN-17 "Mensagem de link inválido" '.[0].userMessage == "Link de redefinição inválido ou expirado. Peça um novo"'

# o link "enviado" fica no log da API (e-mail simulado): APP_LOG=<arquivo do log> para testar a redefinição
recovery_token() {
    local token="" previous="${2-}"
    for _ in $(seq 1 10); do
        token=$(grep -a "Recuperação de senha para $1:" "$APP_LOG" 2>/dev/null | tail -1 | sed 's/.*token=\([^ ]*\).*/\1/')
        [ -n "$token" ] && [ "$token" != "$previous" ] && break
        sleep 0.5
    done
    echo "$token"
}
if [ -n "${APP_LOG-}" ] && [ -f "$APP_LOG" ]; then
    FIRST=$(recovery_token iara@email.com)
    record SEN-18 "Link de recuperação \"enviado\" (no log)" "log da API" "true" "$([ -n "$FIRST" ] && echo true || echo false)"
    count=$(echo "select count(*) from password_recovery where token = '$FIRST';" | sql)
    record SEN-19 "Banco guarda só o hash do token" "SELECT count(*) pelo token" "0" "$count"
    AUTH="" req POST /auth/password-recovery '{"email":"iara@email.com"}'
    SECOND=$(recovery_token iara@email.com "$FIRST")
    AUTH="" check SEN-20 "Link antigo não vale depois de um pedido novo" 400 POST /auth/password-reset "{\"token\":\"$FIRST\",\"newPassword\":\"outraSenha123\"}"
    AUTH="" check SEN-21 "Redefinir a senha pelo link" 204 POST /auth/password-reset "{\"token\":\"$SECOND\",\"newPassword\":\"outraSenha123\"}"
    AUTH="" check SEN-22 "Link usado não vale de novo" 400 POST /auth/password-reset "{\"token\":\"$SECOND\",\"newPassword\":\"maisUma12345\"}"
    TOKENS=()
    AUTH="iara@email.com:outraSenha123" check SEN-23 "Login com a senha redefinida" 200 GET /me
    AUTH="" req POST /auth/password-recovery '{"email":"iara@email.com"}'
    THIRD=$(recovery_token iara@email.com "$SECOND")
    echo "update password_recovery set expires_at = now(6) - interval 1 minute where person_id = $IARA and used = 0;" | sql
    AUTH="" check SEN-24 "Link vencido" 400 POST /auth/password-reset "{\"token\":\"$THIRD\",\"newPassword\":\"outraSenha456\"}"
    req PUT "/clients/$IARA/status" '{"status":"BLOCKED","notes":"Teste"}'
    before=$(grep -ac "Recuperação de senha para iara@email.com:" "$APP_LOG")
    AUTH="" check SEN-25 "Conta bloqueada pede recuperação (mesma resposta)" 204 POST /auth/password-recovery '{"email":"iara@email.com"}'
    sleep 1
    after=$(grep -ac "Recuperação de senha para iara@email.com:" "$APP_LOG")
    record SEN-26 "Conta bloqueada não recebe o link" "log da API" "$before" "$after"
else
    echo "[ PULO ] SEN-18 a SEN-26: rode com APP_LOG=<arquivo do log da API> para testar a redefinição pelo link"
fi

# limite de links de recuperação por conta (RNF-A08): passou do limite, responde 204 mas não gera link
for _ in 1 2 3 4 5 6 7; do
    AUTH="" req POST /auth/password-recovery '{"email":"bruno@email.com"}'
done
record SEN-27 "Sete pedidos de recuperação seguidos" "POST /auth/password-recovery (7x)" 204 "$CODE"
count=$(echo "select count(*) from password_recovery where person_id = 3;" | sql)
record SEN-28 "Só 5 links por hora para a mesma conta" "SELECT count(*)" "5" "$count"

# ciclo de vida da conta: desativação pelo cliente, bloqueio pelo administrador e anonimização (LGPD)

section "Conta"

# cliente com pedidos, para conferir o que acontece com eles
AUTH="" req POST /auth/register '{"name":"Hugo Reis","email":"hugo@email.com","password":"segredo123"}'
HUGO=$(val .id)
HUGO_AUTH="hugo@email.com:segredo123"
AUTH=$HUGO_AUTH req POST /me/addresses '{"street":"Rua B","number":"2","neighborhood":"Centro","city":"Toledo","state":"PR","zipCode":"85900000"}'
HUGO_ADDRESS=$(val .id)
AUTH=$HUGO_AUTH req POST /me/phones '{"number":"4533335555"}'
AUTH=$HUGO_AUTH req POST /me/favorites '{"productId":1}'
AUTH=$HUGO_AUTH req POST /me/payment-methods '{"type":"PIX","nickname":"Meu PIX","data":"hugo@email.com"}'
AUTH=$HUGO_AUTH req POST /me/cart/items '{"productId":1,"quantity":1}'
AUTH=$HUGO_AUTH req POST /me/orders "{\"addressId\":$HUGO_ADDRESS}"
HUGO_PAID=$(val .id)
AUTH=$HUGO_AUTH req POST "/me/orders/$HUGO_PAID/payments" '{"method":"CREDIT_CARD","cardNumber":"4111111111111111"}'
AUTH=$HUGO_AUTH check CON-01 "Não desativa com pedido pago ainda não entregue" 400 DELETE /me
expect CON-02 "Motivo: pedido em andamento" '.[0].userMessage | startswith("Há pedidos pagos ou em entrega")'
req PUT "/orders/$HUGO_PAID/status" '{"status":"SHIPPED","notes":"Enviado"}'
req PUT "/orders/$HUGO_PAID/status" '{"status":"DELIVERED","notes":"Entregue"}'
AUTH=$HUGO_AUTH req POST /me/cart/items '{"productId":1,"quantity":1}'
AUTH=$HUGO_AUTH req POST /me/orders "{\"addressId\":$HUGO_ADDRESS}"
HUGO_WAITING=$(val .id)
AUTH=$HUGO_AUTH req POST /me/cart/items '{"productId":2,"quantity":1}'
AUTH=$HUGO_AUTH check CON-03 "Desativa depois que o pedido foi entregue" 204 DELETE /me
check CON-04 "Pedido aguardando pagamento é cancelado junto" 200 GET "/orders/$HUGO_WAITING"
expect CON-05 "Pedido cancelado" '.status == "CANCELLED"'
check CON-06 "Pedido entregue continua como estava" 200 GET "/orders/$HUGO_PAID"
expect CON-07 "Pedido entregue" '.status == "DELIVERED"'

TOKENS=()
AUTH=$HUGO_AUTH check CON-08 "Conta desativada ainda faz login dentro do prazo" 200 GET /me
expect CON-09 "Status INACTIVE e data da desativação" '.status == "INACTIVE" and .deactivatedAt != null'
AUTH=$HUGO_AUTH check CON-10 "Conta desativada não compra" 400 POST /me/cart/items '{"productId":1,"quantity":1}'
AUTH=$HUGO_AUTH check CON-11 "Reativar dentro do prazo" 200 POST /me/reactivate
expect CON-12 "Conta ativa de novo" '.status == "ACTIVE" and .deactivatedAt == null'
AUTH=$HUGO_AUTH check CON-13 "Reativar conta que já está ativa" 400 POST /me/reactivate
AUTH=$HUGO_AUTH check CON-14 "Volta a comprar" 200 GET /me/cart
AUTH=$ADMIN_AUTH check CON-15 "Administrador não desativa conta pelo /me" 403 DELETE /me
check CON-16 "Administrador não deixa o cliente INACTIVE" 400 PUT "/clients/$HUGO/status" '{"status":"INACTIVE","notes":"x"}'

# bloqueio pelo administrador
if [ "$MODE" = oauth ]; then
    rm -f "$TMP/jar.hugo"
    token_req "angular:$(client_secret angular)" -c "$TMP/jar.hugo" -d grant_type=password \
        -d username=hugo@email.com -d password=segredo123
fi
check CON-17 "Administrador bloqueia o cliente" 200 PUT "/clients/$HUGO/status" '{"status":"BLOCKED","notes":"Suspeita de fraude"}'
# com token, o access token emitido antes do bloqueio ainda vale por até 15 min: o service barra a compra
# (no Basic Auth cada requisição confere a conta de novo, então o bloqueado já recebe 401)
if [ "$MODE" = oauth ]; then
    AUTH=$HUGO_AUTH check CON-18 "Token emitido antes do bloqueio não compra mais" 400 POST /me/cart/items '{"productId":1,"quantity":1}'
    expect CON-19 "Motivo: conta bloqueada" '.[0].userMessage == "Conta bloqueada pela administração"'
fi
TOKENS=()
AUTH=$HUGO_AUTH check CON-20 "Cliente bloqueado não faz login" 401 GET /me
if [ "$MODE" = oauth ]; then
    token_req "angular:$(client_secret angular)" -d grant_type=password -d username=hugo@email.com -d password=segredo123
    record CON-21 "Login de conta bloqueada" "POST /oauth/token" 400 "$CODE"
    expect CON-22 "Mensagem de conta bloqueada" '.[0].userMessage == "Conta bloqueada. Entre em contato com o atendimento"'
    token_req "angular:$(client_secret angular)" -d password=x -d grant_type=password -d username=hugo@email.com
    expect CON-23 "Senha errada não revela o bloqueio" '.[0].userMessage == "E-mail e/ou senha incorretos"'
    token_req "angular:$(client_secret angular)" -b "$TMP/jar.hugo" -d grant_type=refresh_token
    record CON-24 "Sessão aberta antes do bloqueio não renova" "POST /oauth/token grant_type=refresh_token" 400 "$CODE"
fi
check CON-25 "Administrador desbloqueia" 200 PUT "/clients/$HUGO/status" '{"status":"ACTIVE","notes":"Verificado"}'
TOKENS=()
AUTH=$HUGO_AUTH check CON-26 "Desbloqueado faz login de novo" 200 GET /me

# prazo de 30 dias e anonimização
AUTH=$HUGO_AUTH check CON-27 "Desativar de novo" 204 DELETE /me
echo "update client set deactivated_at = now(6) - interval 31 day where id = $HUGO;" | sql
TOKENS=()
AUTH=$HUGO_AUTH check CON-28 "Depois do prazo, o login é recusado" 401 GET /me
if [ "$MODE" = oauth ]; then
    token_req "angular:$(client_secret angular)" -d grant_type=password -d username=hugo@email.com -d password=segredo123
    record CON-29 "Login depois do prazo" "POST /oauth/token" 400 "$CODE"
fi

# a anonimização é da tarefa agendada: só dá para conferir com a API rodando com um cron rápido
# (ex: ACCOUNT_ANONYMIZATION_CRON="*/5 * * * * *" ./mvnw spring-boot:run)
anonymized=""
for _ in $(seq 1 12); do
    anonymized=$(echo "select count(*) from client where id = $HUGO and anonymized_at is not null;" | sql)
    [ "$anonymized" = 1 ] && break
    sleep 1
done
if [ "$anonymized" = 1 ]; then
    record CON-30 "Tarefa agendada anonimiza a conta vencida" "SELECT client.anonymized_at" "1" "$anonymized"
    check CON-31 "Cliente anonimizado (visto pelo administrador)" 200 GET "/clients/$HUGO"
    expect CON-32 "Sem nome e e-mail reais" ".name == \"Cliente removido\" and .email == \"removed-$HUGO@anonymized.invalid\" and .anonymizedAt != null"
    count=$(echo "select (select count(*) from phone where person_id = $HUGO) + (select count(*) from favorite where client_id = $HUGO)
                 + (select count(*) from cart where client_id = $HUGO) + (select count(*) from person_permission where person_id = $HUGO);" | sql)
    record CON-33 "Telefones, favoritos, carrinho e permissões apagados" "SELECT count(*)" "0" "$count"
    street=$(echo "select street from address where id = $HUGO_ADDRESS;" | sql)
    record CON-34 "Endereço usado em pedido fica sem os dados" "SELECT address.street" "Removido" "$street"
    check CON-35 "Pedidos continuam (relatórios)" 200 GET "/orders/$HUGO_PAID"
    check CON-36 "Conta anonimizada não muda de status" 400 PUT "/clients/$HUGO/status" '{"status":"ACTIVE","notes":"x"}'
else
    echo "[ PULO ] CON-30 a CON-36: suba a API com ACCOUNT_ANONYMIZATION_CRON=\"*/5 * * * * *\" para testar a anonimização"
fi

# segurança

section "Segurança"

AUTH="" check SEG-01 "Rota protegida sem login" 401 GET /clients
expect SEG-02 "Erro 401 no formato padrão" '.[0].userMessage == "É preciso fazer login para acessar este recurso"'
AUTH="admin@acemotors.com:errada" check SEG-03 "Senha errada" 401 GET /clients
AUTH="ninguem@email.com:senha12345" check SEG-04 "E-mail sem conta" 401 GET /clients
AUTH="ADMIN@AceMotors.com:senha12345" check SEG-05 "Login com o e-mail em outra caixa" 200 GET /clients
AUTH="ana@email.com:senha12345" check SEG-06 "Cliente dos dados de exemplo faz login" 200 GET /me
AUTH="" check SEG-07 "Catálogo de produtos sem login" 200 GET /products
AUTH="" check SEG-08 "Produto sem login" 200 GET /products/1
AUTH="" check SEG-09 "Avaliações do produto sem login" 200 GET /products/1/reviews
AUTH="" check SEG-10 "Categorias sem login" 200 GET /categories
AUTH="" check SEG-11 "Histórico de status do produto exige login" 401 GET /products/1/status-history
AUTH="" check SEG-12 "Escrita no catálogo exige login" 401 POST /categories '{"name":"Sem Login"}'
AUTH="" check SEG-13 "Cadastro de cliente sem login" 201 POST /auth/register '{"name":"Elisa Prado","email":"elisa@email.com","password":"segredo123"}'
hash=$(echo "select password_hash from person where email = 'elisa@email.com';" | sql)
record SEG-14 "Senha nova gravada com hash BCrypt" "SELECT password_hash" "true" "$([[ $hash == \$2a\$10\$* ]] && echo true || echo false)"
ELISA=$(val .id)
AUTH="elisa@email.com:segredo123" check SEG-15 "Cliente novo faz login com a senha cadastrada" 200 GET /me
hash=$(echo "select count(*) from person where password_hash = 'senha12345';" | sql)
record SEG-16 "Nenhuma senha em texto puro nos dados de exemplo" "SELECT count(*)" "0" "$hash"

# permissões (aulas 11 a 13)
AUTH="elisa@email.com:segredo123" check SEG-17 "Cliente novo já tem as permissões de cliente" 200 GET "/me/cart"
count=$(echo "select count(*) from person_permission pp join permission p on p.id = pp.permission_id
              where pp.person_id = $ELISA and p.profile = 'CLIENT';" | sql)
record SEG-18 "Cliente novo recebe as 6 permissões de cliente" "SELECT count(*)" "6" "$count"
AUTH=$ANA_AUTH check SEG-19 "Cliente em rota de administrador" 403 GET /clients
expect SEG-20 "Erro 403 no formato padrão" '.[0].userMessage == "Você não tem permissão para acessar este recurso"'
AUTH=$ANA_AUTH check SEG-21 "Cliente não vê relatórios" 403 GET /reports/sales/by-day
AUTH=$ANA_AUTH check SEG-22 "Cliente não cadastra produto" 403 POST /products '{"name":"Hack","price":1,"categoryIds":[1]}'
AUTH=$ANA_AUTH check SEG-23 "Cliente não muda status de pedido" 403 PUT /orders/1/status '{"status":"SHIPPED","notes":"Hack"}'
AUTH=$ANA_AUTH check SEG-24 "Cliente não lista cupons" 403 GET /coupons
AUTH=$ANA_AUTH check SEG-25 "Cliente não cria administrador" 403 POST /administrators '{"name":"Hack","email":"hack@email.com","password":"segredo123"}'
AUTH=$ADMIN_AUTH check SEG-26 "Administrador não usa carrinho" 403 GET /me/cart
AUTH=$ADMIN_AUTH check SEG-27 "Administrador não faz pedido" 403 POST /me/orders '{"addressId":1}'
AUTH=$ADMIN_AUTH check SEG-28 "Administrador não exclui a própria conta" 400 DELETE /administrators/1
expect SEG-29 "Motivo: a própria conta" '.[0].userMessage == "Você não pode excluir a sua própria conta de administrador"'
count=$(echo "select count(*) from person_permission where person_id = 1;" | sql)
record SEG-30 "Administrador dos dados de exemplo tem as 17 permissões de administrador" "SELECT count(*)" "17" "$count"

# área do cliente em /me: quem age vem do token, nunca da URL
AUTH=$ANA_AUTH check SEG-78 "Conta da cliente logada" 200 GET /me
expect SEG-79 "Dados da Ana, sem senha" '.id == 2 and .userType == "CLIENT" and .status == "ACTIVE" and (has("passwordHash") | not)'
AUTH=$ADMIN_AUTH check SEG-80 "Conta do administrador logado" 200 GET /me
expect SEG-81 "Administrador não tem status de cliente" '.id == 1 and .userType == "ADMINISTRATOR" and .status == null'
AUTH=$ADMIN_AUTH check SEG-82 "Administrador atualiza o próprio nome" 200 PUT /me '{"name":"Administrador Ace","email":"admin@acemotors.com"}'
AUTH="" check SEG-83 "Conta sem login" 401 GET /me
AUTH=$ANA_AUTH check SEG-84 "Cliente não vê pedido de outro cliente" 404 GET "/me/orders/$ORDER5"
AUTH=$ANA_AUTH check SEG-85 "Cliente não paga pedido de outro cliente" 404 POST "/me/orders/$ORDER5/payments" '{"method":"PIX"}'
AUTH=$ANA_AUTH check SEG-86 "Cliente não vê pagamento de outro cliente" 404 GET "/me/payments/$PIX5"
AUTH=$ANA_AUTH check SEG-88 "Cliente não lê os endereços pela rota do administrador" 403 GET /clients/2/addresses
AUTH=$ANA_AUTH check SEG-89 "Rota de administrador recusa antes de validar o corpo" 403 PUT /orders/1/status '{}'

# login OAuth 2 + JWT (aulas 03 a 06): só no profile oauth-security
if [ "$MODE" = oauth ]; then
    ANGULAR="angular:$(client_secret angular)"
    MOBILE="mobile:$(client_secret mobile)"
    JWT_SECRET_VALUE=$(grep '^JWT_SECRET=' .env | cut -d= -f2-)

    token_req "$ANGULAR" -d grant_type=password -d username=ana@email.com -d password=senha12345
    record SEG-31 "Login com e-mail e senha (password flow)" "POST /oauth/token" 200 "$CODE"
    expect SEG-32 "Resposta no padrão OAuth 2" '.token_type == "bearer" and .expires_in == 900 and .scope == "read write" and (.access_token | length) > 100'
    ANA_TOKEN=$(val .access_token)
    jwt_payload "$ANA_TOKEN" > "$TMP/body"
    expect SEG-33 "Token traz quem é o usuário e as permissões dele" '.sub == "ana@email.com" and .person_id == 2 and .user_type == "CLIENT" and .token_use == "access" and .iss == "ace-motors-api" and (.authorities | index("ROLE_MANAGE_CART")) != null'
    expect SEG-34 "Token não carrega a senha" '[.. | strings | select(test("senha|\\$2a\\$"))] | length == 0'
    expect SEG-35 "Token vence em 15 minutos" '.exp - .iat == 900'
    BEARER=$ANA_TOKEN check SEG-36 "Token do cliente acessa o carrinho" 200 GET /me/cart
    BEARER=$ANA_TOKEN check SEG-37 "Token do cliente em rota de administrador" 403 GET /clients

    token_req "$ANGULAR" -d grant_type=password -d username=ana@email.com -d password=errada
    record SEG-38 "Login com senha errada" "POST /oauth/token" 400 "$CODE"
    expect SEG-39 "Mensagem de login inválido" '.[0].userMessage == "E-mail e/ou senha incorretos"'
    token_req "$ANGULAR" -d grant_type=password -d username="ninguem-$RANDOM@email.com" -d password=senha12345
    record SEG-40 "Login com e-mail sem conta (mesma resposta)" "POST /oauth/token" 400 "$CODE"
    token_req "" -d grant_type=password -d username=ana@email.com -d password=senha12345
    record SEG-41 "Login sem identificar a aplicação" "POST /oauth/token" 401 "$CODE"
    token_req "angular:errado" -d grant_type=password -d username=ana@email.com -d password=senha12345
    record SEG-42 "Aplicação com segredo errado" "POST /oauth/token" 401 "$CODE"
    expect SEG-43 "Mensagem de aplicação não autorizada" '.[0].userMessage == "Aplicação não autorizada a pedir token"'
    token_req "$ANGULAR" -d grant_type=client_credentials
    record SEG-44 "Tipo de autorização não suportado" "POST /oauth/token" 400 "$CODE"
    token_req "$ANGULAR" -d grant_type=password -d username=ana@email.com
    record SEG-45 "Login sem senha" "POST /oauth/token" 400 "$CODE"
    token_req "$ANGULAR" -d username=ana@email.com -d password=senha12345
    record SEG-46 "Login sem grant_type" "POST /oauth/token" 400 "$CODE"

    now=$(date +%s)
    claims='"sub":"ana@email.com","person_id":2,"authorities":["ROLE_CLIENT","ROLE_MANAGE_CART"],"scope":"read write"'
    BEARER=$(forge_jwt "{$claims,\"iss\":\"ace-motors-api\",\"token_use\":\"access\",\"iat\":$now,\"exp\":$((now + 300))}" "$JWT_SECRET_VALUE") \
        AUTH=$ANA_AUTH check SEG-47 "Controle: token montado com o segredo certo é aceito" 200 GET /me/cart
    BEARER="abc.def.ghi" check SEG-48 "Token mal formado" 401 GET /me/cart
    BEARER=$(forge_jwt "{$claims,\"iss\":\"ace-motors-api\",\"token_use\":\"access\",\"iat\":$now,\"exp\":$((now + 300))}" "segredo-de-quem-quer-falsificar-o-token-0123456789") \
        AUTH=$ANA_AUTH check SEG-49 "Token assinado com outro segredo" 401 GET /me/cart
    BEARER=$(forge_jwt "{$claims,\"iss\":\"ace-motors-api\",\"token_use\":\"access\",\"iat\":$((now - 1000)),\"exp\":$((now - 10))}" "$JWT_SECRET_VALUE") \
        AUTH=$ANA_AUTH check SEG-50 "Token vencido" 401 GET /me/cart
    BEARER=$(forge_jwt "{$claims,\"iss\":\"ace-motors-api\",\"token_use\":\"refresh\",\"iat\":$now,\"exp\":$((now + 300))}" "$JWT_SECRET_VALUE") \
        AUTH=$ANA_AUTH check SEG-51 "Token de outro tipo (refresh) no lugar do access" 401 GET /me/cart
    BEARER=$(forge_jwt "{$claims,\"iss\":\"outra-api\",\"token_use\":\"access\",\"iat\":$now,\"exp\":$((now + 300))}" "$JWT_SECRET_VALUE") \
        AUTH=$ANA_AUTH check SEG-52 "Token de outro emissor" 401 GET /me/cart
    tampered=$(echo "$ANA_TOKEN" | cut -d. -f1).$(printf '{"sub":"admin@acemotors.com","person_id":1,"authorities":["ROLE_SEARCH_CLIENT"],"scope":"read write","iss":"ace-motors-api","token_use":"access","exp":%s}' $((now + 300)) | base64url).$(echo "$ANA_TOKEN" | cut -d. -f3)
    BEARER=$tampered check SEG-53 "Token com o conteúdo alterado (assinatura não bate)" 401 GET /clients
    CODE=$(curl -s -o "$TMP/body" -w '%{http_code}' -u "$ADMIN_AUTH" "$BASE/clients")
    record SEG-54 "Basic Auth não vale no profile de token" "GET /clients com -u" 401 "$CODE"

    # refresh token no cookie, rotação e logout (aulas 07 a 09 e 14)
    jar="$TMP/jar"
    cookie_value() { awk '$6 == "refreshToken" {print $7}' "$1"; }
    set_cookie() { grep -i '^set-cookie: refreshToken=' "$TMP/head" | tr -d '\r'; }

    sessions() { echo "select count(*) from refresh_token where person_id = 3 and revoked_at $1;" | sql; }
    before=$(sessions "is null")
    token_req "$ANGULAR" -c "$jar" -d grant_type=password -d username=bruno@email.com -d password=senha12345
    record SEG-57 "Login grava o refresh token no cookie" "POST /oauth/token" 200 "$CODE"
    cookie=$(set_cookie)
    record SEG-58 "Cookie HttpOnly, SameSite=Strict, só para /oauth, 24 h" "cabeçalho Set-Cookie" "true" \
        "$([[ $cookie == *HttpOnly* && $cookie == *SameSite=Strict* && $cookie == *"Path=/oauth;"* && $cookie == *Max-Age=86400* ]] && echo true || echo false)"
    expect SEG-59 "Refresh token fora do corpo da resposta" 'has("refresh_token") | not'
    record SEG-60 "Login registra mais uma sessão no banco" "SELECT count(*)" "$((before + 1))" "$(sessions "is null")"
    revoked_before=$(sessions "is not null")
    cp "$jar" "$TMP/jar.first"

    token_req "$ANGULAR" -b "$jar" -c "$jar" -d grant_type=refresh_token
    record SEG-61 "Renovar o access token com o cookie" "POST /oauth/token grant_type=refresh_token" 200 "$CODE"
    expect SEG-62 "Renovação devolve um access token novo" '(.access_token | length) > 100 and .expires_in == 900'
    BEARER=$(val .access_token) check SEG-63 "Access token renovado funciona" 200 GET /me/cart
    record SEG-64 "Cookie trocado a cada renovação (rotação)" "cookie antes x depois" "true" \
        "$([ "$(cookie_value "$jar")" != "$(cookie_value "$TMP/jar.first")" ] && echo true || echo false)"
    record SEG-65 "Refresh token usado fica revogado" "SELECT count(*)" "$((revoked_before + 1))" "$(sessions "is not null")"

    token_req "$ANGULAR" -b "$TMP/jar.first" -d grant_type=refresh_token
    record SEG-66 "Reusar um refresh token já trocado" "POST /oauth/token (cookie antigo)" 400 "$CODE"
    token_req "$ANGULAR" -b "$jar" -d grant_type=refresh_token
    record SEG-67 "Reuso encerra todas as sessões (o token mais novo também cai)" "POST /oauth/token (cookie novo)" 400 "$CODE"
    record SEG-68 "Cookie recusado é apagado" "cabeçalho Set-Cookie" "true" \
        "$([[ $(set_cookie) == *Max-Age=0* ]] && echo true || echo false)"

    rm -f "$jar"
    token_req "$ANGULAR" -c "$jar" -d grant_type=password -d username=bruno@email.com -d password=senha12345
    cp "$jar" "$TMP/jar.before-logout"
    CODE=$(curl -s -o "$TMP/body" -D "$TMP/head" -w '%{http_code}' -X POST -b "$jar" -c "$jar" "$BASE/oauth/revoke")
    record SEG-69 "Logout" "POST /oauth/revoke" 204 "$CODE"
    record SEG-70 "Logout apaga o cookie" "cabeçalho Set-Cookie" "true" \
        "$([[ $(set_cookie) == *Max-Age=0* ]] && echo true || echo false)"
    token_req "$ANGULAR" -b "$TMP/jar.before-logout" -d grant_type=refresh_token
    record SEG-71 "Cópia do refresh token não vale depois do logout" "POST /oauth/token" 400 "$CODE"
    CODE=$(curl -s -o "$TMP/body" -w '%{http_code}' -X POST "$BASE/oauth/revoke")
    record SEG-72 "Logout sem cookie" "POST /oauth/revoke" 204 "$CODE"

    token_req "$ANGULAR" -d grant_type=refresh_token
    record SEG-73 "Renovar sem cookie" "POST /oauth/token" 400 "$CODE"
    token_req "$ANGULAR" -b "refreshToken=abc.def.ghi" -d grant_type=refresh_token
    record SEG-74 "Renovar com cookie inválido" "POST /oauth/token" 400 "$CODE"
    token_req "$ANGULAR" -b "refreshToken=$ANA_TOKEN" -d grant_type=refresh_token
    record SEG-75 "Access token no lugar do refresh token" "POST /oauth/token" 400 "$CODE"
    rm -f "$jar"
    token_req "$ANGULAR" -c "$jar" -d grant_type=password -d username=bruno@email.com -d password=senha12345
    REFRESH=$(cookie_value "$jar")
    token_req "$MOBILE" -b "$jar" -d grant_type=refresh_token
    record SEG-76 "Refresh token de outra aplicação" "POST /oauth/token (mobile)" 400 "$CODE"
    BEARER=$REFRESH check SEG-77 "Refresh token no lugar do access token" 401 GET /me/cart

    # limite de senhas erradas (RNF-A08): conta nova a cada execução, para a trava não sobrar para a próxima
    BRUTE="forca-$RANDOM$RANDOM@email.com"
    AUTH="" req POST /auth/register "{\"name\":\"Teste Forca\",\"email\":\"$BRUTE\",\"password\":\"segredo123\"}"
    wrong=""
    for attempt in 1 2 3 4 5; do
        token_req "$ANGULAR" -d grant_type=password --data-urlencode "username=$BRUTE" -d password=errada$attempt
        wrong="$wrong$CODE "
    done
    record SEG-91 "Cinco senhas erradas seguidas" "POST /oauth/token (5x)" "400 400 400 400 400 " "$wrong"
    token_req "$ANGULAR" -d grant_type=password --data-urlencode "username=$BRUTE" -d password=segredo123
    record SEG-92 "Depois disso, nem a senha certa entra (travado)" "POST /oauth/token" 429 "$CODE"
    expect SEG-93 "Mensagem de excesso de tentativas" '.[0].userMessage | startswith("Muitas tentativas de login")'
    retry=$(grep -i '^retry-after:' "$TMP/head" | tr -d '\r' | sed 's/^[^:]*: //')
    record SEG-94 "Cabeçalho Retry-After com os segundos que faltam" "cabeçalho Retry-After" "true" \
        "$([[ $retry =~ ^[0-9]+$ && $retry -gt 0 && $retry -le 900 ]] && echo true || echo false)"
    token_req "$ANGULAR" -d grant_type=password -d username=ana@email.com -d password=senha12345
    record SEG-95 "A trava é só desse e-mail: outra conta entra normalmente" "POST /oauth/token" 200 "$CODE"

    CLIENT_ID=mobile
    AUTH=$ANA_AUTH check SEG-55 "Aplicação mobile (escopo read) consulta" 200 GET /me/cart
    AUTH=$ANA_AUTH check SEG-56 "Aplicação mobile (escopo read) não altera" 403 POST /me/cart/items '{"productId":1,"quantity":1}'
    CLIENT_ID=angular
fi

# resultado

reset_db

TOTAL=$((PASS + FAIL))
echo
echo "Resultado: $PASS de $TOTAL verificações passaram."
if [ "$FAIL" -gt 0 ]; then
    echo "Falharam: ${FAILED[*]}"
fi

if [ -n "$REPORT" ]; then
    {
        echo "# Ace Motors — Checklist de validação"
        echo
        echo "> **Escopo deste documento:** lista de verificações de todas as funcionalidades da API, com o resultado da última execução."
        echo ">"
        echo "> Este arquivo é **gerado** pelo \`scripts/checklist.sh --report\`. Não edite à mão: altere o script e rode de novo."
        echo
        echo "## Como rodar"
        echo
        echo "1. \`docker compose up -d\` (MySQL) e \`./mvnw spring-boot:run\` (API em \`localhost:8080\`)."
        echo "2. \`scripts/checklist.sh\` mostra o resultado no terminal; com \`--report <arquivo>\` também grava este documento."
        echo
        echo "O script limpa o banco no início e no fim, deixando só os dados de exemplo. Os códigos entre parênteses (ex: B2, F9) apontam para os itens de \`06-problemas-e-pendencias.md\`. A seção \"Segurança\" cobre o checkpoint 3 (login, permissões e tokens)."
        echo
        echo "## Última execução"
        echo
        echo "| Data | Commit | Verificações | Passaram | Falharam |"
        echo "|---|---|---|---|---|"
        echo "| $(date '+%Y-%m-%d %H:%M') | \`$(git rev-parse --short HEAD)\` ($(git rev-parse --abbrev-ref HEAD)) | $TOTAL | $PASS | $FAIL |"
        if [ "$FAIL" -gt 0 ]; then
            echo
            echo "**Falharam:** ${FAILED[*]}"
        fi
        echo
        echo "## Verificações"
        cat "$ROWS"
    } > "$REPORT"
    echo "Relatório gravado em $REPORT"
fi

rm -rf "$TMP"
[ "$FAIL" -eq 0 ]
