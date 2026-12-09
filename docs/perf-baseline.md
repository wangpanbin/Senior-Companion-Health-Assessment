# 性能基线与测量方法

> 本文件是**「这个仓库现在有多快、以及用什么量的」**的唯一真源。
> 引用任何性能数字前先读这里；不要从别处的表格里抄数字 —— 抄两份必然漂移。
>
> 历史对照（某次优化的前后差值）属于一次性证据，放 `docs/reports/`，不进本文件。

---

## 1 · 为什么需要这份文件

在它出现之前，这个仓库**没有任何性能基线**：没有压测脚本、没有延迟记录、没有产物体积台账。
于是「优化性能」这件事无法验收 —— 改完没人知道快了还是慢了，也就没人能防止下一次提交把它拖回去。

本文件定义三件事：

1. **量什么**（指标口径与可复现的命令）；
2. **现在是多少**（当前基线，由脚本现取后写入）；
3. **天花板在哪**（哪些指标已经到底、为什么，免得下一个人重复撞墙）。

---

## 2 · 后端：热接口延迟与 SQL 条数

### 2.1 工具

| 项 | 内容 |
|---|---|
| 脚本 | `tools/perf/perf_probe.py` |
| 依赖 | 仅标准库 + 本机 `mysql` 客户端（**不新增任何依赖**） |
| 被测范围 | 32 条只读热接口（家属 / 陪诊员 / 老人 / 管理员四个角色各若干） |
| 前置 | 8080 后端在线（`tools/e2e/start-services.ps1`）、MySQL 在线且已注入 `MYSQL_PASSWORD`、Redis 在线 |

```powershell
# 采集一次（iter=20 每条接口采样 20 次，全局预热 3 轮）
python tools/perf/perf_probe.py --iter 20 --out tools/perf/current.json

# 与上一份采集对比（自动扣掉「常量地板」，见 §2.3）
python tools/perf/perf_probe.py --compare tools/perf/baseline.json tools/perf/current.json
```

### 2.2 两个指标，以及为什么只用这两个

| 指标 | 取法 | 为什么可信 |
|---|---|---|
| `p50 / p95 / p99` | 客户端侧 `perf_counter()` 往返计时，**单条 keep-alive 连接** | 就是用户感知到的那个时间 |
| `SQL 条数 / 请求` | `performance_schema.events_statements_summary_by_digest` 在请求前后做差集 | 不装 driver、不改被测代码、不插代理，是数据库自己记的账 |

两处刻意为之、且都是踩过坑才定下来的：

- **必须复用连接**。用 `urllib.request.urlopen` 每请求新建 TCP 时，本机 loopback 光握手就吃掉
  10–15 ms，那个常量比被测接口自己所有 SQL 加起来还大，量出来的是探针的开销而不是应用的。
- **必须全局预热**。刚重启的 JVM 上，同一批接口比同进程第二轮慢 1.6–1.8 倍（含一条 2 语句、
  纯只读、无缓存的接口：4.9 ms → 8.1 ms）。不做全局预热，两次采集的差异里会掺进「谁先跑」。

### 2.3 成本模型（这是本文件最有用的部分）

用基线数据反推出来的关系式，在 32 条接口上误差约 ±10%：

```
p50 ≈ 1.2ms（常量：HTTP + 鉴权 + 序列化） + 1.55ms × 该请求发出的 SELECT 条数 + MySQL 自身执行时间
```

据此得到的结论，比任何单条接口的数字都重要：

- **MySQL 自身执行时间只占很小一部分**。多数接口的 MySQL 侧合计 < 1 ms，个别聚合查询 3–6 ms。
- **每多一条 SQL 往返，就多约 1.55 ms**，而其中约 0.34 ms 是本机 loopback 的真实网络成本
  （实测：`mysql` 原生客户端单连接连打 300 次 `SELECT 1`，扣除进程启动后 0.34 ms/次），
  其余在 JDBC / MyBatis / 连接代理层。
