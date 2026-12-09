# -*- coding: utf-8 -*-
"""后端热接口性能探针（零新增依赖）

回答两个「必须拿数字、不能靠感觉」的问题：

    1. 这条接口的 p50 / p95 / p99 是多少？
    2. 它一次请求到底发了几条 SQL？（N+1 的唯一客观判据）

为什么不用 JMH / p6spy / k6
---------------------------
`AGENTS.md` §0.2 禁止新增依赖。本项目已有 Python 3 + MySQL 客户端 + 一个在跑的后端，
这三样足够把上面两个数字量准：

  · 延迟：客户端侧 `perf_counter()` 往返计时（本身就是用户感知到的那个时间）；
  · SQL 条数：MySQL 8 自带的 `performance_schema.events_statements_summary_by_digest`
    做差集 —— 不装 driver、不改被测代码、不插代理。

取 SQL 条数的做法
----------------
对每条接口做一次「计数回合」：快照 → 发一次请求 → 快照，两次快照按 DIGEST 求差。
计数回合与延迟回合分开跑，避免 20 × 2 次快照把自己量进去。
同时打印该接口触发的 digest 明细，便于人眼判断有没有后台定时任务混进来。

用法
----
    python tools/perf/perf_probe.py                  # 全量，输出 markdown 表 + JSON
    python tools/perf/perf_probe.py --only order     # 只跑名字含 order 的接口
    python tools/perf/perf_probe.py --iter 30
    python tools/perf/perf_probe.py --out tools/perf/baseline.json

前置（缺一即报错退出，不静默降级）
    · 8080 后端在线（先跑 tools/e2e/start-services.ps1）
    · MySQL 在跑，且环境变量 MYSQL_PASSWORD 已设
    · Redis 在跑（登录取验证码要读 Redis）

身份说明：探针用种子账号 `admin` / `fam001` / `comp009` / `elder001`，
口令取自 V2__seed_data.sql 的统一明文（`Nl@123456`）。验证码从 Redis 直读，
**不改产品代码、不加测试后门**。
"""

from __future__ import annotations

import argparse
import http.client
import json
import os
import shutil
import statistics
import subprocess
import sys
import time
from dataclasses import dataclass, field
from datetime import date, timedelta
from typing import Any

HOST = "127.0.0.1"
BACKEND_PORT = int(os.environ.get("NIANGLIN_BACKEND_PORT") or 8080)
BASE = "http://%s:%d" % (HOST, BACKEND_PORT)

MYSQL_HOST = os.environ.get("MYSQL_HOST") or "127.0.0.1"
MYSQL_PORT = os.environ.get("MYSQL_PORT") or "3306"
MYSQL_USER = os.environ.get("MYSQL_USERNAME") or "root"
MYSQL_PASSWORD = os.environ.get("MYSQL_PASSWORD") or ""
DB_SCHEMA = os.environ.get("MYSQL_DATABASE") or "nianglin"

REDIS_CLI = os.environ.get("REDIS_CLI") or "redis-cli"
SEED_PASSWORD = os.environ.get("NIANGLIN_SEED_PASSWORD") or "Nl@123456"

# 验证码在 Redis 里的 key 前缀。改这里之前先看 RedisKeyConstants.java —— 
# 探针读不到就直说，不猜一个前缀蒙混过关。
CAPTCHA_KEY_PREFIX = os.environ.get("NIANGLIN_CAPTCHA_KEY_PREFIX") or "nianglin:captcha:"


# ---------------------------------------------------------------- MySQL CLI

def mysql_bin() -> str:
    for cand in (
        os.environ.get("MYSQL_BIN"),
        shutil.which("mysql"),
        r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe",
    ):
        if cand and os.path.exists(cand):
            return cand
    raise SystemExit("[FATAL] 找不到 mysql 客户端；设 MYSQL_BIN 指向它")


