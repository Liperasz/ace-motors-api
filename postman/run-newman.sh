#!/bin/sh
# Roda a coleção do Postman pela linha de comando (Newman), dentro de um container:
# não é preciso instalar Node nem o Newman. A API precisa estar rodando.
#
# Uso: postman/run-newman.sh [opções extras do newman]
#   BASE_URL=http://localhost:8080 (padrão) muda o endereço da API.
#   Ex.: postman/run-newman.sh --folder "06 - Pedidos e pagamentos (cliente)"
#   (uma pasta sozinha só funciona se as variáveis que ela usa já existirem).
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

# --network host: o container enxerga a API em localhost:8080 (Linux)
exec docker run --rm --network host \
    -v "$ROOT/postman:/etc/newman:ro" \
    postman/newman:6-alpine run ace-motors-api.postman_collection.json \
    --environment ace-motors-api.postman_environment.json \
    --env-var "baseUrl=$BASE_URL" \
    --env-var "angularSecret=$ANGULAR_SECRET" \
    --env-var "mobileSecret=$MOBILE_SECRET" \
    --working-dir /etc/newman \
    "$@"
