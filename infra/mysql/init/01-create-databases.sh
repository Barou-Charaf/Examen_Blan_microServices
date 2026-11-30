#!/bin/bash
# Sous-shell : ne pas modifier les options de l’entrypoint si ce fichier est sourcé.
(
set -euo pipefail
# Exécuté uniquement sur un volume MySQL vide. Ne jamais journaliser les secrets.

password="${CUSTOMER_READ_PASSWORD:?Missing CUSTOMER_READ_PASSWORD}"
[[ "$password" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "Invalid password format for customer_read" >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS customer_read CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'customer_read'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON customer_read.* TO 'customer_read'@'%';
SQL

password="${INVENTORY_READ_PASSWORD:?Missing INVENTORY_READ_PASSWORD}"
[[ "$password" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "Invalid password format for inventory_read" >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS inventory_read CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'inventory_read'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON inventory_read.* TO 'inventory_read'@'%';
SQL

password="${ORDER_READ_PASSWORD:?Missing ORDER_READ_PASSWORD}"
[[ "$password" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "Invalid password format for order_read" >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS order_read CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'order_read'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON order_read.* TO 'order_read'@'%';
SQL

password="${CUSTOMER_PROCESS_PASSWORD:?Missing CUSTOMER_PROCESS_PASSWORD}"
[[ "$password" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "Invalid password format for customer_process" >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS customer_process CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'customer_process'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON customer_process.* TO 'customer_process'@'%';
SQL

password="${INVENTORY_PROCESS_PASSWORD:?Missing INVENTORY_PROCESS_PASSWORD}"
[[ "$password" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "Invalid password format for inventory_process" >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS inventory_process CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'inventory_process'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON inventory_process.* TO 'inventory_process'@'%';
SQL

password="${ORDER_PROCESS_PASSWORD:?Missing ORDER_PROCESS_PASSWORD}"
[[ "$password" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "Invalid password format for order_process" >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS order_process CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'order_process'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON order_process.* TO 'order_process'@'%';
SQL

password="${KEYCLOAK_PASSWORD:?Missing KEYCLOAK_PASSWORD}"
[[ "$password" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "Invalid password format for keycloak" >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS keycloak CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'keycloak'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON keycloak.* TO 'keycloak'@'%';
SQL
)
