#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

schemas=$(docker compose exec -T mysql bash -ec 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -Nse "SELECT SCHEMA_NAME FROM INFORMATION_SCHEMA.SCHEMATA WHERE SCHEMA_NAME IN (\"customer_read\",\"inventory_read\",\"order_read\",\"customer_process\",\"inventory_process\",\"order_process\",\"keycloak\") ORDER BY SCHEMA_NAME"')
expected=$(printf '%s\n' customer_process customer_read inventory_process inventory_read keycloak order_process order_read)
[[ "$schemas" == "$expected" ]] || { echo 'Schémas MySQL incomplets.' >&2; exit 1; }
printf '%s\n' "$schemas"

# Vérifier chaque compte avec son propre mot de passe, sans afficher les secrets.
docker compose exec -T mysql bash -euc '
for schema in customer_read inventory_read order_read customer_process inventory_process order_process keycloak; do
  var="${schema^^}_PASSWORD"
  MYSQL_PWD="${!var}" mysql --protocol=TCP -h127.0.0.1 -u"$schema" "$schema" -Nse "SELECT 1" >/dev/null
  other=customer_read
  [[ "$schema" != customer_read ]] || other=inventory_read
  if MYSQL_PWD="${!var}" mysql --protocol=TCP -h127.0.0.1 -u"$schema" "$other" -Nse "SELECT 1" >/dev/null 2>&1; then
    echo "Isolation SQL incorrecte : $schema accède à $other" >&2
    exit 1
  fi
done'
printf 'Comptes et isolation SQL vérifiés.\n'

curl --fail --silent --show-error --max-time 10 http://localhost:8024/actuator/health |
  python3 -c 'import json,sys; data=json.load(sys.stdin); assert data.get("status")=="UP", data; print("Axon Server : UP")'
topic=$(docker compose exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --describe --topic orders.activated.v1)
printf '%s\n' "$topic"
[[ "$topic" == *'PartitionCount: 3'* && "$topic" == *'ReplicationFactor: 1'* ]] || {
  echo 'Configuration du topic inattendue.' >&2; exit 1;
}
printf 'Infrastructure vérifiée.\n'