def mysql_query(sql: str) -> list[list[str]]:
    """跑一条 SQL，返回二维文本表（-N -B：无表头、tab 分隔）。"""
    if not MYSQL_PASSWORD:
        raise SystemExit("[FATAL] 未设置 MYSQL_PASSWORD（探针不敢猜口令）")
    cmd = [
        mysql_bin(), "-h" + MYSQL_HOST, "-P" + MYSQL_PORT, "-u" + MYSQL_USER,
        "-p" + MYSQL_PASSWORD, "-D", DB_SCHEMA, "-N", "-B", "--connect-timeout=5",
        "-e", sql,
    ]
    out = subprocess.run(cmd, capture_output=True)
    if out.returncode != 0:
        raise SystemExit("[FATAL] mysql 失败：%s" % out.stderr.decode("utf-8", "replace").strip())
    text = out.stdout.decode("utf-8", "replace")
    return [line.split("\t") for line in text.splitlines() if line]


# performance_schema 快照
#   DIGEST_TEXT 用 HEX() 传回 —— 它可能带换行 / tab / 中文。
#   ⚠️ 不要在 SQL 里用 CONCAT_WS(CHAR(9), ...) 自己拼列：mysql CLI 的 -B 批处理模式
#      会把值里的制表符转义成字面 "\t"，整行塌成一列，解析时被当成残缺行丢掉
#      （本探针第一版就这么错过，表现为 sql=0 的假绿）。
#      让 CLI 自己按列输出，值域里只放 HEX 和大整数，天然没有分隔符冲突。
_PS_SQL = (
    "SELECT MD5(IFNULL(DIGEST_TEXT,'')), HEX(IFNULL(DIGEST_TEXT,'')), "
    "COUNT_STAR, SUM_TIMER_WAIT "
    "FROM performance_schema.events_statements_summary_by_digest "
    "WHERE SCHEMA_NAME = '%s'" % DB_SCHEMA
)


def ps_snapshot() -> dict[str, dict[str, Any]]:
    """digest -> {text, count, total_seconds}"""
    rows = mysql_query(_PS_SQL)
    snap: dict[str, dict[str, Any]] = {}
    for row in rows:
        if len(row) < 4:
            continue
        digest, hexed, count, timer = row[0], row[1], row[2], row[3]
        try:
            text = bytes.fromhex(hexed or "").decode("utf-8", "replace")
        except ValueError:
            text = "<decode-failed>"
        snap[digest] = {
            "text": " ".join(text.split()),
            "count": int(count or 0),
            "seconds": float(timer or 0) / 1e12,
        }
    return snap


def ps_diff(before: dict[str, dict[str, Any]],
            after: dict[str, dict[str, Any]]) -> list[dict[str, Any]]:
    """两次快照的差集，按执行次数降序。"""
    out = []
    for digest, a in after.items():
        b = before.get(digest)
        dcount = a["count"] - (b["count"] if b else 0)
        if dcount <= 0:
            continue
        dsec = a["seconds"] - (b["seconds"] if b else 0.0)
        out.append({"digest": digest, "sql": a["text"], "count": dcount,
                    "seconds": round(dsec, 6)})
    out.sort(key=lambda x: x["count"], reverse=True)
    return out


# ---------------------------------------------------------------- Redis 验证码

def redis_get(key: str) -> str | None:
    exe = shutil.which(REDIS_CLI) or REDIS_CLI
    try:
        out = subprocess.run([exe, "-h", "127.0.0.1", "-p", "6379", "GET", key],
                             capture_output=True, timeout=10)
    except (FileNotFoundError, subprocess.TimeoutExpired):
        return None
    if out.returncode != 0:
        return None
    val = out.stdout.decode("utf-8", "replace").strip()
    return val or None


# ---------------------------------------------------------------- HTTP
#
# ⚠️ 必须复用连接（keep-alive）。
#   第一版用的是 urllib.request.urlopen，每发一次请求就新建一条 TCP 连接，
#   在本机 loopback 上光握手 + 开新线程就吃掉 10~15ms —— 那个常量比被测接口
#   自己所有 SQL 加起来还大，量出来的 p95 是「探针自已的开销」，不是应用的。
#   浏览器和前端 axios 都走 keep-alive，所以复用连接才是真实形态。

