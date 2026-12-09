# 性能优化 · 第一轮（2026-12-08）

> **这是一份一次性证据，不是现状真源。** 现状基线见 [`docs/perf-baseline.md`](../perf-baseline.md)；
> 文中的前后数字是**当时**在同一台机器上测出来的，环境变了就不该再拿来比。

## 0 · 这次要解决的是什么

起因是一条没有任何验收标准的诉求：「优化性能，别影响业务逻辑」。
在没有基线的仓库里，这句话等于「随便改改然后说快了」。所以这一轮先把**可量的东西**立起来，
再动刀，并且把「不再变慢」交给机器守。

三档目标与最终落点：

| 目标 | 原定 | 实际 | 差在哪 |
|---|---|---|---|
| 热接口 p95 | ≥ 5× | 三个 N+1 接口 **1.6×**（p95 −35% ~ −39%） | 成本模型算下来 5× 需要把语句数压到 ≤2.6 条，见 §4 |
| SQL 条数 | N+1 → 0 | 三条接口 15→6 / 11→5 / 8→4，全量 129 → 110 | 达成 |
| 首屏 JS | ≥ −50% | **−39.0% raw / −37.0% gzip** | 剩下的全是 Element Plus 组件本体，见 §4 |

---

## 1 · 先立靶

新增两个零依赖探针（只写标准库，未新增任何依赖）：

- `tools/perf/perf_probe.py` —— 32 条热接口的 p50/p95/p99 + **每请求 SQL 条数**；
  SQL 条数取 `performance_schema.events_statements_summary_by_digest` 的前后差集，
  不装 driver、不改被测代码。
- `tools/perf/frontend_bundle_probe.py` —— 首屏 JS 的 raw/gzip 体积（口径见
  [`docs/perf-baseline.md`](../perf-baseline.md) §3.1）。

两个探针各自都踩到过一个**会把结论带偏**的坑，修法和原因写进了代码注释：

1. 用 `urllib` 每请求新建连接时，本机 loopback 的握手常量（10–15 ms）比被测接口所有 SQL
   加起来还大 —— 量到的是探针自己。改成单条 keep-alive 连接后，常量降到 1.1 ms。
2. 不加全局预热时，冷 JVM 上整批接口慢 1.6–1.8 倍（含一条 2 语句的纯只读接口 4.9 → 8.1 ms）。
   第一次「改后」采集就是因为这个，差点把噪声当成回退。现在默认 `--global-warmup 3`。

由此得到的成本模型（决定了后面所有取舍）：

```
p50 ≈ 1.2ms + 1.55ms × SELECT 条数 + MySQL 自身执行时间
```

---

## 2 · 改了什么

### 2.1 `OrderView.Batch` 的 N+1（唯一一处被复制 N 次的查询）

`backend/src/main/java/org/company/nianglin/service/support/order/OrderView.java`

改前：每渲染一行订单就发一条
`SELECT ... FROM companion_profile WHERE deleted=0 AND user_id=? ORDER BY id ASC LIMIT 1`。
一页 10 行 = 10 次往返。讽刺的是同一个类里 `sys_user` 已经是批量取的，
注释还写着「N+1 收敛成 2」—— 只有 `companion_profile` 这一半没做完。

改后：与既有的 `userNames()` 同构，第一次取名字时用一条 `IN (...)` 把整页档案取完。
语义逐字对齐：仍按 `id ASC` 取该用户**最早**一条档案（用 `containsKey` 而非 `putIfAbsent`，
因为 `real_name` 为 `null` 时也要占位，否则会被后一条覆盖）。

影响面（一次改动、四处受益）：家属订单列表、后台订单列表、结算列表、履约风险列表、导出。

| 接口 | p50 | p95 | SQL 条数 |
|---|---|---|---|
| `admin.settlement.list` | 26.77 → 17.47 ms | 31.91 → 20.75 ms | 15 → 6 |
| `admin.order.list` | 18.68 → 12.15 ms | 21.08 → 12.77 ms | 11 → 5 |
| `family.order.list` | 21.95 → 14.77 ms | 25.81 → 18.12 ms | 8 → 4 |
| 全量 32 条合计 | — | — | 129 → 110（−14.7%） |

### 2.2 `medication_task` 缺 plan_time 范围索引

`backend/sql/V26__perf_indexes.sql`（只加索引，不改列、不碰数据）

四条聚合查询长这样：`FROM medication_task WHERE deleted=0 AND plan_time BETWEEN ? AND ?`，
而建表时给的四个索引**没有一个首列能让 plan_time 的范围条件用上**
（`uk_plan_time(plan_id, plan_time)` 的 plan_time 在第 2 列，
`idx_status_plan_time` 首列是 status，`idx_plan_date` 查的列名都不一样）。
EXPLAIN 实测：`type=ALL / possible_keys=NULL / rows=1710 / Using where`，每次聚合全表扫。

加 `idx_deleted_plan_time (deleted, plan_time)` 之后：`type=range / key=idx_deleted_plan_time / rows=1`。

隔离基准（同一进程内每批 25 次查询 × 3 批取均值，绕开端到端噪声）：

| 查询 | 改前 | 改后 | 变化 |
|---|---|---|---|
| 漏服任务 × 订单 JOIN（`operations/exceptions`） | 3.41 ms | 2.73 ms | −20% |
| 三桶聚合 + 按天聚合（`statistics/overview`、`medication-missed`） | 2.40 ms | 1.69 ms | −30% |

### 2.3 前端首屏：Element Plus 按需注册

`frontend/src/main.js` + `frontend/src/plugins/element-plus.generated.js`（**生成物，勿手改**）
+ `frontend/vite.config.js` + `tools/gen_frontend_registrations.py`（生成器）

