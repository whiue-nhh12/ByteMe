# So sánh cache bật và tắt trên Kaggle

Quy trình này clone nhánh `tuan-duy`; schema, seed và script [`menu-cache-k6.js`](menu-cache-k6.js) đều lấy từ cùng checkout. Hai ca cần so sánh là cache bật (`MODE=warm`, backend `APP_CACHE_ENABLED=true`) và cache tắt (`MODE=uncached`, backend `APP_CACHE_ENABLED=false`). Cold không phải ca so sánh chính vì chỉ có một mẫu mỗi key.

Giữ cùng commit, MySQL 8.4, DB/seed (6.000 foods), IDs, RATE, DURATION và Kaggle session. Mỗi ca có 3 lượt; script chạy warm-up tải ổn định riêng rồi mới đo bằng tải đến đều, cùng phân phối endpoint. Chỉ so metric của scenario `measure`; chỉ nhận kết quả khi cả `warmup` và `measure` đều không dropped iteration, checks pass, lỗi dưới 1%.

## Cell 1 — Clone code

Tạo notebook Kaggle mới, chọn CPU, bật Internet:

```python
%cd /kaggle/working
!git clone --depth 1 --branch tuan-duy https://github.com/whiue-nhh12/ByteMe.git
%cd /kaggle/working/ByteMe
!git rev-parse HEAD
```

Lưu SHA. Tất cả artifacts (JAR/schema/seed/generator/k6) phải đến từ checkout này. Không dùng notebook tổng thể nếu muốn lấy seed từ `tuan-duy`: notebook đó cố định seed từ `BASE_COMMIT`.

## Cell 2 — Cài runtime Kaggle (chạy trước database)

Cell này dành cho notebook Kaggle mới. Nó pin MySQL 8.4, cài Java 21 và k6, rồi khởi động MySQL. Chỉ cần chạy một lần mỗi phiên Kaggle.

```python
import os, pathlib, shutil, subprocess, time

def run(cmd, **kwargs): subprocess.run(cmd, check=True, **kwargs)
run(['apt-get','update','-qq'])
run(['apt-get','install','-y','-qq','openjdk-21-jdk','openssl','gnupg','lsb-release','git','curl','sysstat'])

# Oracle MySQL 8.4 LTS signed repository
run(['gpg','--batch','--keyserver','hkps://keyserver.ubuntu.com','--recv-keys','A8D3785C'])
keyring='/usr/share/keyrings/mysql.gpg'
with open(keyring,'wb') as f: subprocess.run(['gpg','--batch','--export','A8D3785C'],stdout=f,check=True)
distro=subprocess.check_output(['lsb_release','-is'],text=True).strip().lower()
codename=subprocess.check_output(['lsb_release','-cs'],text=True).strip()
repo_distro='ubuntu' if 'ubuntu' in distro else 'debian'
pathlib.Path('/etc/apt/sources.list.d/mysql.list').write_text(f'deb [signed-by={keyring}] https://repo.mysql.com/apt/{repo_distro}/ {codename} mysql-8.4-lts\n')
run(['apt-get','update','-qq'])
apt_env=os.environ.copy(); apt_env['DEBIAN_FRONTEND']='noninteractive'
run(['apt-get','install','-y','mysql-server'],env=apt_env)

# k6 signed repository
run(['gpg','--no-default-keyring','--keyring','/usr/share/keyrings/k6-archive-keyring.gpg','--keyserver','hkps://keyserver.ubuntu.com','--recv-keys','C5AD17C747E3415A3642D57D77C6C491D6AC1D69'])
pathlib.Path('/etc/apt/sources.list.d/k6.list').write_text('deb [signed-by=/usr/share/keyrings/k6-archive-keyring.gpg] https://dl.k6.io/deb stable main\n')
run(['apt-get','update','-qq']); run(['apt-get','install','-y','k6'])

# Kaggle Ubuntu images may not expose an init script; start mysqld directly if needed.
if subprocess.run(['mysqladmin','ping','--silent'],capture_output=True).returncode != 0:
    if os.path.exists('/etc/init.d/mysql'):
        run(['service','mysql','start'])
    else:
        for d in ('/var/run/mysqld','/var/log/mysql','/var/lib/mysql'):
            os.makedirs(d,exist_ok=True); run(['chown','-R','mysql:mysql',d])
        mysqld=shutil.which('mysqld') or '/usr/sbin/mysqld'
        if not os.path.isdir('/var/lib/mysql/mysql'): run([mysqld,'--initialize-insecure','--user=mysql'])
        mysql_log=open('/kaggle/working/mysqld.log','w')
        subprocess.Popen([mysqld,'--user=mysql'],stdout=mysql_log,stderr=subprocess.STDOUT)
        for _ in range(60):
            if subprocess.run(['mysqladmin','ping','--silent'],capture_output=True).returncode == 0: break
            time.sleep(1)
        else: raise RuntimeError('MySQL start failed; inspect /kaggle/working/mysqld.log')

print(subprocess.check_output(['java','-version'],stderr=subprocess.STDOUT,text=True))
print(subprocess.check_output(['mysql','--version'],text=True))
print(subprocess.check_output(['k6','version'],text=True))
```

