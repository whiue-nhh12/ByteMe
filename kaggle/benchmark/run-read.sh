#!/usr/bin/env bash
set -Eeuo pipefail

# One isolated read benchmark. Run sequentially once per endpoint/run ID.
BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
ENDPOINT="${ENDPOINT:?Set ENDPOINT=foods or food_detail}"
FOOD_ID="${FOOD_ID:-1}"
CATEGORY_ID="${CATEGORY_ID:-1}"
VUS="${VUS:-50}"
THINK_TIME="${THINK_TIME:-0.1}"
WARMUP="${WARMUP:-2m}"
WARMUP_MODE="${WARMUP_MODE:-requests}"
DURATION="${DURATION:-5m}"
COOLDOWN_SECONDS="${COOLDOWN_SECONDS:-120}"
RUN_ID="${RUN_ID:?Set a unique RUN_ID, e.g. base-foods-r1}"
OUT_ROOT="${OUT_ROOT:-/kaggle/working/results}"
SERVER_LOG="${SERVER_LOG:-/kaggle/working/server.log}"
BENCHMARK_DIR="${BENCHMARK_DIR:-kaggle/benchmark}"
SCHEMA_FILE="${SCHEMA_FILE:-src/main/resources/db/schema.sql}"
SEED_FILE="${SEED_FILE:-src/main/resources/db/seed.sql}"
GENERATED_FOODS_SQL="${GENERATED_FOODS_SQL:-}"
APP_JAR_FILE="${APP_JAR_FILE:-}"

case "$ENDPOINT" in
  foods|food_detail) ;;
  *) echo "ENDPOINT must be foods or food_detail" >&2; exit 2 ;;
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

{
  date -u '+started_utc=%Y-%m-%dT%H:%M:%SZ'
  echo "run_id=$RUN_ID"
  echo "endpoint=$ENDPOINT"
  echo "category_id=$CATEGORY_ID"
  echo "base_url=$BASE_URL"
  echo "vus=$VUS"
  echo "think_time_seconds=$THINK_TIME"
  echo "warmup=$WARMUP"
  echo "warmup_mode=$WARMUP_MODE"
  echo "measurement=$DURATION"
  echo "cooldown_seconds=$COOLDOWN_SECONDS"
  echo "application_commit=${APP_COMMIT:-not-recorded}"
  echo "kaggle_dataset_dir=${KAGGLE_DATASET_DIR:-not-recorded}"
  echo "jvm_flags=${JVM_FLAGS:-not-recorded}"
  echo "hikari_maximum_pool_size=${HIKARI_MAXIMUM_POOL_SIZE:-not-recorded}"
  echo "tomcat_max_threads=${TOMCAT_MAX_THREADS:-not-recorded}"
  uname -a 2>&1
  git rev-parse HEAD 2>&1 | sed 's/^/commit=/' || true
  git status --short 2>&1 | sed 's/^/git_status=/' || true
  java -version 2>&1 | sed 's/^/java=/' || true
  k6 version 2>&1 | sed 's/^/k6=/'
  mysql --version 2>&1 | sed 's/^/mysql_client=/' || true
  lscpu 2>&1
  free -h 2>&1
  sha256sum "$SCHEMA_FILE" "$SEED_FILE" 2>&1 || true
  if [[ -n "$GENERATED_FOODS_SQL" ]]; then sha256sum "$GENERATED_FOODS_SQL" 2>&1 || true; fi
  if [[ -n "$APP_JAR_FILE" ]]; then sha256sum "$APP_JAR_FILE" 2>&1 || true; fi
  sha256sum "$BENCHMARK_DIR/benchmark.yaml" "$BENCHMARK_DIR/foods_read.js" "$BENCHMARK_DIR/make-benchmark-foods.py" "$BENCHMARK_DIR/validate-foods.py" "$BENCHMARK_DIR/explain-foods.sql" "$BENCHMARK_DIR/explain-orders.sql" "$BENCHMARK_DIR/run-read.sh" 2>&1 || true
  if [[ -n "${DB_NAME:-}" && -n "${DB_USERNAME:-}" && -n "${DB_PASSWORD:-}" ]]; then
    MYSQL_PWD="$DB_PASSWORD" mysql --protocol=TCP -h "${DB_HOST:-127.0.0.1}" \
      -u "$DB_USERNAME" "$DB_NAME" -N -e \
      "SELECT CONCAT('mysql_server=', VERSION(), ',server_charset=', @@global.character_set_server, ',server_collation=', @@global.collation_server, ',database_charset=', @@character_set_database, ',database_collation=', @@collation_database, ',transaction_isolation=', @@transaction_isolation, ',session_timezone=', @@session.time_zone); SELECT CONCAT('non_innodb_tables=', COUNT(*)) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' AND engine <> 'InnoDB'; SELECT CONCAT('food_rows=', COUNT(*), ',active_food_rows=', SUM(status='ACTIVE')) FROM foods; SHOW INDEX FROM foods; SHOW TABLE STATUS LIKE 'foods';" 2>&1 || true
  fi
} > "$OUT/environment.txt"

if ! curl --fail --silent --show-error "$BASE_URL/actuator/health" -o "$OUT/health-before.json"; then
  echo "Backend health check failed; see $OUT/health-before.json" >&2
  exit 1
fi

# Warm-up is excluded from raw measurement metrics. For cache-cold runs, use
# WARMUP_MODE=idle so no menu request fills the application cache before measurement.
case "$WARMUP_MODE" in
  requests)
    ENDPOINT="$ENDPOINT" FOOD_ID="$FOOD_ID" CATEGORY_ID="$CATEGORY_ID" THINK_TIME="$THINK_TIME" \
      k6 run --quiet --no-color --vus "$VUS" --duration "$WARMUP" \
      "$BENCHMARK_DIR/foods_read.js" > "$OUT/warmup.log" 2>&1
    ;;
  idle)
    echo "Idle warm-up only: no endpoint requests for $WARMUP" > "$OUT/warmup.log"
    sleep "$WARMUP"
    ;;
  *) echo "WARMUP_MODE must be requests or idle" >&2; exit 2 ;;
esac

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

ENDPOINT="$ENDPOINT" FOOD_ID="$FOOD_ID" CATEGORY_ID="$CATEGORY_ID" THINK_TIME="$THINK_TIME" \
  k6 run --quiet --no-color --vus "$VUS" --duration "$DURATION" \
  --out csv="$OUT/k6.csv" --summary-export "$OUT/summary.json" \
  "$BENCHMARK_DIR/foods_read.js" 2>&1 | tee "$OUT/k6.log"

stop_monitors
trap - EXIT
date -u '+finished_utc=%Y-%m-%dT%H:%M:%SZ' >> "$OUT/environment.txt"
if (( COOLDOWN_SECONDS > 0 )); then sleep "$COOLDOWN_SECONDS"; fi
echo "Saved benchmark artifacts to $OUT"