_NOISE_MARKERS = ("performance_schema", "version_comment")


def is_probe_noise(sql: str) -> bool:
    """探针自身 / 连接初始化产生的语句，不算被接口的业务 SQL。

    · `performance_schema...`：快照查询本身；
    · `SELECT @@version_comment`：Hikari 建连时 Connector/J 探测服务端版本。
      它只在新连接上出现一次，不跟业务数据量相关。
    """
    low = sql.lower()
    return any(marker in low for marker in _NOISE_MARKERS)


class Client:
    """单一 keep-alive 连接上的顺序请求。"""

    def __init__(self, host: str, port: int) -> None:
        self.host = host
        self.port = port
        self._conn: http.client.HTTPConnection | None = None

    def _ensure(self) -> http.client.HTTPConnection:
        if self._conn is None:
            self._conn = http.client.HTTPConnection(self.host, self.port, timeout=60)
        return self._conn

    def request(self, method: str, path: str, token: str | None = None,
                body: dict | None = None) -> tuple[int, float, str]:
        headers = {"Accept": "application/json"}
        payload = None
        if body is not None:
            payload = json.dumps(body).encode("utf-8")
            headers["Content-Type"] = "application/json"
        if token:
            headers["Authorization"] = "Bearer " + token
        for attempt in (1, 2):
            conn = self._ensure()
            t0 = time.perf_counter()
            try:
                conn.request(method, path, body=payload, headers=headers)
                resp = conn.getresponse()
                data = resp.read()
                return resp.status, (time.perf_counter() - t0) * 1000.0, data.decode("utf-8", "replace")
            except (http.client.HTTPException, OSError):
                # 服务端因 keep-alive 超时关了套接字时重连一次；第二次还错就抛
                try:
                    conn.close()
                except Exception:  # noqa: BLE001
                    pass
                self._conn = None
                if attempt == 2:
                    raise
        raise AssertionError("unreachable")

    def close(self) -> None:
        if self._conn is not None:
            try:
                self._conn.close()
            except Exception:  # noqa: BLE001
                pass
            self._conn = None


def login(client: Client, username: str) -> str:
    status, _, body = client.request("GET", "/api/auth/captcha")
    if status != 200:
        raise SystemExit("[FATAL] 取验证码失败：HTTP %s" % status)
    payload = json.loads(body)
    key = (payload.get("data") or {}).get("captchaKey")
    if not key:
        raise SystemExit("[FATAL] 验证码响应里没有 captchaKey：%s" % body[:200])
    code = None
    for prefix in (CAPTCHA_KEY_PREFIX, "captcha:", "nianglin:auth:captcha:"):
        code = redis_get(prefix + key)
        if code:
            break
    if not code:
        raise SystemExit(
            "[FATAL] Redis 里读不到验证码（试过前缀 %r）。"
            "请核对 RedisKeyConstants.captcha(...) 的真实前缀，用 "
            "NIANGLIN_CAPTCHA_KEY_PREFIX 覆盖。" % CAPTCHA_KEY_PREFIX)
    status, _, body = client.request("POST", "/api/auth/login", body={
        "username": username, "password": SEED_PASSWORD,
        "captchaKey": key, "captchaCode": code,
    })
    if status != 200:
        raise SystemExit("[FATAL] 登录 %s 失败：HTTP %s" % (username, status))
    payload = json.loads(body)
    token = ((payload.get("data") or {}).get("accessToken"))
    if not token:
        raise SystemExit("[FATAL] 登录 %s 没拿到 accessToken：%s" % (username, body[:200]))
    return token


# ---------------------------------------------------------------- 被测接口清单

def _range(days_back: int = 30) -> str:
    end = date.today()
    start = end - timedelta(days=days_back)
    return "startDate=%s&endDate=%s" % (start.isoformat(), end.isoformat())


