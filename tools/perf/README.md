# tools/perf —— 性能探针（零新增依赖）

这两个脚本回答一个在此之前无法回答的问题：**「这个仓库现在有多快」**。
口径、当前基线与已知天花板写在 [`docs/perf-baseline.md`](../../docs/perf-baseline.md)，
本文件只讲怎么跑。

两个脚本都只用 Python 标准库；`perf_probe.py` 另外调用本机的 `mysql` 命令行客户端。
**没有为了它们往 `pom.xml` / `package.json` / `requirements.txt` 里加任何东西**
（`AGENTS.md` §0.2）。

---

## `perf_probe.py` —— 后端热接口

```powershell
# 前置：MySQL 在跑；Redis 在跑（登录取验证码要读它）；8080 后端在线
.\tools\e2e\start-services.ps1

python tools/perf/perf_probe.py --iter 20 --out tools/perf/current.json
python tools/perf/perf_probe.py --only order          # 只跑名字含 order 的
python tools/perf/perf_probe.py --compare tools/perf/baseline.json tools/perf/current.json
```

输出：每条接口的 `p50 / p95 / p99`、**每请求 SQL 条数**、以及该请求触发的 digest 明细。

### 三个必须知道的坑（都写在代码注释里了，这里再提一次）

1. **必须复用连接。** 每请求新建 TCP 时，本机 loopback 的握手常量（10–15 ms）
   比被测接口所有 SQL 加起来还大 —— 量到的是探针自己。
2. **必须全局预热**（默认 `--global-warmup 3`）。冷 JVM 上整批接口慢 1.6–1.8 倍。
3. **对比时看「净耗时」而不是绝对毫秒。** 两次采集不在同一时刻，`--compare` 会自动减掉
   各自的「常量地板」（0 条 SQL 的接口里最小的 p50），剩下的才是代码决定的。

### SQL 条数是可信的

取 `performance_schema.events_statements_summary_by_digest` 在「请求前 / 请求后」两张快照的差集。
不装 driver、不改被测代码、不插代理。探针自身产生的语句（快照查询本身、
连接初始化时的 `SELECT @@version_comment`）会被过滤掉，不计入业务 SQL。

---

## `frontend_bundle_probe.py` —— 首屏产物体积

```powershell
python tools/perf/frontend_bundle_probe.py                                  # 读现有 dist
python tools/perf/frontend_bundle_probe.py --build                          # 先 pnpm run build
python tools/perf/frontend_bundle_probe.py --baseline tools/perf/frontend-baseline.json
python tools/perf/frontend_bundle_probe.py --check tools/perf/frontend-baseline.json
```

口径：**首屏 JS = `dist/index.html` 里 `<script type="module">` 的入口 chunk
+ 所有 `rel="modulepreload"` 的 chunk**，raw 与 gzip 都记。
这是 Vite 自己写出的「入口静态 import 闭包」，所以它恰好等于首屏必须下载的 JS，
与网络无关、可重复、可做门禁。

`--check` 的退出码供 `tools/ai_flow/gate_check.py --only frontend-bundle` 使用；
`dist/` 不存在时它**跳过而不是判红**（没构建过不代表回退）。

---

## 文件

| 文件 | 是什么 | 入库 |
|---|---|---|
| `baseline.json` | 后端的**基线**明细（含每条接口的 digest 原文与 MySQL 侧耗时） | ✅ 必须 |
| `baseline.table.md` | 上一行的人类可读版（markdown 表） | ✅ |
| `frontend-baseline.json` | 首屏体积门禁的比对基准 | ✅ 必须 |
| `after.json`、`after*.table.md`、`current.json` | 每次跑就变的一次性采集结果 | ❌ 已 gitignore |

基线文件也是脚本产物，**不要手改**；数字更新靠重跑脚本 + 显式提交，不靠编辑文件。
更新后端基线时记得把 `docs/perf-baseline.md` §2.4 的表同步成新数字 ——
那一处是本文件的引用源，漏了就成了两张各自漂移的表。
