#!/usr/bin/env bash
set -euo pipefail

for dir in /sql/login /sql/game; do
  if [ -d "$dir" ]; then
    for file in "$dir"/*.sql; do
      [ -e "$file" ] || continue
      echo "Importing $file..."
      mariadb -u root -p"$MARIADB_ROOT_PASSWORD" "$MARIADB_DATABASE" < "$file"
    done
  fi
done