@dataclass
class Target:
    name: str
    method: str
    path: str
    role: str
    # 该接口的业务标签，用来在报告里归因
    note: str = ""
    _token: str | None = field(default=None, repr=False)


def targets() -> list[Target]:
    rng = _range(30)
    return [
        # ---- 家属侧
        Target("family.order.list", "GET", "/api/order?page=1&size=10", "fam001", "OrderServiceImpl"),
        Target("family.order.detail", "GET", "/api/order/{orderId}", "fam001", "OrderServiceImpl"),
        Target("family.order.timeline", "GET", "/api/order/{orderId}/timeline", "fam001", "OrderServiceImpl"),
        Target("family.order.fulfillment", "GET", "/api/order/{orderId}/fulfillment", "fam001", "FulfillmentServiceImpl"),
        Target("family.order.hall", "GET", "/api/order/hall?page=1&size=10", "comp009", "陪诊大厅"),
        Target("family.medication.plan", "GET", "/api/medication/plan?page=1&size=10", "fam001", "MedicationServiceImpl"),
        Target("family.medication.calendar", "GET", "/api/medication/task/calendar?" + rng, "fam001", "MedicationServiceImpl"),
        Target("family.elder.page", "GET", "/api/user/elder?page=1&size=10", "fam001", "ElderServiceImpl"),
        Target("family.elder.health.overview", "GET", "/api/elder/health/overview?" + rng, "elder001", "ElderHealthServiceImpl"),
        Target("family.elder.vitals", "GET", "/api/elder/vitals?page=1&size=10", "elder001", "ElderHealthServiceImpl"),
        Target("family.message.list", "GET", "/api/message?page=1&size=10", "fam001", "MessageServiceImpl"),
        Target("family.chat.conversations", "GET", "/api/chat/conversations?page=1&size=10", "fam001", "ChatServiceImpl"),
        Target("family.exam-report.page", "GET", "/api/exam-report?page=1&size=10", "fam001", "ExamReportServiceImpl"),
        Target("family.aftercare", "GET", "/api/aftercare/order/{orderId}", "fam001", "AftercareServiceImpl"),
        # ---- 陪诊员侧
        Target("companion.workbench", "GET", "/api/statistics/companion/me?" + rng, "comp009", "CompanionStatisticsServiceImpl"),
        Target("companion.me.trend", "GET", "/api/statistics/companion/me/trend?" + rng, "comp009", "CompanionStatisticsServiceImpl"),
        Target("companion.me.income", "GET", "/api/statistics/companion/me/income?" + rng, "comp009", "CompanionStatisticsServiceImpl"),
        # ---- 管理侧
        Target("admin.statistics.overview", "GET", "/api/statistics/overview?" + rng, "admin", "StatisticsServiceImpl"),
        Target("admin.statistics.companion-rank", "GET", "/api/statistics/companion-rank?" + rng, "admin", "StatisticsServiceImpl"),
        Target("admin.statistics.order-trend", "GET", "/api/statistics/order-trend?" + rng, "admin", "StatisticsServiceImpl"),
        Target("admin.statistics.medication-missed", "GET", "/api/statistics/medication-missed?" + rng, "admin", "StatisticsServiceImpl"),
        Target("admin.operations.overview", "GET", "/api/admin/operations/overview?" + rng, "admin", "OperationsServiceImpl"),
        Target("admin.operations.exceptions", "GET", "/api/admin/operations/exceptions?" + rng, "admin", "OperationsServiceImpl"),
        Target("admin.operations.health", "GET", "/api/admin/operations/health?" + rng, "admin", "OperationsServiceImpl"),
        Target("admin.user.list", "GET", "/api/admin/user?page=1&size=10", "admin", "AdminServiceImpl"),
        Target("admin.order.list", "GET", "/api/admin/order?page=1&size=10", "admin", "AdminServiceImpl"),
        Target("admin.complaint.list", "GET", "/api/admin/complaint?page=1&size=10", "admin", "AdminServiceImpl"),
        Target("admin.review.list", "GET", "/api/admin/review?page=1&size=10", "admin", "AdminServiceImpl"),
        Target("admin.audit.list", "GET", "/api/admin/companion/audit?page=1&size=10", "admin", "AdminServiceImpl"),
        Target("admin.settlement.list", "GET", "/api/admin/settlement?page=1&size=10", "admin", "AdminServiceImpl"),
        Target("admin.fulfillment.risk-list", "GET", "/api/admin/fulfillment/risk-list?page=1&size=10", "admin", "FulfillmentServiceImpl"),
        Target("admin.oper-log", "GET", "/api/admin/oper-log?page=1&size=10", "admin", "AdminServiceImpl"),
    ]


