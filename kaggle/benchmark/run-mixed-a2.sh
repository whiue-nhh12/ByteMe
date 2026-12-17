#!/usr/bin/env bash
set -Eeuo pipefail

# Mixed 500 VU Phase 1 replay benchmark (A2). Run sequentially per milestone/run.
BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
MILESTONE="${MILESTONE:?Set MILESTONE=base or final}"
RUN_ID="${RUN_ID:?Set a unique RUN_ID, e.g. base-a2-r1 or final-a2-r1}"
OUT_ROOT="${OUT_ROOT:-/kaggle/working/results/mixed-a2}"
SERVER_LOG="${SERVER_LOG:-/kaggle/working/server.log}"
BENCHMARK_DIR="${BENCHMARK_DIR:-kaggle/benchmark}"
SCHEMA_FILE="${SCHEMA_FILE:-src/main/resources/db/schema.sql}"
SEED_FILE="${SEED_FILE:-src/main/resources/db/seed.sql}"
APP_JAR_FILE="${APP_JAR_FILE:-}"
SEARCH_QUERY="${SEARCH_QUERY:-Phở}"
THINK_TIME="${THINK_TIME:-0.1}"
RESET_DB="${RESET_DB:-true}"
COOLDOWN_SECONDS="${COOLDOWN_SECONDS:-30}"

case "$MILESTONE" in
  base|final) ;;
  *) echo "MILESTONE must be base or final" >&2; exit 2 ;;
esac
if [[ ! "$RUN_ID" =~ ^[A-Za-z0-9._-]+$ ]]; then
  echo "RUN_ID may contain only letters, digits, dot, underscore and dash" >&2
  exit 2
fi

OUT="$OUT_ROOT/$RUN_ID"
mkdir -p "$OUT"
if [[ -n "$(find "$OUT" -mindepth 1 -maxdepth 1 -print -quit)" ]]; then
  echo "Refusing to overwrite non-empty output directory: $OUT" >&2
  exit 2
fi

if [[ "$RESET_DB" == "true" ]]; then
  if [[ -z "${DB_NAME:-}" || -z "${DB_USERNAME:-}" || -z "${DB_PASSWORD:-}" ]]; then
    echo "RESET_DB=true requires DB_NAME, DB_USERNAME, and DB_PASSWORD" >&2
    exit 2
  fi
  MYSQL_PWD="$DB_PASSWORD" mysql --protocol=TCP -h "${DB_HOST:-127.0.0.1}" -u "$DB_USERNAME" "$DB_NAME" -e \
    "SET FOREIGN_KEY_CHECKS=0; DROP TABLE IF EXISTS checkout_idempotency, order_items, orders, cart_items, carts, foods, categories, users; SET FOREIGN_KEY_CHECKS=1;"
  MYSQL_PWD="$DB_PASSWORD" mysql --protocol=TCP -h "${DB_HOST:-127.0.0.1}" -u "$DB_USERNAME" "$DB_NAME" < "$SCHEMA_FILE"
  MYSQL_PWD="$DB_PASSWORD" mysql --protocol=TCP -h "${DB_HOST:-127.0.0.1}" -u "$DB_USERNAME" "$DB_NAME" < "$SEED_FILE"
fi

