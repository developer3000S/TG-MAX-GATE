#!/usr/bin/env bash
set -euo pipefail
[[ -f .env ]] && set -a && source .env && set +a || true

# Скрипт сборки APK (debug и release) для TG-MAX Шлюз.
# Использование:
#   ./build.sh           — собрать debug и release
#   ./build.sh debug     — собрать только debug
#   ./build.sh release   — собрать только release

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

MODE="${1:-all}"
case "$MODE" in
  all|debug|release) ;;
  -h|--help)
    echo "Использование: ./build.sh [all|debug|release]"
    exit 0
    ;;
  *)
    echo "Ошибка: неизвестный режим '$MODE'. Используйте: all, debug или release." >&2
    exit 1
    ;;
esac

if [[ ! -x "./gradlew" ]]; then
  if [[ -f "./gradlew" ]]; then
    chmod +x ./gradlew
  else
    echo "Ошибка: ./gradlew не найден в $ROOT_DIR" >&2
    exit 1
  fi
fi

DEBUG_APK="app/build/outputs/apk/debug/app-debug.apk"
RELEASE_APK="app/build/outputs/apk/release/app-release.apk"

build_debug() {
  echo "==> Сборка Debug APK..."
  if [[ ! -f "./debug.keystore" ]]; then
    echo "Предупреждение: ./debug.keystore не найден. Убедитесь, что файл ключа присутствует перед сборкой debugConfig." >&2
  fi
  ./gradlew :app:assembleDebug
  if [[ -f "$DEBUG_APK" ]]; then
    echo "OK: Debug APK готов -> $DEBUG_APK"
    cp "$DEBUG_APK" "TG-MAX-GATE-debug.apk"
    echo "  -> TG-MAX-GATE-debug.apk"
  else
    echo "Ошибка: файл $DEBUG_APK не создан." >&2
    exit 1
  fi
}

build_release() {
  echo "==> Сборка Release APK..."
  local ks_path="${KEYSTORE_PATH:-${ROOT_DIR}/my-upload-key.jks}"

  if [[ ! -f "$ks_path" ]]; then
    echo "Ошибка: keystore для release не найден: $ks_path" >&2
    echo "Задайте KEYSTORE_PATH, STORE_PASSWORD и KEY_PASSWORD перед сборкой release." >&2
    return 1
  fi

  if [[ -z "${STORE_PASSWORD:-}" || -z "${KEY_PASSWORD:-}" ]]; then
    echo "Ошибка: не заданы переменные окружения STORE_PASSWORD и/или KEY_PASSWORD." >&2
    echo "Пример:" >&2
    echo "  export KEYSTORE_PATH=\"$ks_path\"" >&2
    echo "  export STORE_PASSWORD=\"...\"" >&2
    echo "  export KEY_PASSWORD=\"...\"" >&2
    return 1
  fi

  ./gradlew :app:assembleRelease
  if [[ -f "$RELEASE_APK" ]]; then
    echo "OK: Release APK готов -> $RELEASE_APK"
    cp "$RELEASE_APK" "TG-MAX-GATE-release.apk"
    echo "  -> TG-MAX-GATE-release.apk"
  else
    echo "Ошибка: файл $RELEASE_APK не создан." >&2
    return 1
  fi
}

RELEASE_FAILED=0

if [[ "$MODE" == "all" || "$MODE" == "debug" ]]; then
  build_debug
fi

if [[ "$MODE" == "all" || "$MODE" == "release" ]]; then
  if ! build_release; then
    RELEASE_FAILED=1
  fi
fi

echo ""
echo "==> Итог:"
[[ -f "$DEBUG_APK" ]] && echo "  Debug:   $DEBUG_APK ($(du -h "$DEBUG_APK" | cut -f1))"
[[ -f "$RELEASE_APK" ]] && echo "  Release: $RELEASE_APK ($(du -h "$RELEASE_APK" | cut -f1))"

if [[ "$RELEASE_FAILED" -ne 0 ]]; then
  echo "  Release: пропущен/ошибка (см. сообщение выше про keystore и пароли)." >&2
  exit 1
fi
