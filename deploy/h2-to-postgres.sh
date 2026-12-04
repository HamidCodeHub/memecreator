#!/usr/bin/env bash
# One-off, on the server: moves memecreator from its H2 file (/data/memecreator/db) to PostgreSQL.
#   cd /srv/memesforlaughs/memecreator/deploy && bash h2-to-postgres.sh
# Needs MEME_DB_PASSWORD in deploy/.env. Stops memecreator, creates its database (db-init), copies every row with
# MigrateH2ToPostgres.java, then starts the whole stack. The H2 file stays where it is as a backup.
set -euo pipefail
cd "$(dirname "$0")"
compose() { docker compose --env-file .env --env-file aiproxy.env "$@"; }

H2_FILE=/data/memecreator/db/memecreator.mv.db
WORK=$(mktemp -d)
trap 'sudo rm -rf "$WORK"' EXIT

[ -f "$H2_FILE" ] || { echo "No H2 database at $H2_FILE"; exit 1; }
grep -q '^MEME_DB_PASSWORD=.' .env || { echo "Set MEME_DB_PASSWORD in deploy/.env first"; exit 1; }

echo "== Build the new memecreator image"
compose build memecreator
echo "== Stop memecreator (the site shows an error until the end)"
compose stop memecreator
echo "== Create the memecreator database"
compose up -d postgres
compose run --rm db-init

echo "== Copy the data"
sudo cp "$H2_FILE" "$WORK/memecreator.mv.db"
sudo chmod 644 "$WORK/memecreator.mv.db"
id=$(docker create memesforlaughs-memecreator)
docker cp "$id:/app/app.jar" "$WORK/app.jar"
docker rm "$id" >/dev/null
MEME_DB_PASSWORD=$(grep "^MEME_DB_PASSWORD=" .env | cut -d= -f2-)
export MEME_DB_PASSWORD
docker run --rm --network memesforlaughs_default -e MEME_DB_PASSWORD \
  -v "$WORK:/work" -v "$PWD/h2-to-postgres:/tool:ro" maven:3.9-eclipse-temurin-17 bash -c '
    set -e; mkdir /tmp/app && cd /tmp/app && jar xf /work/app.jar
    java -cp "BOOT-INF/classes:BOOT-INF/lib/*" /tool/MigrateH2ToPostgres.java \
      jdbc:h2:file:/work/memecreator jdbc:postgresql://postgres:5432/memecreator memecreator'

echo "== Start everything on PostgreSQL"
compose up -d --build --remove-orphans
echo "H2 TO POSTGRES DONE (old H2 file kept: $H2_FILE)"
