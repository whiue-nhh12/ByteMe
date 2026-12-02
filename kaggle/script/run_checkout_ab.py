#!/usr/bin/env python3
"""Benchmark A/B checkout đồng thời cho ByteMe (Pha 2, Thành viên 2).

Lượt A: BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false (hành vi Pha 1: đọc-rồi-ghi kho, không khóa giỏ/đơn,
        bỏ qua Idempotency-Key).
Lượt B: BYTEME_CHECKOUT_CONCURRENCY_CONTROL=true  (atomic stock update + khóa giỏ + Idempotency-Key +
        hủy có điều kiện).

Cả hai lượt dùng CÙNG một application.jar, cùng dữ liệu, cùng kịch bản k6 (checkout_ab_k6.js).
Mỗi lượt: dựng lại dữ liệu benchmark -> khởi động server với cờ tương ứng -> chạy k6 -> dừng server ->
đối soát DB (oversell, tồn kho âm, đơn trùng, lệch tồn kho) -> ghi báo cáo so sánh.

Kaggle (sau khi notebook đã cài MySQL/Java/k6 và nạp schema/seed; dừng server Pha 1 trước):
    python3 run_checkout_ab.py --jar /kaggle/input/byteme-dataset/application.jar --out /kaggle/working/checkout-ab

Máy local với Docker Compose (server tự chạy với cờ do bạn đặt, script không khởi động server):
    python3 kaggle/script/run_checkout_ab.py --runs B --no-server --base-url http://127.0.0.1:8080 \
        --mysql "docker compose exec -T mysql sh -c 'MYSQL_PWD=\"\$MYSQL_PASSWORD\" mysql -u\"\$MYSQL_USER\" \"\$MYSQL_DATABASE\"'"
"""
import argparse
import json
import os
import shlex
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
# BCrypt của mật khẩu demo "ByteMeDemo!2026" (giống seed.sql).
DEMO_HASH = "$2b$10$G62Lilvg88zuj9uaBhyVS.6353AW89LP/D3PEnYridbRObApk.MfW"
EMAIL_PREFIX = "ab.cust."
HOT_NAMES = ("AB benchmark - món nóng A", "AB benchmark - món nóng B")
RUN_FLAGS = {"A": "false", "B": "true"}
RUN_TITLES = {"A": "Lượt A - tắt kiểm soát đồng thời (Pha 1)", "B": "Lượt B - bật kiểm soát đồng thời (Pha 2)"}


def parse_args():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--runs", default="A,B", help="Các lượt cần chạy, theo thứ tự (mặc định A,B)")
    p.add_argument("--jar", help="Đường dẫn application.jar (bắt buộc nếu không dùng --no-server)")
    p.add_argument("--no-server", action="store_true", help="Không tự khởi động server; dùng server ở --base-url")
    p.add_argument("--base-url", default=None, help="Mặc định http://localhost:<port>")
    p.add_argument("--port", type=int, default=8090, help="Cổng server do script khởi động (mặc định 8090)")
    p.add_argument("--mysql", default="mysql -u starter -plocal-development-only starter",
                   help="Lệnh mysql CLI nhận SQL qua stdin (mặc định cấu hình notebook Kaggle)")
    p.add_argument("--db-url", default="jdbc:mysql://localhost:3306/starter?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC")
    p.add_argument("--db-user", default="starter")
    p.add_argument("--db-password", default="local-development-only")
    p.add_argument("--jwt-private", default=None, help="private.pem; bỏ trống thì tự sinh bằng openssl")
    p.add_argument("--jwt-public", default=None)
    p.add_argument("--java-opts", default="-Xms2g -Xmx6g")
    p.add_argument("--hikari", default="50")
    p.add_argument("--tomcat-threads", default="200")
    p.add_argument("--health-timeout", type=int, default=600)
    p.add_argument("--customers", type=int, default=100, help="Số khách benchmark = số VU (mặc định 100)")
    p.add_argument("--iterations", type=int, default=2000, help="Tổng số vòng checkout (mặc định 2000)")
    p.add_argument("--hot-stock", type=int, default=300,
                   help="Tồn kho ban đầu mỗi món nóng; nhỏ hơn số vòng để buộc tranh chấp tới khi hết hàng")
    p.add_argument("--cancel-every", type=int, default=2, help="Cứ N vòng thử hủy đồng thời 1 lần")
    p.add_argument("--items-per-cart", type=int, choices=(1, 2), default=2,
                   help="2: giỏ 2 món nóng thứ tự ngược nhau (lộ deadlock); 1: chỉ món A (đo oversell/lost update)")
    p.add_argument("--k6", default="k6")
    p.add_argument("--k6-script", default=str(HERE / "checkout_ab_k6.js"))
    p.add_argument("--migration", default=None,
                   help="SQL migration checkout_idempotency (tự tìm cạnh script/dataset nếu bỏ trống)")
    p.add_argument("--out", default="checkout-ab-results")
    return p.parse_args()


