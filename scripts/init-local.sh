#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
if [ -f .env ]; then
    echo '已保留现有 .env。'
    exit 0
fi
umask 077
temp_file=$(mktemp ./.env.local.XXXXXX)
trap 'rm -f "$temp_file"' EXIT
db_password=$(openssl rand -hex 24)
dev_password=$(openssl rand -hex 16)
cat > "$temp_file" <<EOF
MALL_DB_PASSWORD=$db_password
MALL_DEV_PASSWORD=$dev_password
EOF
ln "$temp_file" .env
echo '本地凭据已写入后端仓库 .env。'