{
  date -u '+started_utc=%Y-%m-%dT%H:%M:%SZ'
  echo "milestone=$MILESTONE"
  echo "run_id=$RUN_ID"
  echo "base_url=$BASE_URL"
  echo "search_query=$SEARCH_QUERY"
  echo "think_time_seconds=$THINK_TIME"
  echo "reset_db=$RESET_DB"
  echo "cooldown_seconds=$COOLDOWN_SECONDS"
  echo "application_commit=${APP_COMMIT:-not-recorded}"
  echo "jvm_flags=${JVM_FLAGS:-not-recorded}"
  echo "hikari_maximum_pool_size=${SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE:-not-recorded}"
  echo "tomcat_max_threads=${SERVER_TOMCAT_THREADS_MAX:-not-recorded}"
  echo "auth_login_ip_limit=${AUTH_LOGIN_IP_LIMIT:-not-recorded}"
  echo "auth_login_email_limit=${AUTH_LOGIN_EMAIL_LIMIT:-not-recorded}"
  echo "app_cache_enabled=${APP_CACHE_ENABLED:-default(true)}"
  echo "checkout_concurrency_control=${BYTEME_CHECKOUT_CONCURRENCY_CONTROL:-default(true)}"
  echo "auth_bulkhead_enabled=${BYTEME_AUTH_BULKHEAD_ENABLED:-default(true)}"
  echo "transient_retry_enabled=${BYTEME_TRANSIENT_RETRY_ENABLED:-default(true)}"
  uname -a 2>&1
  git rev-parse HEAD 2>&1 | sed 's/^/repo_head=/' || true
  java -version 2>&1 | sed 's/^/java=/' || true
  k6 version 2>&1 | sed 's/^/k6=/'
  mysql --version 2>&1 | sed 's/^/mysql_client=/' || true
  lscpu 2>&1
  free -h 2>&1
  sha256sum "$SCHEMA_FILE" "$SEED_FILE" "$BENCHMARK_DIR/phase1_mixed.js" "$BENCHMARK_DIR/run-mixed-a2.sh" 2>&1 || true
  if [[ -n "$APP_JAR_FILE" ]]; then sha256sum "$APP_JAR_FILE" 2>&1 || true; fi
  if [[ -n "${DB_NAME:-}" && -n "${DB_USERNAME:-}" && -n "${DB_PASSWORD:-}" ]]; then
    MYSQL_PWD="$DB_PASSWORD" mysql --protocol=TCP -h "${DB_HOST:-127.0.0.1}" \
      -u "$DB_USERNAME" "$DB_NAME" -N -e \
      "SELECT CONCAT('mysql_server=', VERSION()); SELECT CONCAT('food_rows=', COUNT(*), ',active_food_rows=', SUM(status='ACTIVE')) FROM foods; SELECT CONCAT('user_rows=', COUNT(*)) FROM users;" 2>&1 || true
  fi
} > "$OUT/environment.txt"

if ! curl --fail --silent --show-error "$BASE_URL/actuator/health" -o "$OUT/health-before.json"; then
  echo "Backend health check failed; see $OUT/health-before.json" >&2
  exit 1
fi

monitor_pids=()
stop_monitors() {
  for pid in "${monitor_pids[@]:-}"; do
    kill "$pid" 2>/dev/null || true
  done
  for pid in "${monitor_pids[@]:-}"; do
    wait "$pid" 2>/dev/null || true
  done
  if [[ -f "$SERVER_LOG" ]]; then cp "$SERVER_LOG" "$OUT/server.log"; fi
}
trap stop_monitors EXIT

pidstat -h -u -r -C java 1 > "$OUT/java-pidstat.txt" & monitor_pids+=("$!")
pidstat -h -u -r -C mysqld 1 > "$OUT/mysql-pidstat.txt" & monitor_pids+=("$!")
pidstat -h -u -r -C k6 1 > "$OUT/k6-pidstat.txt" & monitor_pids+=("$!")
mpstat 1 > "$OUT/host-mpstat.txt" & monitor_pids+=("$!")
vmstat -w 1 > "$OUT/host-vmstat.txt" & monitor_pids+=("$!")
sleep 2

BASE_URL="$BASE_URL" SEARCH_QUERY="$SEARCH_QUERY" THINK_TIME="$THINK_TIME" \
  k6 run --quiet --no-color \
  --out csv="$OUT/k6.csv" --summary-export="$OUT/summary.json" \
  "$BENCHMARK_DIR/phase1_mixed.js" 2>&1 | tee "$OUT/k6.log"

stop_monitors
trap - EXIT
curl --silent --show-error "$BASE_URL/actuator/health" -o "$OUT/health-after.json" || true
date -u '+finished_utc=%Y-%m-%dT%H:%M:%SZ' >> "$OUT/environment.txt"
if (( COOLDOWN_SECONDS > 0 )); then sleep "$COOLDOWN_SECONDS"; fi
echo "Saved A2 benchmark artifacts to $OUT"