- **所以这个系统上的性能优化，等价于「减少 SQL 往返次数」**。新增一条聚合查询的代价，
  比把一条已有查询优化 30% 大得多。

### 2.4 当前基线

由 `tools/perf/perf_probe.py --iter 20 --global-warmup 3` 现取，原始明细见
`tools/perf/baseline.json`（含每条接口触发的 digest 原文与 MySQL 侧耗时）。

环境：Windows / JDK 21 / MySQL 8.0.42 本机 / `dev` profile / 种子数据
（`medication_task` 1710 行、`companion_order` 101 行、`sys_login_log` 2533 行）。

| 接口 | p50 (ms) | p95 (ms) | SQL 条数/请求 |
|---|---|---|---|
| `admin.settlement.list` | 17.47 | 20.75 | 6 |
| `admin.order.list` | 12.15 | 12.77 | 5 |
| `family.order.list` | 14.77 | 18.12 | 4 |
| `family.elder.health.overview` | 24.6 | 25.6 | 13 |
| `admin.statistics.overview` | 14.6 | 15.3 | 7 |
| `family.chat.conversations` | 10.9 | 11.8 | 6 |
| `admin.operations.exceptions` | 13.4 | 15.9 | 4 |
| `family.aftercare` | 5.5 | 6.1 | 7（含 5 条事务控制语句） |
| `family.medication.plan` | 0.4 | 0.6 | 0 |

其余接口的完整数字一律以 `tools/perf/baseline.json` 为准，本表只列代表项，
避免「文档里一张表 + JSON 一份数据」两处各自漂移。

### 2.5 已知天花板

| 现象 | 证据 | 结论 |
|---|---|---|
| `family.aftercare` 的 7 条「SQL」里有 5 条是 `SET autocommit` / `SET SESSION TRANSACTION READ ONLY` / `COMMIT` | `tools/perf/baseline.json` 的 digest 原文 | 那是 `@Transactional(readOnly = true)` 与连接池复位产生的事务控制语句，单条约 0.1 ms。去掉 `readOnly` 能省约 1.5 ms，代价是丢掉「这个事务只读」的意图声明 —— 不值 |
| `family.elder.health.overview` 13 条语句 | digest 明细：4 条聚合 + 6 个时间线分类各 1 条 + 档案/用户各 1 条 | 每条语句都对应一个**不同**的业务语义，没有重复查询。要降到个位数只能把 6 个分类查询 UNION 化，需要重写 6 个 mapper 且改变空分类的语义 —— 风险大于收益 |
| `admin.statistics.overview` 7 条语句 | 用户总数 / 区间新增 / 角色分布 / 活跃陪诊员 / 平均接单 / 订单状态 / 用药按天 | 语义上可合并为 4 条（省约 5 ms），但合并后会把 `StatisticsServiceTest` 里三条**分别**断言「增长率分母 = 区间开始前用户数」的口径测试压成一条，等于用可测性换 5 ms —— 不换 |
| `companion_profile.user_id` 上的逐行查询 | 该列有 `uk_user_id` 唯一索引；单次查找 MySQL 侧仅 0.1–0.2 ms | 这里的问题从来不是索引，而是**往返次数**。加索引不会让 N+1 变快 |

---

## 3 · 前端：首屏产物体积

### 3.1 工具

| 项 | 内容 |
|---|---|
| 脚本 | `tools/perf/frontend_bundle_probe.py` |
| 口径 | **首屏 JS = `dist/index.html` 里 `<script type="module">` 的入口 chunk + 所有 `rel="modulepreload"` 的 chunk**，raw 与 gzip 两种都记 |
| 为什么这个口径 | Vite 在构建时就把「入口的静态 import 闭包」写进了这两个位置：静态 import 的模块进 `modulepreload`，`() => import()` 的模块不进。所以这个数字**恰好等于首屏必须下载的 JS**，与网络无关、可重复、可做门禁 |