Sau cell này, chạy Cell 3 để tạo database.
## Cell 3 — Database

Theo README nạp dữ liệu, thứ tự bắt buộc: `schema.sql` → `seed.sql` → generator. Tạo MySQL 8.4 trong Kaggle (hoặc dùng runtime MySQL 8.4 đã cài), tạo DB `starter` rỗng, rồi chạy cell:

```python
import os, pathlib, subprocess
repo = pathlib.Path('/kaggle/working/ByteMe')
mysql_env = os.environ.copy(); mysql_env['MYSQL_PWD'] = 'local-development-only'
subprocess.run(['mysql','-u','root','-e', "SET GLOBAL character_set_server=utf8mb4; SET GLOBAL collation_server=utf8mb4_0900_as_ci; SET GLOBAL transaction_isolation='REPEATABLE-READ';"], check=True)
subprocess.run(['mysql','-u','root','-e', "SET GLOBAL default_storage_engine='InnoDB'; SET GLOBAL time_zone='+00:00';"], check=True)
subprocess.run(['mysql','-u','root','-e', "DROP DATABASE IF EXISTS starter; CREATE DATABASE starter CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci; CREATE USER IF NOT EXISTS 'starter'@'localhost' IDENTIFIED BY 'local-development-only'; CREATE USER IF NOT EXISTS 'starter'@'127.0.0.1' IDENTIFIED BY 'local-development-only'; GRANT ALL PRIVILEGES ON starter.* TO 'starter'@'localhost'; GRANT ALL PRIVILEGES ON starter.* TO 'starter'@'127.0.0.1'; FLUSH PRIVILEGES;"], check=True)
for p in [repo/'src/main/resources/db/schema.sql', repo/'src/main/resources/db/seed.sql']:
    with p.open('rb') as f: subprocess.run(['mysql','--protocol=TCP','-h','127.0.0.1','-u','starter','starter'], stdin=f, env=mysql_env, check=True)
subprocess.run(['python3',str(repo/'kaggle/benchmark/make-benchmark-foods.py'),'--total-foods','6000','--output','/kaggle/working/benchmark-foods.sql'],check=True)
with open('/kaggle/working/benchmark-foods.sql','rb') as f: subprocess.run(['mysql','--protocol=TCP','-h','127.0.0.1','-u','starter','starter'],stdin=f,env=mysql_env,check=True)
subprocess.run(['mysql','--protocol=TCP','-h','127.0.0.1','-u','starter','starter','-e',"SELECT COUNT(*) foods, SUM(status='ACTIVE') active FROM foods;"],env=mysql_env,check=True)
mysql_version = subprocess.check_output(['mysql','--protocol=TCP','-h','127.0.0.1','-u','starter','starter','-N','-e','SELECT VERSION()'],env=mysql_env,text=True).strip()
print('MySQL version:', mysql_version)
if not mysql_version.startswith('8.4.'):
    raise RuntimeError('Yêu cầu MySQL 8.4.x; dừng và không dùng số liệu để so sánh.')
sql_defaults = subprocess.check_output(['mysql','--protocol=TCP','-h','127.0.0.1','-u','starter','starter','-N','-e', "SELECT CONCAT_WS('|', @@global.character_set_server, @@global.collation_server, @@global.transaction_isolation, @@character_set_database, @@collation_database, @@transaction_isolation)"],env=mysql_env,text=True).strip()
expected_defaults = 'utf8mb4|utf8mb4_0900_as_ci|REPEATABLE-READ|utf8mb4|utf8mb4_0900_as_ci|REPEATABLE-READ'
print('MySQL SQL defaults:', sql_defaults)
if sql_defaults != expected_defaults:
    raise RuntimeError(f'MySQL SQL defaults differ from project standard: {sql_defaults}')
engine_timezone = subprocess.check_output(['mysql','--protocol=TCP','-h','127.0.0.1','-u','starter','starter','-N','-e', "SELECT CONCAT_WS('|', @@global.default_storage_engine, @@global.time_zone, @@session.time_zone)"],env=mysql_env,text=True).strip()
if engine_timezone != 'InnoDB|+00:00|+00:00':
    raise RuntimeError(f'MySQL engine/timezone differ from project standard: {engine_timezone}')
```