def sql(args, statement, check=True):
    result = subprocess.run(args.mysql + " --batch --skip-column-names --default-character-set=utf8mb4",
                            shell=True, input=statement, capture_output=True, text=True, encoding="utf-8")
    if check and result.returncode:
        raise RuntimeError(f"SQL lỗi:\n{result.stderr.strip()}\n--- SQL ---\n{statement[:2000]}")
    return result.stdout.strip()


def scalar(args, statement):
    value = sql(args, statement)
    return int(value) if value not in ("", "NULL") else 0


def find_migration(args):
    if args.migration:
        return Path(args.migration)
    candidates = [HERE.parents[1] / "src/main/resources/db/migration/phase2-checkout-idempotency.sql",
                  HERE / "phase2-checkout-idempotency.sql"]
    candidates += [Path(p) for p in sorted(Path("/kaggle/input").glob("**/phase2-checkout-idempotency.sql"))] \
        if Path("/kaggle/input").exists() else []
    return next((c for c in candidates if c.exists()), None)


def prepare_fixture(args):
    """Dựng lại dữ liệu benchmark giống hệt nhau cho mỗi lượt. Chỉ chạm tới khách ab.cust.* và 2 món nóng."""
    migration = find_migration(args)
    if migration:
        sql(args, migration.read_text(encoding="utf-8"))
    users = ",\n".join(
        f"('AB Benchmark {i}', '{EMAIL_PREFIX}{i}@byteme.example', '097{i:07d}', '{DEMO_HASH}', 'CUSTOMER', 'ACTIVE')"
        for i in range(1, args.customers + 1))
    ab_users = f"SELECT id FROM users WHERE email LIKE '{EMAIL_PREFIX}%@byteme.example'"
    has_idem = scalar(args, "SELECT COUNT(*) FROM information_schema.tables "
                            "WHERE table_schema = DATABASE() AND table_name = 'checkout_idempotency'")
    statements = [
        "SET NAMES utf8mb4",
        f"""INSERT INTO users (full_name, email, phone, password_hash, role, status) VALUES
{users}
ON DUPLICATE KEY UPDATE password_hash = VALUES(password_hash), role = 'CUSTOMER', status = 'ACTIVE'""",
        f"CREATE TEMPORARY TABLE ab_users AS {ab_users}",
    ]
    if has_idem:
        statements.append("DELETE FROM checkout_idempotency WHERE user_id IN (SELECT id FROM ab_users)")
    statements += [
        "DELETE oi FROM order_items oi JOIN orders o ON o.id = oi.order_id WHERE o.user_id IN (SELECT id FROM ab_users)",
        "DELETE FROM orders WHERE user_id IN (SELECT id FROM ab_users)",
        "DELETE ci FROM cart_items ci JOIN carts c ON c.id = ci.cart_id WHERE c.user_id IN (SELECT id FROM ab_users)",
        "DELETE FROM carts WHERE user_id IN (SELECT id FROM ab_users)",
        f"""INSERT INTO foods (category_id, name, description, price, stock_quantity, status) VALUES
(1, '{HOT_NAMES[0]}', 'Dữ liệu benchmark A/B checkout', 10000.00, {args.hot_stock}, 'ACTIVE'),
(1, '{HOT_NAMES[1]}', 'Dữ liệu benchmark A/B checkout', 10000.00, {args.hot_stock}, 'ACTIVE')
ON DUPLICATE KEY UPDATE stock_quantity = VALUES(stock_quantity), status = 'ACTIVE'""",
    ]
    sql(args, ";\n".join(statements) + ";")
    ids = sql(args, "SELECT id FROM foods WHERE name IN ('%s', '%s') ORDER BY name" % HOT_NAMES).split()
    count = scalar(args, f"SELECT COUNT(*) FROM users WHERE email LIKE '{EMAIL_PREFIX}%@byteme.example'")
    if len(ids) != 2 or count < args.customers:
        raise RuntimeError(f"Dựng dữ liệu benchmark thất bại (món nóng: {ids}, khách: {count})")
    return [int(x) for x in ids]