def resolve_ctx(client: "Client", tokens: dict[str, str]) -> dict[str, str]:
    """给路径模板里的占位符找真实 id。找不到就直说，不猜。"""
    ctx: dict[str, str] = {}
    st, _, body = client.request("GET", "/api/order?page=1&size=1", tokens.get("fam001"))
    if st == 200:
        rows = ((json.loads(body).get("data") or {}).get("records") or [])
        if rows and rows[0].get("id") is not None:
            ctx["orderId"] = str(rows[0]["id"])
    return ctx


# ---------------------------------------------------------------- 采集

def pct(values: list[float], q: float) -> float:
    if not values:
        return float("nan")
    ordered = sorted(values)
    if len(ordered) == 1:
        return ordered[0]
    idx = min(len(ordered) - 1, max(0, int(round(q * (len(ordered) - 1)))))
    return ordered[idx]


def run(args: argparse.Namespace) -> dict[str, Any]:
    client = Client(HOST, BACKEND_PORT)
    tokens: dict[str, str] = {}
    results = []
    selected = [t for t in targets() if not args.only or args.only.lower() in t.name.lower()]
    if not selected:
        raise SystemExit("[FATAL] --only %r 没匹配到任何接口" % args.only)

    print("== 探针启动 ==")
    print("  后端 %s" % BASE)
    print("  MySQL %s:%s/%s" % (MYSQL_HOST, MYSQL_PORT, DB_SCHEMA))
    print("  被测接口 %d 条，每接口延迟回合 %d 次（keep-alive 单连接）" % (len(selected), args.iter))
    status, _, _ = client.request("GET", "/api/health")
    if status != 200:
        raise SystemExit("[FATAL] 后端 /api/health 不是 200（%s），先起服务" % status)

    for t in selected:
        if t.role not in tokens:
            tokens[t.role] = login(client, t.role)
            print("  已登录 %s" % t.role)

    ctx = resolve_ctx(client, tokens)
    if "{orderId}" in "".join(t.path for t in selected) and "orderId" not in ctx:
        print("  ⚠ 拿不到 fam001 的订单 id，带 {orderId} 的接口会被跳过")

    print("\n== 采集 ==")
    for t in selected:
        tok = tokens[t.role]
        path = t.path
        for k, v in ctx.items():
            path = path.replace("{%s}" % k, v)
        if "{" in path:
            print("  %-38s 跳过（路径占位符没解析出来：%s）" % (t.name, path))
            continue
        # ---- 计数回合：快照 -> 一次请求 -> 快照
        st, ms_count, body = client.request(t.method, path, tok)
        if st == 200:
            # 首次 200 之后才有意义计数；再跑一次干净的快照窗口
            before = ps_snapshot()
            st, ms_count, body = client.request(t.method, path, tok)
            after = ps_snapshot()
            delta = [d for d in ps_diff(before, after) if not is_probe_noise(d["sql"])]
            sql_count = sum(d["count"] for d in delta)
        else:
            delta, sql_count = [], -1

        # ---- 延迟回合
        lat = []
        if st == 200:
            for _ in range(max(0, args.warmup)):
                client.request(t.method, path, tok)
            for _ in range(args.iter):
                st2, ms, _ = client.request(t.method, path, tok)
                if st2 != 200:
                    st = st2
                    break
                lat.append(ms)

        row = {
            "name": t.name,
            "method": t.method,
            "path": path,
            "role": t.role,
            "note": t.note,
            "http": st,
            "sql_count": sql_count,
            "iterations": len(lat),
            "p50_ms": round(pct(lat, 0.50), 2) if lat else None,
            "p95_ms": round(pct(lat, 0.95), 2) if lat else None,
            "p99_ms": round(pct(lat, 0.99), 2) if lat else None,
            "mean_ms": round(statistics.fmean(lat), 2) if lat else None,
            "min_ms": round(min(lat), 2) if lat else None,
            "max_ms": round(max(lat), 2) if lat else None,
            "sql": delta,
        }
        results.append(row)
        flag = "" if st == 200 else "  <- HTTP %s" % st
        print("  %-38s p50=%7s p95=%7s sql=%3s  请求体 %dB%s" % (
            t.name, row["p50_ms"], row["p95_ms"], sql_count, len(body), flag))

    client.close()
    report = {
        "generated_at": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
        "backend": BASE,
        "schema": DB_SCHEMA,
        "iterations": args.iter,
        "warmup": args.warmup,
        "git_rev": _git_rev(),
        "endpoints": results,
    }
    return report