Kết quả phải là 6000 foods, 5399 ACTIVE, MySQL 8.4.x và các SQL defaults đúng như trên. Cell dừng nếu cấu hình không đúng. Không chạy cell này lại giữa các lượt; cell xóa và tạo lại DB.

## Cell 4 — Build và backend

Cài Java 21, build JAR, tạo khóa JWT, rồi khởi động backend. Kaggle runtime cần có `mysql`, `mysqladmin`, `mysqld`, Java 21 và k6; nếu chưa có, cài chúng trước khi chạy các cell sau.

```python
import os, pathlib, subprocess, time, requests
repo=pathlib.Path('/kaggle/working/ByteMe')
subprocess.run(['bash','./mvnw','-DskipTests','package'],cwd=repo,check=True)
keys=pathlib.Path('/kaggle/working/keys'); keys.mkdir(exist_ok=True)
subprocess.run(['openssl','genpkey','-algorithm','RSA','-out',str(keys/'private.pem'),'-pkeyopt','rsa_keygen_bits:2048'],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
subprocess.run(['openssl','rsa','-pubout','-in',str(keys/'private.pem'),'-out',str(keys/'public.pem')],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
os.chmod(keys/'private.pem',0o600)
backend_env=os.environ.copy(); backend_env.update({'DB_URL':'jdbc:mysql://127.0.0.1:3306/starter?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC','DB_USERNAME':'starter','DB_PASSWORD':'local-development-only','AUTH_JWT_PRIVATE_KEY_FILE':str(keys/'private.pem'),'AUTH_JWT_PUBLIC_KEY_FILE':str(keys/'public.pem'),'SERVER_PORT':'8080','APP_CACHE_ENABLED':'true','SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE':'50','SERVER_TOMCAT_THREADS_MAX':'200'})
server_log=open('/kaggle/working/server.log','w',buffering=1)
server_proc=subprocess.Popen(['java','-Xms2g','-Xmx6g','-jar',str(repo/'target/application.jar')],stdout=server_log,stderr=subprocess.STDOUT,env=backend_env)
for _ in range(120):
    if server_proc.poll() is not None:
        tail = ''.join(pathlib.Path('/kaggle/working/server.log').read_text(errors='replace').splitlines(keepends=True)[-60:])
        raise RuntimeError('Backend exited during startup. Last 60 log lines:\n' + tail)
    try:
        r=requests.get('http://127.0.0.1:8080/actuator/health',timeout=2)
        if r.status_code==200 and r.json().get('status')=='UP': print('Backend UP'); break
    except requests.RequestException: pass
    time.sleep(5)
else: raise TimeoutError('Backend health timeout; inspect server.log')
```

Không gọi `GET /api/foods` trước kịch bản; health không làm ấm cache thực đơn.
## Cấu hình hai ca so sánh

