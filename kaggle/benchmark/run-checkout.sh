#!/usr/bin/env bash
set -Eeuo pipefail

# Run only after read benchmarks have stopped and the isolated checkout DB has
# been restored from the immutable fixture snapshot.
BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
VUS="${VUS:-50}"
RUN_ID="${RUN_ID:?Set a unique RUN_ID, e.g. base-checkout-r1}"
OUT_ROOT="${OUT_ROOT:-/kaggle/working/results}"
SERVER_LOG="${SERVER_LOG:-/kaggle/working/server.log}"
DB_HOST="${DB_HOST:-127.0.0.1}"
BENCHMARK_DIR="${BENCHMARK_DIR:-kaggle/benchmark}"
SCHEMA_FILE="${SCHEMA_FILE:-src/main/resources/db/schema.sql}"
SEED_FILE="${SEED_FILE:-src/main/resources/db/seed.sql}"
GENERATED_FOODS_SQL="${GENERATED_FOODS_SQL:-}"
APP_JAR_FILE="${APP_JAR_FILE:-}"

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
if [[ -z "${DB_NAME:-}" || -z "${DB_USERNAME:-}" || -z "${DB_PASSWORD:-}" ]]; then
  echo "Set DB_NAME, DB_USERNAME and DB_PASSWORD for fixture preflight" >&2
  exit 2
fi

MYSQL_PWD="$DB_PASSWORD" mysql --protocol=TCP -h "$DB_HOST" -u "$DB_USERNAME" "$DB_NAME" -N -e \
  "SELECT CONCAT('customers=', (SELECT COUNT(*) FROM users WHERE email LIKE 'bench_checkout_%@byteme.example'), ';carts=', (SELECT COUNT(*) FROM carts WHERE user_id BETWEEN 900001 AND 900050), ';items=', (SELECT COUNT(*) FROM cart_items WHERE cart_id BETWEEN 900001 AND 900050 AND food_id=1 AND quantity=1), ';stock=', (SELECT stock_quantity FROM foods WHERE id=1));" \
  | tee "$OUT/fixture-preflight.txt"
grep -Fx 'customers=50;carts=50;items=50;stock=10' "$OUT/fixture-preflight.txt" >/dev/null || {
  echo "Fixture preflight failed. Restore/prepare the dedicated benchmark DB before running." >&2
  exit 1
}

{
  date -u '+started_utc=%Y-%m-%dT%H:%M:%SZ'
  echo "run_id=$RUN_ID"
  echo "workload=single_checkout_iteration_per_customer"
  echo "vus=$VUS"
  echo "application_commit=${APP_COMMIT:-not-recorded}"
  echo "kaggle_dataset_dir=${KAGGLE_DATASET_DIR:-not-recorded}"
  echo "jvm_flags=${JVM_FLAGS:-not-recorded}"
  echo "hikari_maximum_pool_size=${HIKARI_MAXIMUM_POOL_SIZE:-not-recorded}"
  echo "tomcat_max_threads=${TOMCAT_MAX_THREADS:-not-recorded}"
  uname -a 2>&1
  git rev-parse HEAD 2>&1 | sed 's/^/commit=/' || true
  java -version 2>&1 | sed 's/^/java=/' || true
  k6 version 2>&1 | sed 's/^/k6=/'
  mysql --version 2>&1 | sed 's/^/mysql_client=/' || true
  MYSQL_PWD="$DB_PASSWORD" mysql --protocol=TCP -h "$DB_HOST" -u "$DB_USERNAME" "$DB_NAME" -N -e "SELECT CONCAT('mysql_server=', VERSION(), ',server_charset=', @@global.character_set_server, ',server_collation=', @@global.collation_server, ',database_charset=', @@character_set_database, ',database_collation=', @@collation_database, ',transaction_isolation=', @@transaction_isolation, ',session_timezone=', @@session.time_zone); SELECT CONCAT('non_innodb_tables=', COUNT(*)) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' AND engine <> 'InnoDB';" 2>&1 || true
  lscpu 2>&1
  free -h 2>&1
  sha256sum "$SCHEMA_FILE" "$SEED_FILE" "$BENCHMARK_DIR/benchmark.yaml" "$BENCHMARK_DIR/checkout.js" "$BENCHMARK_DIR/run-checkout.sh" "$BENCHMARK_DIR/checkout-fixture.sql" "$BENCHMARK_DIR/checkout-audit.sql" 2>&1 || true
  if [[ -n "$GENERATED_FOODS_SQL" ]]; then sha256sum "$GENERATED_FOODS_SQL" 2>&1 || true; fi
  if [[ -n "$APP_JAR_FILE" ]]; then sha256sum "$APP_JAR_FILE" 2>&1 || true; fi
} > "$OUT/environment.txt"

curl --fail --silent --show-error "$BASE_URL/actuator/health" -o "$OUT/health-before.json"
monitor_pids=()
stop_monitors() {
  for pid in "${monitor_pids[@]:-}"; do kill "$pid" 2>/dev/null || true; done
  for pid in "${monitor_pids[@]:-}"; do wait "$pid" 2>/dev/null || true; done
  if [[ -f "$SERVER_LOG" ]]; then cp "$SERVER_LOG" "$OUT/server.log"; fi
}
trap stop_monitors EXIT

pidstat -h -u -r -C java 1 > "$OUT/java-pidstat.txt" & monitor_pids+=("$!")
pidstat -h -u -r -C mysqld 1 > "$OUT/mysql-pidstat.txt" & monitor_pids+=("$!")
pidstat -h -u -r -C k6 1 > "$OUT/k6-pidstat.txt" & monitor_pids+=("$!")
mpstat 1 > "$OUT/host-mpstat.txt" & monitor_pids+=("$!")
vmstat -w 1 > "$OUT/host-vmstat.txt" & monitor_pids+=("$!")
sleep 2

CHECKOUT_USERS_FILE="${CHECKOUT_USERS_FILE:-/kaggle/working/checkout-customers.json}" \
  VUS="$VUS" BASE_URL="$BASE_URL" \
  k6 run --quiet --no-color \
  --out csv="$OUT/checkout.csv" --summary-export "$OUT/summary.json" \
  "$BENCHMARK_DIR/checkout.js" 2>&1 | tee "$OUT/checkout.log"

stop_monitors
trap - EXIT
date -u '+finished_utc=%Y-%m-%dT%H:%M:%SZ' >> "$OUT/environment.txt"
echo "Saved checkout artifacts to $OUT"
