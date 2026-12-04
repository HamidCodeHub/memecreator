#!/usr/bin/env bash
# Creates memecreator's database and user in the stack's PostgreSQL, next to aiproxy's. Run by the db-init service
# in docker-compose.yml on every start; does nothing when both exist (only keeps the password in step with .env).
set -euo pipefail
psql -v ON_ERROR_STOP=1 -v pw="$MEME_DB_PASSWORD" <<'SQL'
SELECT 'CREATE ROLE memecreator LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'memecreator')\gexec
ALTER ROLE memecreator WITH LOGIN PASSWORD :'pw';
SELECT 'CREATE DATABASE memecreator OWNER memecreator'
    WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'memecreator')\gexec
-- Each app reaches only its own database
REVOKE CONNECT ON DATABASE memecreator FROM PUBLIC;
REVOKE CONNECT ON DATABASE aiproxy FROM PUBLIC;
SQL
echo "memecreator database ready"