def ensure_keys(args, out):
    if args.jwt_private and args.jwt_public:
        return args.jwt_private, args.jwt_public
    keys = out / "keys"
    keys.mkdir(parents=True, exist_ok=True)
    private, public = keys / "private.pem", keys / "public.pem"
    if not private.exists():
        subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-out", str(private),
                        "-pkeyopt", "rsa_keygen_bits:2048"], check=True, capture_output=True)
        subprocess.run(["openssl", "rsa", "-pubout", "-in", str(private), "-out", str(public)],
                       check=True, capture_output=True)
        os.chmod(private, 0o600)
    return str(private), str(public)


def start_server(args, run, out, keys):
    env = os.environ.copy()
    env.update({
        "DB_URL": args.db_url, "DB_USERNAME": args.db_user, "DB_PASSWORD": args.db_password,
        "SERVER_PORT": str(args.port),
        "AUTH_JWT_PRIVATE_KEY_FILE": keys[0], "AUTH_JWT_PUBLIC_KEY_FILE": keys[1],
        "AUTH_LOGIN_EMAIL_LIMIT": "1000000", "AUTH_LOGIN_IP_LIMIT": "1000000", "AUTH_LOGIN_WINDOW_SECONDS": "900",
        "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE": args.hikari,
        "SERVER_TOMCAT_THREADS_MAX": args.tomcat_threads,
        "BYTEME_CHECKOUT_CONCURRENCY_CONTROL": RUN_FLAGS[run],
    })
    log = open(out / f"server-{run}.log", "w", encoding="utf-8")
    proc = subprocess.Popen(["java", *shlex.split(args.java_opts), "-jar", args.jar],
                            stdout=log, stderr=subprocess.STDOUT, env=env)
    deadline = time.time() + args.health_timeout
    while time.time() < deadline:
        if proc.poll() is not None:
            raise RuntimeError(f"Server lượt {run} đã thoát, xem {out / f'server-{run}.log'}")
        try:
            with urllib.request.urlopen(f"{args.base_url}/actuator/health", timeout=2) as r:
                if r.status == 200:
                    return proc
        except Exception:
            pass
        time.sleep(3)
    proc.terminate()
    raise RuntimeError(f"Server lượt {run} chưa sẵn sàng sau {args.health_timeout}s")


def stop_server(proc):
    if proc is None:
        return
    proc.terminate()
    try:
        proc.wait(timeout=60)
    except subprocess.TimeoutExpired:
        proc.kill()


def run_k6(args, run, out, hot):
    summary = out / f"k6-{run}.json"
    env = {"BASE_URL": args.base_url, "CUSTOMERS": args.customers, "VUS": args.customers,
           "ITERATIONS": args.iterations, "HOT_A": hot[0], "HOT_B": hot[1], "EMAIL_PREFIX": EMAIL_PREFIX,
           "CANCEL_EVERY": args.cancel_every, "ITEMS_PER_CART": args.items_per_cart, "RUN_LABEL": run, "SUMMARY_FILE": str(summary)}
    cmd = [args.k6, "run", "--quiet", "--no-color"]
    for k, v in env.items():
        cmd += ["-e", f"{k}={v}"]
    cmd.append(args.k6_script)
    with open(out / f"k6-{run}.log", "w", encoding="utf-8") as log:
        result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8")
        log.write(result.stdout)
    print(result.stdout[-3000:])
    if not summary.exists():
        raise RuntimeError(f"k6 lượt {run} không sinh {summary} (exit {result.returncode}), xem k6-{run}.log")
    return json.loads(summary.read_text(encoding="utf-8"))