改前三件事各自贡献了一份体积：

1. `app.use(ElementPlus)` —— 主桶；
2. `import * as ElementPlusIconsVue` —— 把 **878** 个图标全注册（实测只用到 34 个）；
3. `manualChunks: { elementPlus: ['element-plus'] }` —— 对象形式把主桶当成 chunk 入口硬拉回依赖图。

改后：模板扫出实际用到的 44 个组件 / 34 个图标，逐个从
`element-plus/es/components/<目录>/index.mjs` 深引用再注册；44 个文件里
`import { ElMessage } from 'element-plus'` 全部改写成深引用（主桶的顶层
`makeInstaller([...])` 是副作用调用，只要有一个文件走主桶，整包就会回来）；
`manualChunks` 改成按路径归类的函数。

| 项 | 改前 | 改后 | 变化 |
|---|---|---|---|
| 首屏 JS raw | 1271.8 KB | 775.7 KB | **−39.0%** |
| 首屏 JS gzip | 411.1 KB | 259.2 KB | **−37.0%** |
| `element-plus` chunk | 1064.6 KB | 569.4 KB | −46.5% |
| 全部 JS chunk 合计 | 2498.8 KB | 2003.4 KB | −19.8% |

### 2.4 把「不再变慢」交给机器

`tools/ai_flow/gate_check.py` 新增两项门禁（`--only` 可选值）：

- `frontend-registrations`：重新扫模板并与生成物比对。做负向测试确认它会红
  （删掉 `ElDatePicker` 的注册行后，门禁直接点名「模板里用到但没注册（会运行时解析失败）：ElDatePicker」）。
- `frontend-bundle`：首屏 JS gzip 相对 `tools/perf/frontend-baseline.json` 回退 > 2% 即红；
  `dist/` 不存在时**跳过而不是判红**（没构建过不代表回退）。

---

## 3 · 撤回清单（试过、有数字、但因为代价而放弃）

这一节比 §2 更有用：它记录了「为什么没做」，免得下一个人重新撞一遍。

| 尝试 | 数字 | 撤回原因 |
|---|---|---|
| 关掉 dev 的 `mybatis-plus.configuration.log-impl: StdOutImpl`（每语句连结果集同步打印） | 每语句仅省约 0.13 ms；端到端无可测差异 | 那 1.55 ms/语句的成本不在日志上，而在 JDBC/MyBatis/往返。关掉只会让下次排障少一条线索 |
| 把 `admin.statistics.overview` 的 7 条查询合并成 4 条（用户三口径合一、陪诊员两口径合一） | 约省 5 ms / 该接口 | `StatisticsServiceTest` 用三条**分别**的断言锁住「增长率分母 = 区间开始前用户数」这条口径。合并后三条断言压成一条，等于用可测性换 5 ms |
| 把 `ElDatePicker` / `ElTimePicker` 改成 `defineAsyncComponent` 异步注册 | 首屏再省约 29 KB gzip | 让所有日期/时间选择器的首帧闪空。这是用户可见的体验回退，不是性能优化 |
| 按组件深引用 Element Plus 的 CSS（`.../components/<x>/style/css.mjs`） | 首屏 CSS gzip 49.4 KB 中可省约 30 KB | 本机没有可用的浏览器做视觉回归，漏一个组件样式就是 104 个页面里某个角落悄悄错位。CSS 体积也不是瓶颈（JS 才是） |
| 给读路径统一加 `@Transactional(readOnly = true)` 省下每语句的连接借还 | 每语句约省 0.7 ms | 但事务本身会多出 `SET autocommit` / `SET SESSION TRANSACTION` 等 4 条往返（约 1.4 ms），净收益只在 ≥3 条语句时才为正；换来的是「读接口也开事务」的语义负担 |
| 每行订单都 `selectById` 查陪诊员档案 → 改成一次批量 | 已采纳，见 §2.1 | —— |

---

## 4 · 诚实的天花板：为什么没到 5×

成本模型给了硬约束：`p50 ≈ 1.2 + 1.55 × 语句数`。

- `admin.settlement.list` 改后是 6 条语句，p50 17.5 ms。要 5×（≤3.5 ms）就得压到
  **≤1.5 条语句** —— 而这条接口至少要：分页计数 + 分页数据 + 老人档案 + 家属姓名 +
  陪诊员姓名 + 投诉标记，共 6 件事。要再压下去只有两条路：
  ① 写一个宽表读模型（CQRS），把一个业务事实复制两份存储；
  ② 让 MySQL 用 `UNION ALL` 一次返回多个结果集。
  前者是新的架构层，后者会把这 6 个语义焊进一条 SQL。两者都超出「不影响现有业务逻辑」的授权范围。
- 首屏 JS 再往 −50% 走，只剩「异步注册重型组件」一条路（换来首帧闪空，已列在 §3 撤回清单）。
  Vue + Router + Pinia 那 113.8 KB 是框架本体，动不了。

所以这一轮的结论是：**在「不改架构、不牺牲体验、不动可测性」三条约束下，
已经到天花板**。要继续往下走，需要产品侧先决定拿什么去换 —— 那已经不是一个性能工单能决定的事了。

## 5 · 复现

```powershell
# 后端（需要 8080 在线 + MySQL + Redis）
.\tools\e2e\start-services.ps1
python tools/perf/perf_probe.py --iter 20 --global-warmup 3 --out tools/perf/current.json
python tools/perf/perf_probe.py --compare tools/perf/baseline.json tools/perf/current.json

# 前端
python tools/perf/frontend_bundle_probe.py --build --check tools/perf/frontend-baseline.json

# 门禁
python tools/ai_flow/gate_check.py --only frontend-registrations,frontend-bundle
```
