#!/bin/sh
# Roda a coleção do Postman pela linha de comando (Newman), dentro de um container:
# não é preciso instalar Node nem o Newman. A API precisa estar rodando.
#
# Uso: postman/run-newman.sh [opções extras do newman]
#   BASE_URL=http://localhost:8080 (padrão) muda o endereço da API.
#   Ex.: postman/run-newman.sh --folder "06 - Pedidos e pagamentos (cliente)"
#   (uma pasta sozinha só funciona se as variáveis que ela usa já existirem).
#   postman/run-newman.sh --accounts só cria as duas contas de login e mostra os valores (para o app do Postman).
set -eu

ROOT=$(cd "$(dirname "$0")/.." && pwd)
ENV_FILE="$ROOT/.env"
BASE_URL=${BASE_URL:-http://localhost:8080}

# Lê um valor do .env sem exibi-lo
read_env() {
    [ -f "$ENV_FILE" ] && sed -n "s/^$1=//p" "$ENV_FILE" | tail -n 1
}

ANGULAR_SECRET=${OAUTH_ANGULAR_SECRET:-$(read_env OAUTH_ANGULAR_SECRET)}
MOBILE_SECRET=${OAUTH_MOBILE_SECRET:-$(read_env OAUTH_MOBILE_SECRET)}

if [ -z "$ANGULAR_SECRET" ] || [ -z "$MOBILE_SECRET" ]; then
    echo "OAUTH_ANGULAR_SECRET e OAUTH_MOBILE_SECRET precisam estar no .env (ou no ambiente)." >&2
    exit 1
fi

# Duas contas de login, criadas no banco antes da coleção: já confirmadas (o código do e-mail não chega ao Newman),
# com o mesmo hash de senha do administrador de exemplo (senha12345, a senha que a coleção usa).
# E-mails únicos por execução, então dá para rodar de novo sem limpar o banco.
RUN_ID=$(date +%s)$$
LOGIN1_EMAIL="login1.$RUN_ID@teste.com"
LOGIN2_EMAIL="login2.$RUN_ID@teste.com"
ACCOUNTS=$(docker compose -f "$ROOT/docker-compose.yml" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -N -B -u"$MYSQL_USER" "$MYSQL_DATABASE"' <<SQL
INSERT INTO person (name, email, password_hash, created_at, updated_at, email_confirmed_at)
SELECT 'Login 1 (Newman)', '$LOGIN1_EMAIL', password_hash, NOW(6), NOW(6), NOW(6)
FROM person WHERE email = 'admin@acemotors.com';
INSERT INTO person (name, email, password_hash, created_at, updated_at, email_confirmed_at)
SELECT 'Login 2 (Newman)', '$LOGIN2_EMAIL', password_hash, NOW(6), NOW(6), NOW(6)
FROM person WHERE email = 'admin@acemotors.com';
INSERT INTO client (id, status) SELECT id, 'ACTIVE' FROM person WHERE email IN ('$LOGIN1_EMAIL', '$LOGIN2_EMAIL');
INSERT INTO person_permission (person_id, permission_id)
SELECT p.id, perm.id FROM person p JOIN permission perm ON perm.profile = 'CLIENT'
WHERE p.email IN ('$LOGIN1_EMAIL', '$LOGIN2_EMAIL');
SELECT email, id FROM person WHERE email IN ('$LOGIN1_EMAIL', '$LOGIN2_EMAIL');
SQL
)
LOGIN1_ID=$(printf '%s\n' "$ACCOUNTS" | awk -v e="$LOGIN1_EMAIL" '$1 == e { print $2 }')
LOGIN2_ID=$(printf '%s\n' "$ACCOUNTS" | awk -v e="$LOGIN2_EMAIL" '$1 == e { print $2 }')
if [ -z "$LOGIN1_ID" ] || [ -z "$LOGIN2_ID" ]; then
    echo "Não foi possível criar as contas de login no banco (o MySQL do compose está rodando?)." >&2
    exit 1
fi

if [ "${1:-}" = "--accounts" ]; then
    printf 'loginEmail=%s\nloginId=%s\nlogin2Email=%s\nlogin2Id=%s\n' \
        "$LOGIN1_EMAIL" "$LOGIN1_ID" "$LOGIN2_EMAIL" "$LOGIN2_ID"
    exit 0
fi

# --network host: o container enxerga a API em localhost:8080 (Linux)
exec docker run --rm --network host \
    -v "$ROOT/postman:/etc/newman:ro" \
    postman/newman:6-alpine run ace-motors-api.postman_collection.json \
    --environment ace-motors-api.postman_environment.json \
    --env-var "baseUrl=$BASE_URL" \
    --env-var "angularSecret=$ANGULAR_SECRET" \
    --env-var "mobileSecret=$MOBILE_SECRET" \
    --env-var "loginEmail=$LOGIN1_EMAIL" --env-var "loginId=$LOGIN1_ID" \
    --env-var "login2Email=$LOGIN2_EMAIL" --env-var "login2Id=$LOGIN2_ID" \
    --working-dir /etc/newman \
    "$@"