def verify_db(args, hot):
    ab = f"(SELECT id FROM users WHERE email LIKE '{EMAIL_PREFIX}%@byteme.example')"
    result = {
        "orders_total": scalar(args, f"SELECT COUNT(*) FROM orders WHERE user_id IN {ab}"),
        "orders_cancelled": scalar(args, f"SELECT COUNT(*) FROM orders WHERE user_id IN {ab} AND status = 'CANCELLED'"),
        # Mỗi vòng lặp k6 ghi note riêng; một note có >1 đơn = một giỏ sinh nhiều đơn.
        "duplicate_orders": scalar(args, f"SELECT COALESCE(SUM(c - 1), 0) FROM (SELECT COUNT(*) c FROM orders "
                                         f"WHERE user_id IN {ab} GROUP BY note HAVING c > 1) t"),
        "carts_with_duplicates": scalar(args, f"SELECT COUNT(*) FROM (SELECT note FROM orders WHERE user_id IN {ab} "
                                              f"GROUP BY note HAVING COUNT(*) > 1) t"),
        "foods": [],
    }
    result["orders_active"] = result["orders_total"] - result["orders_cancelled"]
    for food_id in hot:
        final = scalar(args, f"SELECT stock_quantity FROM foods WHERE id = {food_id}")
        active = scalar(args, f"SELECT COALESCE(SUM(oi.quantity), 0) FROM order_items oi JOIN orders o ON o.id = oi.order_id "
                              f"WHERE oi.food_id = {food_id} AND o.user_id IN {ab} AND o.status <> 'CANCELLED'")
        cancelled = scalar(args, f"SELECT COALESCE(SUM(oi.quantity), 0) FROM order_items oi JOIN orders o ON o.id = oi.order_id "
                                 f"WHERE oi.food_id = {food_id} AND o.user_id IN {ab} AND o.status = 'CANCELLED'")
        expected = args.hot_stock - active
        result["foods"].append({
            "food_id": food_id, "initial_stock": args.hot_stock, "final_stock": final,
            "units_in_active_orders": active, "units_in_cancelled_orders": cancelled,
            "expected_final_stock": expected,
            # > 0: tồn kho cao hơn sổ sách (mất lượt trừ kho hoặc hoàn kho thừa); < 0: mất lượt hoàn kho.
            "stock_drift": final - expected,
            "oversell_units": max(0, active - args.hot_stock),
            "negative_stock": final < 0,
        })
    return result


def fmt_ms(values, key):
    v = values.get(key)
    return f"{v:.1f}" if isinstance(v, (int, float)) else "-"