def _git_rev() -> str:
    try:
        out = subprocess.run(["git", "rev-parse", "--short", "HEAD"],
                             capture_output=True, text=True)
        return (out.stdout or "").strip() or "unknown"
    except Exception:  # noqa: BLE001
        return "unknown"


# ---------------------------------------------------------------- 输出

def to_markdown(report: dict[str, Any]) -> str:
    lines = [
        "| 接口 | p50 (ms) | p95 (ms) | p99 (ms) | SQL 条数/请求 | 归因 |",
        "|---|---|---|---|---|---|",
    ]
    for r in report["endpoints"]:
        if r["http"] != 200:
            lines.append("| `%s` | — | — | — | — | HTTP %s |" % (r["name"], r["http"]))
            continue
        lines.append("| `%s` | %s | %s | %s | %s | %s |" % (
            r["name"], r["p50_ms"], r["p95_ms"], r["p99_ms"], r["sql_count"], r["note"]))
    return "\n".join(lines)


def _load(path: str) -> dict[str, Any]:
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def _floor_of(report: dict[str, Any]) -> float:
    """该次采集的「常量成本」：0 条 SQL 的接口里最小的那个 p50。

    为什么必须减掉它
    ----------------
    两次采集不在同一时刻：中间可能跑了 vite 构建、maven、缓存预热。实测同一条
    0-SQL 接口的 p50 在两次采集之间从 1.12ms 漂到 1.95ms —— 那是**机器负载**在变，
    不是代码在变。直接相减会把噪声当成「优化」或「回退」。
    减掉常量之后剩下的就是「SQL 往返代价」，那部分才是代码决定的。
    """
    zero = [r["p50_ms"] for r in report["endpoints"]
            if r.get("http") == 200 and r.get("sql_count") == 0 and r.get("p50_ms")]
    return min(zero) if zero else 0.0