Dùng đúng cùng một DB (đã nạp 6.000 foods), backend code/SHA từ nhánh `tuan-duy`, JVM, IDs và workload. Hai ca là **cache bật** (`MODE=warm`, backend `APP_CACHE_ENABLED=true`) và **cache tắt** (`MODE=uncached`, backend `APP_CACHE_ENABLED=false`). `setup()` gửi cùng các request preflight ở cả hai ca; ở ca bật cache, chúng làm ấm cache trước khi đo. Không đo cold trong phép so sánh chính.

Sau khi preflight nạp các cache key, script chạy warm-up tải ổn định mặc định 25 request/giây trong 1 phút. Giai đoạn này được gắn `phase:warmup` và không dùng làm kết quả chính. Có 30 giây settle để các request warm-up hoàn tất; sau đó mới chạy phép đo 50 request/giây trong 5 phút, gắn `phase:measure`. Mỗi iteration tạo một request; phân phối cố định 40% toàn menu, 30% category, 30% chi tiết. Dùng cùng `RATE`, `DURATION`, `WARMUP_RATE`, `WARMUP_DURATION`, `WARMUP_SETTLE_DURATION`, IDs và VU cho cả hai chế độ. Warmup duration chỉ nhận giây/phút nguyên như `30s` hoặc `1m`. Nếu warm-up hoặc measure có dropped iteration, threshold lỗi, hay check fail, không chấp nhận lượt đó; giảm RATE giống nhau cho cả hai ca và chạy lại toàn bộ lượt.

## Cell 5 — Hàm restart backend và chạy một lượt k6

Chạy cell này một lần sau Cell 4. Mỗi lượt dừng JVM, đổi cache flag, khởi động process mới trên cùng DB và đợi health `UP`; cache bắt đầu rỗng. k6 `setup()` gửi cùng các request preflight ở cả hai chế độ. Sau đó scenario warmup chạy cùng workload nhẹ ở cả hai chế độ; chỉ scenario measure được dùng để so sánh.

```python
import os, pathlib, subprocess, time, requests

repo = pathlib.Path('/kaggle/working/ByteMe')

def start_backend(cache_enabled, label):
    global server_proc, server_log, backend_env
    old = globals().get('server_proc')
    if old is not None and old.poll() is None:
        old.terminate()
        try:
            old.wait(timeout=30)
        except subprocess.TimeoutExpired:
            old.kill(); old.wait(timeout=10)
    old_log = globals().get('server_log')
    if old_log is not None and not old_log.closed:
        old_log.close()

    backend_env = os.environ.copy()
    backend_env.update({
        'DB_URL': 'jdbc:mysql://127.0.0.1:3306/starter?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC',
        'DB_USERNAME': 'starter', 'DB_PASSWORD': 'local-development-only',
        'AUTH_JWT_PRIVATE_KEY_FILE': '/kaggle/working/keys/private.pem',
        'AUTH_JWT_PUBLIC_KEY_FILE': '/kaggle/working/keys/public.pem',
        'SERVER_PORT': '8080', 'APP_CACHE_ENABLED': 'true' if cache_enabled else 'false',
        'SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE': '50',
        'SERVER_TOMCAT_THREADS_MAX': '200',
    })
    server_log = open(f'/kaggle/working/server-{label}.log', 'w', buffering=1)
    server_proc = subprocess.Popen(['java', '-Xms2g', '-Xmx6g', '-jar', str(repo/'target/application.jar')],
                                   stdout=server_log, stderr=subprocess.STDOUT, env=backend_env)
    for _ in range(120):
        if server_proc.poll() is not None:
            tail = ''.join(pathlib.Path(f'/kaggle/working/server-{label}.log').read_text(errors='replace').splitlines(keepends=True)[-60:])
            raise RuntimeError(f'Backend dừng; 60 dòng cuối server-{label}.log:\n' + tail)
        try:
            r = requests.get('http://127.0.0.1:8080/actuator/health', timeout=2)
            if r.status_code == 200 and r.json().get('status') == 'UP':
                print(label, 'UP; cache enabled =', cache_enabled)
                return
        except requests.RequestException:
            pass
        time.sleep(5)
    raise TimeoutError(f'Backend chưa UP; xem server-{label}.log')


def run_k6(mode, label, rate=50, duration='5m', warmup_rate=25, warmup_duration='1m'):
    env = os.environ.copy()
    env.update({
        'MODE': mode, 'BASE_URL': 'http://127.0.0.1:8080',
        'FOOD_IDS': '1,2,3,4,5,6,25,26,27,28,29,30',
        'CATEGORY_IDS': '1,2,3,4,5,6',
        'RATE': str(rate), 'DURATION': duration,
        'WARMUP_RATE': str(warmup_rate), 'WARMUP_DURATION': warmup_duration,
        'WARMUP_SETTLE_DURATION': '30s',
        'PRE_ALLOCATED_VUS': '100', 'MAX_VUS': '500',
    })
    summary = f'/kaggle/working/{label}-summary.json'
    csv = f'/kaggle/working/{label}.csv'
    subprocess.run(['k6', 'run', '--summary-export', summary, '--out', f'csv={csv}',
                    'team/member-3-cache/benchmark/cache-toggle/menu-cache-k6.js'], cwd=repo, env=env, check=True)
    print('Saved:', summary, csv)
```