```powershell
python tools/perf/frontend_bundle_probe.py --build                      # 构建后量一次
python tools/perf/frontend_bundle_probe.py --baseline tools/perf/frontend-baseline.json
python tools/perf/frontend_bundle_probe.py --check tools/perf/frontend-baseline.json   # 门禁用
```

不做浏览器实测（FCP / TTI）的原因：本机未安装 Playwright 浏览器，且这两项受机器负载影响大，
不适合作门禁。产物体积是确定性的，适合做门禁；浏览器实测留给人工。

### 3.2 当前基线

| 项 | raw | gzip |
|---|---|---|
| 入口 `index-*.js` | 92.6 KB | 33.0 KB |
| `vue-*.js`（Vue + Router + Pinia） | 113.8 KB | 44.2 KB |
| `element-plus-*.js` | 569.4 KB | 182.0 KB |
| **首屏 JS 合计** | **775.7 KB** | **259.2 KB** |
| 首屏 CSS | 363.5 KB | 49.4 KB |
| 懒加载最大 chunk（ECharts） | 579.8 KB | 196.7 KB（不进首屏） |

基线文件：`tools/perf/frontend-baseline.json`（门禁的比对基准）。

### 3.3 Element Plus 现在是怎么按需引入的

全量注册（`app.use(ElementPlus)` + `import * as ElementPlusIconsVue`）的代价是入口固定
1065 KB，而 `@element-plus/icons-vue` 一共导出 **878** 个图标、实测只用到 34 个。

标准解法是 `unplugin-vue-components`，但它是**新增依赖**，`AGENTS.md` §0.2 不允许。
本仓库改用「代码生成 + 门禁」，链路是三段：

1. `tools/gen_frontend_registrations.py` 扫 `frontend/src` 的模板与脚本，按「宁宽勿窄」的口径
   （标签、`:icon`、整串字符串常量）找出真正用到的组件与图标；
2. 生成 `frontend/src/plugins/element-plus.generated.js`：逐个从
   `element-plus/es/components/<目录>/index.mjs` **深引用**，再 `app.component(...)` 注册；
3. `gate_check.py` 的 `frontend-registrations` 一项重新扫一遍并比对，**漂移即 CI 红**，
   并会直接点名「模板里用到但没注册」的组件 —— 那正是运行时白屏、而构建与单测全绿的那类回退。

两条硬约束，改动前先读：

- **不要从 `element-plus` 主桶 import**。主桶 `es/index.mjs` 在顶层调用了
  `makeInstaller([...全部组件])`，那是副作用调用、Rollup 无法摇掉，只引一个 `ElMessage`
  也会把整包拉进来。工具链已把 44 个文件改写成深引用，`--fix-imports` 可重跑。
- **`vite.config.js` 的 `manualChunks` 必须是函数**。写成对象形式
  `{ elementPlus: ['element-plus'] }` 会把主桶当成 chunk 入口硬拉回依赖图，
  实测让按需引入白做（产物仍是 930 KB）。

---

## 4 · 这道防线现在挂在哪

| 门禁 | 覆盖 | 失败即 |
|---|---|---|
| `gate_check.py --only frontend-registrations` | 模板用到的组件/图标是否都已注册、是否有主桶引用 | 构建无法通过 |
| `gate_check.py --only frontend-bundle` | 首屏 JS（gzip）相对 `tools/perf/frontend-baseline.json` 回退 > 2% | 构建无法通过 |
| `mvn -B verify` | 后端行为不变（含 N+1 归属判定所在模块的单测） | 构建无法通过 |

延迟与 SQL 条数**没有**进 CI 门禁：它们依赖一个跑着的后端 + MySQL，CI 里不稳定。
它们靠的是本文件的基线 + 提测前人工跑一次 `perf_probe.py --compare`。
把不稳定的东西塞进门禁，只会换来「门禁经常红 → 大家都加 `--no-verify`」。