def report(results, args, out):
    rows = [
        ("Số vòng checkout (giỏ)", lambda r: r["k6"]["config"]["iterations"]),
        ("Request checkout (3/giỏ)", lambda r: r["k6"]["counters"].get("checkout_requests", 0)),
        ("201 Created", lambda r: r["k6"]["counters"].get("checkout_201", 0)),
        ("400 EMPTY_CART", lambda r: r["k6"]["counters"].get("checkout_400_empty_cart", 0)),
        ("409 INSUFFICIENT_STOCK", lambda r: r["k6"]["counters"].get("checkout_409_insufficient_stock", 0)),
        ("409 CONCURRENT_UPDATE (deadlock/lock timeout) - checkout",
         lambda r: r["k6"]["counters"].get("checkout_409_concurrent_update", 0)),
        ("5xx - checkout", lambda r: r["k6"]["counters"].get("checkout_5xx", 0)),
        ("Đơn tạo ra (DB)", lambda r: r["db"]["orders_total"]),
        ("Đơn trùng: đơn thừa từ cùng một giỏ (DB)", lambda r: r["db"]["duplicate_orders"]),
        ("Retry cùng key nhận 2 đơn khác nhau (k6)", lambda r: r["k6"]["counters"].get("retry_same_key_different_order", 0)),
        ("Lượt hủy đồng thời", lambda r: r["k6"]["counters"].get("cancel_bursts", 0)),
        ("Hoàn kho trùng: 2 lần chuyển CANCELLED (k6)", lambda r: r["k6"]["counters"].get("cancel_double_transition", 0)),
        ("409 CONCURRENT_UPDATE - hủy", lambda r: r["k6"]["counters"].get("cancel_409_concurrent_update", 0)),
        ("5xx - hủy", lambda r: r["k6"]["counters"].get("cancel_5xx", 0)),
    ]
    food_count = 1 if args.items_per_cart == 1 else len(results[0]["db"]["foods"])
    for i in range(food_count):
        label = "A" if i == 0 else "B"
        rows += [
            (f"Món nóng {label}: tồn kho đầu / cuối", lambda r, i=i: f'{r["db"]["foods"][i]["initial_stock"]} / {r["db"]["foods"][i]["final_stock"]}'),
            (f"Món nóng {label}: số lượng trong đơn còn hiệu lực", lambda r, i=i: r["db"]["foods"][i]["units_in_active_orders"]),
            (f"Món nóng {label}: oversell (đơn vị)", lambda r, i=i: r["db"]["foods"][i]["oversell_units"]),
            (f"Món nóng {label}: lệch tồn kho so với sổ sách", lambda r, i=i: r["db"]["foods"][i]["stock_drift"]),
            (f"Món nóng {label}: tồn kho âm", lambda r, i=i: "CÓ" if r["db"]["foods"][i]["negative_stock"] else "không"),
        ]
    rows += [
        ("Checkout P50 (ms)", lambda r: fmt_ms(r["k6"]["checkoutMs"], "med")),
        ("Checkout P95 (ms)", lambda r: fmt_ms(r["k6"]["checkoutMs"], "p(95)")),
        ("Checkout P99 (ms)", lambda r: fmt_ms(r["k6"]["checkoutMs"], "p(99)")),
        ("Checkout RPS", lambda r: f'{r["k6"]["checkoutRps"]:.1f}'),
        ("Tổng HTTP RPS", lambda r: f'{r["k6"]["httpRps"]:.1f}'),
        ("Thời gian chạy (s)", lambda r: f'{r["k6"]["durationS"]:.1f}'),
    ]
    header = "| Chỉ số | " + " | ".join(RUN_TITLES[r["run"]] for r in results) + " |"
    sep = "|---|" + "---|" * len(results)
    lines = [
        "# Benchmark A/B checkout đồng thời",
        "",
        f"Cấu hình: {args.customers} khách = {args.customers} VU, {args.iterations} vòng, mỗi vòng 3 checkout đồng thời "
        f"trên cùng giỏ (2 cùng Idempotency-Key + 1 key khác), "
        + ("giỏ gồm 2 món nóng (VU chẵn A→B, VU lẻ B→A), " if args.items_per_cart == 2 else "giỏ chỉ có món nóng A, ")
        + f"tồn kho đầu mỗi món {args.hot_stock}, cứ {args.cancel_every} vòng hủy đồng thời 1 đơn (2 DELETE). "
        f"Cùng application.jar, cùng dữ liệu; chỉ khác BYTEME_CHECKOUT_CONCURRENCY_CONTROL.",
        "",
        header, sep,
        *("| " + name + " | " + " | ".join(str(fn(r)) for r in results) + " |" for name, fn in rows),
        "",
        "Tiêu chí đạt (lượt B): oversell = 0, tồn kho không âm, đơn trùng = 0, hoàn kho trùng = 0, "
        "lệch tồn kho = 0, không có 5xx.",
        "",
        "Ghi chú: \"lệch tồn kho\" = tồn kho cuối − (tồn kho đầu − số lượng trong đơn còn hiệu lực). Giá trị dương nghĩa là "
        "tồn kho cao hơn sổ sách (mất lượt trừ kho do lost update hoặc hoàn kho thừa), âm là mất lượt hoàn kho.",
    ]
    verdicts = []
    for r in results:
        foods = r["db"]["foods"]
        ok = (all(f["oversell_units"] == 0 and not f["negative_stock"] and f["stock_drift"] == 0
                  for f in foods[:1 if args.items_per_cart == 1 else None])
              and r["db"]["duplicate_orders"] == 0
              and r["k6"]["counters"].get("cancel_double_transition", 0) == 0
              and r["k6"]["counters"].get("checkout_5xx", 0) == 0 and r["k6"]["counters"].get("cancel_5xx", 0) == 0)
        verdicts.append(f"- {RUN_TITLES[r['run']]}: {'ĐẠT' if ok else 'KHÔNG ĐẠT'} tiêu chí đúng đắn")
    lines += ["", "## Kết luận", "", *verdicts, ""]
    text = "\n".join(lines)
    (out / "ab-report.md").write_text(text, encoding="utf-8")
    (out / "ab-report.json").write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    print(text)


def main():
    args = parse_args()
    runs = [r.strip().upper() for r in args.runs.split(",") if r.strip()]
    if any(r not in RUN_FLAGS for r in runs):
        sys.exit("--runs chỉ nhận A, B")
    if not args.no_server and not args.jar:
        sys.exit("Cần --jar (hoặc --no-server khi tự chạy server)")
    args.base_url = (args.base_url or f"http://localhost:{args.port}").rstrip("/")
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    keys = None if args.no_server else ensure_keys(args, out)

    results = []
    for run in runs:
        print(f"\n===== {RUN_TITLES[run]} (BYTEME_CHECKOUT_CONCURRENCY_CONTROL={RUN_FLAGS[run]}) =====", flush=True)
        if args.no_server:
            print("[!] --no-server: hãy chắc chắn server đang chạy với cờ " + RUN_FLAGS[run], flush=True)
        hot = prepare_fixture(args)
        proc = None if args.no_server else start_server(args, run, out, keys)
        try:
            k6 = run_k6(args, run, out, hot)
        finally:
            stop_server(proc)
        db = verify_db(args, hot)
        results.append({"run": run, "concurrency_control": RUN_FLAGS[run], "hot_foods": hot, "k6": k6, "db": db})
        (out / f"result-{run}.json").write_text(json.dumps(results[-1], ensure_ascii=False, indent=2), encoding="utf-8")
    report(results, args, out)


if __name__ == "__main__":
    main()