## Cell 6 — Chạy ba cặp đo

Chạy 3 lần mỗi chế độ, đổi thứ tự để giảm ảnh hưởng do nhiệt độ/tải nền của Kaggle. Mỗi lượt dùng JVM mới; MySQL và seed giữ nguyên. Không chạy Cell 2 lại giữa các lượt.

```python
# Pair 1: cache on, then off
start_backend(True, 'warm-r1'); run_k6('warm', 'cache-on-r1')
start_backend(False, 'uncached-r1'); run_k6('uncached', 'cache-off-r1')

# Pair 2: reverse order
start_backend(False, 'uncached-r2'); run_k6('uncached', 'cache-off-r2')
start_backend(True, 'warm-r2'); run_k6('warm', 'cache-on-r2')

# Pair 3
start_backend(True, 'warm-r3'); run_k6('warm', 'cache-on-r3')
start_backend(False, 'uncached-r3'); run_k6('uncached', 'cache-off-r3')
```

Nếu Kaggle không đủ sức chạy 50 RPS mà không drop, đừng giữ kết quả lỗi: đổi `rate=30` (hoặc thấp hơn), chạy lại **toàn bộ sáu lượt** cùng RATE. Không tăng VU hay giảm duration riêng cho một chế độ.

## Đọc và lưu số liệu

Mỗi lượt tạo CSV từng request và summary JSON. Trong CSV, lọc `scenario=measure` hoặc `phase=measure`; bỏ warm-up khỏi latency/throughput chính. So sánh theo endpoint bằng các trend `menu_all_duration`, `menu_category_duration`, `food_detail_duration` có tag phase `measure`: median, p90, p95, p99, max. Summary có thresholds riêng cho `warmup` và `measure` để kiểm tra lỗi, checks và dropped iterations của cả hai giai đoạn. So sánh từng endpoint riêng; không gộp vì response toàn menu khác độ lớn với chi tiết món.

Tính trung vị của ba p95 mỗi endpoint cho cache-on và cache-off; báo cả ba lượt, không chỉ giá trị trung bình. Phần trăm cải thiện p95 = `(p95_off - p95_on) / p95_off * 100`. Giữ summary JSON, CSV, log từng JVM, SHA commit, MySQL version, cấu hình runtime, số lượng DB, IDs, RATE/DURATION và thời điểm chạy. Không diễn giải latency client là cache hit ratio; script không đo metric hit/miss nội bộ.

Đây là phép đo tác động của Caffeine trên cùng một bản code lấy từ `tuan-duy`; nó không tự chứng minh toàn bộ thay đổi DB/concurrency so với code trước Pha 2. Muốn kết luận trước/sau toàn bộ cải tiến, cần chạy cùng workload trên commit baseline và commit `tuan-duy`, đồng thời giữ seed/schema tương thích và ghi rõ SHA của cả hai.