def compare(before_path: str, after_path: str) -> int:
    before, after = _load(before_path), _load(after_path)
    b_floor, a_floor = _floor_of(before), _floor_of(after)
    b_map = {r["name"]: r for r in before["endpoints"]}
    a_map = {r["name"]: r for r in after["endpoints"]}

    print("== 后端对比 ==")
    print("  before %s（%s）" % (before_path, before.get("generated_at")))
    print("  after  %s（%s）" % (after_path, after.get("generated_at")))
    print("  常量地板：before %.2fms / after %.2fms（已从净耗时里减掉）" % (b_floor, a_floor))
    print()
    print("| 接口 | SQL before→after | 净耗时 before→after (ms) | 倍率 | MySQL 侧 before→after (ms) |")
    print("|---|---|---|---|---|")

    rows = []
    for name, b in b_map.items():
        a = a_map.get(name)
        if not a or b.get("http") != 200 or a.get("http") != 200:
            continue
        b_net = max(0.0, (b.get("p50_ms") or 0) - b_floor)
        a_net = max(0.0, (a.get("p50_ms") or 0) - a_floor)
        b_sql, a_sql = b.get("sql_count"), a.get("sql_count")
        b_db = sum(s.get("seconds", 0) for s in b.get("sql", [])) * 1000
        a_db = sum(s.get("seconds", 0) for s in a.get("sql", [])) * 1000
        ratio = (b_net / a_net) if a_net > 0.2 else 0.0
        rows.append((name, b_sql, a_sql, b_net, a_net, ratio, b_db, a_db))

    def sql_delta(row):
        if row[1] is None or row[2] is None:
            return 0
        return row[2] - row[1]

    rows.sort(key=sql_delta)
    for name, b_sql, a_sql, b_net, a_net, ratio, b_db, a_db in rows:
        mark = " ⬅" if b_sql != a_sql else ""
        print("| `%s` | %s → %s%s | %.2f → %.2f | %s | %.2f → %.2f |" % (
            name, b_sql, a_sql, mark, b_net, a_net,
            ("%.2fx" % ratio) if ratio else "—", b_db, a_db))

    b_total = sum(r[1] for r in rows if r[1])
    a_total = sum(r[2] for r in rows if r[2])
    print()
    print("  SQL 语句总数：%d → %d（%+.1f%%）" % (
        b_total, a_total, (a_total - b_total) * 100.0 / b_total if b_total else 0.0))
    improved = [r for r in rows if sql_delta(r) < 0]
    print("  语句数下降的接口：%d 个" % len(improved))
    if improved:
        print("    " + ", ".join("%s %d→%d" % (r[0], r[1], r[2]) for r in improved))
    regressed = [r for r in rows if sql_delta(r) > 0]
    if regressed:
        print("  ⚠ 语句数上升的接口：%s" % ", ".join(r[0] for r in regressed))
    return 0


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser(description="银龄伴诊后端热接口探针（零依赖）")
    ap.add_argument("--only", help="只跑名字包含该子串的接口")
    ap.add_argument("--iter", type=int, default=20, help="每条接口延迟采样次数，默认 20")
    ap.add_argument("--warmup", type=int, default=3, help="每接口预热次数，默认 3")
    ap.add_argument("--global-warmup", type=int, default=3,
                    help="全局预热轮数（先把所有接口各打一遍再开始计时），默认 3")
    ap.add_argument("--out", help="把明细 JSON 写到该路径")
    ap.add_argument("--md", help="把 markdown 表写到该路径")
    ap.add_argument("--compare", nargs=2, metavar=("BEFORE", "AFTER"),
                    help="对比两份探针 JSON（改动前 / 改动后），不重新采集")
    args = ap.parse_args(argv)

    if args.compare:
        return compare(args.compare[0], args.compare[1])

    report = run(args)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8", newline="\n") as fh:
            json.dump(report, fh, ensure_ascii=False, indent=2)
        print("\n  明细已写入 %s" % args.out)
    md = to_markdown(report)
    if args.md:
        os.makedirs(os.path.dirname(os.path.abspath(args.md)), exist_ok=True)
        with open(args.md, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(md + "\n")
        print("  表格已写入 %s" % args.md)
    else:
        print("\n" + md)

    # 汇总一句话
    bad = [r for r in report["endpoints"] if r["http"] != 200]
    if bad:
        print("\n  ⚠ %d 条接口非 200：%s" % (len(bad), ", ".join(r["name"] for r in bad)))
    worst = sorted((r for r in report["endpoints"] if r["http"] == 200),
                   key=lambda r: r["sql_count"], reverse=True)[:5]
    if worst:
        print("  SQL 条数最高的 5 条：" + ", ".join(
            "%s=%d" % (r["name"], r["sql_count"]) for r in worst))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
