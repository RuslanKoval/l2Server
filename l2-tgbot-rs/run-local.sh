#!/usr/bin/env zsh
set -euo pipefail

cd "$(dirname "$0")"

if [[ ! -f .env ]]; then
  echo "Помилка: файл .env не знайдено у $(pwd)" >&2
  exit 1
fi

set -a
source .env
set +a

if [[ -z "${TG_BOT_TOKEN:-}" ]]; then
  echo "Заповніть TG_BOT_TOKEN (від @BotFather) у $(pwd)/.env" >&2
  exit 1
fi

if [[ "${TG_PUBLIC_MODE:-1}" == "0" && -z "${TG_ADMIN_IDS:-${TG_ALLOWED_IDS:-}}" ]]; then
  echo "Для TG_PUBLIC_MODE=0 заповніть TG_ADMIN_IDS або TG_ALLOWED_IDS у $(pwd)/.env" >&2
  exit 1
fi

if [[ ! -x ./target/release/l2-tgbot-rs ]]; then
  cargo build --release
fi

exec ./target/release/l2-tgbot-rs
