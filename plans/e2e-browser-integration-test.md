# 前后端联调实测 · ego lite 真浏览器（执行计划）

> 目标：用 ego lite 真浏览器把四角色主链路走一遍，重点验证工作区未提交的「打卡跳过非必填节点」改动；
> 途中发现错误就**在同一个工作区**修掉并复验同一条链路。
> 约束：**不开新分支、不提交**（你已确认）。

---

## 1 · Context

当前分支 `bugfix/companion-checkin-skip`，工作区有 3 个未提交改动：

| 文件 | 改动 |
|---|---|
| `frontend/src/api/execution.js` | `reportLocation` 加 `silentCodes: [4004, 4005]` |
| `frontend/src/utils/request.js` | 新增 `isSilentCode()`：命中的业务码只 reject、不弹全局 toast |
| `frontend/src/views/companion/execute.vue` | 非必填节点「跳过这一格」+ `doSkip()` 二次确认 + `doCheckin(targetNode)` in-flight 锁 |

要回答的问题：这些改动在真实浏览器 + 真实后端下是否成立，且没有把别的主链路弄坏。

## 2 · 环境与基线（已实测，非假设）

| 项 | 现状 |
|---|---|
| 后端 8080 | 在跑，`/api/health` = UP（dev）；监听进程含 `nianglin` |
| 前端 5141 | 在跑（vite）；`GET /login` 200，`/api/health` 代理通 |
| AI 助手 8081 | **未启动**（l0 闸门 8/10）。本计划第一步起它（基础模式，不配 LLM） |
| MySQL / Redis | 在跑；`redis-cli ping` = PONG；`MYSQL_PASSWORD` 已设置 |
| 登录 | 强制图形验证码；明文在 Redis `captcha:<key>`（TTL 300s，一次性消费）。验证过：`GET /api/auth/captcha` → `redis-cli GET captcha:<key>` 返回 4 位明文 |
| 种子口令 | 默认 `Nl@123456`（`VITE_DEMO_PASSWORD` 同值，环境变量未覆盖） |
| 数据污染 | `companion_order` 14 PENDING（种子 6）；id 已到 9010197；`internal_message` MAX(id) 9908213；fam001 现绑定 2 位老人（401 + 9902，9902 是历史测试产物） |

> ⚠️ 所以断言一律**跑前现取**（selenium 前的 DB 快照 / 接口返回），不要套用文档里的种子基线数字。

## 3 · 已确认的代码事实

- **服务端打卡规则**（`ExecutionServiceImpl.checkin()`）：同节点重复 → `4002`；`node.sort <= maxSort` → PARAM_ERROR「打卡顺序不能回退」；**跨节点前进是允许的** → 前端「跳过 = 直接打下一节点」成立。
- 打卡**必须有合法经纬度**，且需在 SKU 阈值内（`service_sku.checkin_max_distance_meters`，ESCORT=2000、代办类=5000）；订单无坐标则跳过距离校验并打 WARN。
- **必填节点来自 SKU**：`service_sku.required_nodes`
  - 1 ESCORT 全程陪诊：`DEPART,ARRIVE,IN_CONSULT,LEAVE,FINISH`（**TAKE_MEDICINE 不在内**）
  - 4/5/6 代办类：`DEPART,ARRIVE,FINISH`
- 前端 `skipTargetNode` 的守卫：`requiredNodeSet.size === 0`（历史订单 / `service_sku_id IS NULL`）时**不提供跳过**。order 1007 (`service_sku_id=NULL`) 因此没有跳过按钮 —— 拿它测跳过会得到假红。
- 打卡页定位来自 `navigator.geolocation.getCurrentPosition()`，没定位就**前端先拦**（"尚未获取到定位"）。ego lite 必须用 CDP 覆盖定位 + 授权，否则必假红。
- `tools/e2e/fixture.py` 的 `WHITELIST` 只含订单 `1001,1007,1019,1031`；**新建订单全字段都在水位之上 → restore 能整行删除**，而 `9010114` 这类非白名单老订单的**状态列改动不会被回滚**（这是回滚口径的缺口，见 §6 决定）。

## 4 · 关键工具做法（ego lite 侧，复用既有 E2E 逻辑）

1. **登录（验证码旁路）**：ego 脚本里没有 Playwright 的 `page.route`，改成两段式 ——
   在页面里注入 XHR/fetch 钩子 → 点验证码图触发刷新 → 读 `window.__ck`（captchaKey）→
   ego 脚本用 `node:child_process` 直接跑 `redis-cli GET captcha:<key>` 拿明文 → 填表提交。
   （等价于 `frontend/e2e/fixtures/login.js` + `captcha.js` 的做法。）
2. **定位**：`page.cdp('Emulation.setGeolocationOverride', {latitude, longitude, accuracy})` +
   `task.cdp('Browser.grantPermissions', {permissions:['geolocation']})`，坐标取**订单自身的经纬度**（距离 0，稳过阈值）。
3. **反假绿**：每个角色切换前清 `localStorage` / `sessionStorage` 的 `nianglin_*`（历史踩过「8 张 admin 截图全是老人端」）。
4. **判据**：每条链路一条可观测断言 —— 页面文本/URL + 真实 `GET /api/...` 返回 + DB 行变化（`order_checkin` / `order_status_log` / `internal_message`）。
5. 截图落 `reports/e2e/screenshots/`（gitignore 内），不污染仓库。

## 5 · 测试矩阵（四角色主链路）

账号：`admin`(1) / `fam001`(101) / `comp001`(301) / `elder001`(201→elder 401)；辅助 `comp025`(325, 资质 PENDING)。

| # | 角色 | 链路 | 断言 |
|---|---|---|---|
| 1 | FAMILY | `/login` 角色卡 → `/family/home` | 登录后落到 `/family/home`；顶部老人摘要来自真实接口 |
| 2 | FAMILY | 下单三步 `/family/order/step1→2→3`（选老人 401 + **代取药** SKU + 医院 + 未来时段） | 报价接口返回的价格 = step3 展示价；DB 新增 1 条 `PENDING` 订单且 `service_sku_id=5` |
| 3 | FAMILY | `/family/order` 列表 + `/family/order/:id` 详情 | 新订单可见；详情页地图/距离为文字降级（无 AK）不报错 |
| 4 | FAMILY | `/family/medication`、`/family/health`、`/family/elder/401/health` | 用药三桶计数与接口一致；健康时间线不空 |
| 5 | FAMILY | `/family/assistant` | 起 8081 后：正常答 FAQ（带 source/anchor）；医疗建议类输入被拒答；不配 LLM 时 `degraded=true` |
| 6 | COMPANION | `/companion/hall` 接第 2 步新建的订单 | 接单后 DB：`status=ACCEPTED`、`companion_id=301`；`order_status_log` 新增 1 行 |
| 7 | COMPANION | `/companion/execute/:id`：刷新定位 → 开始服务 → 打卡 DEPART/ARRIVE/IN_CONSULT | 每步 1 条 `order_checkin`；`progress.nextNode` 前移；3 秒内出现打卡成功通知 |
| 8 | COMPANION | **跳过**：nextNode=`TAKE_MEDICINE`（非必填）→ 出现跳过按钮 → 确认框 → 打卡 `LEAVE` | 只新增 1 条 `order_checkin`（node=LEAVE，无 TAKE_MEDICINE）；`nextNode` 变 `FINISH`；全程**没有**红色错误 toast |
| 9 | COMPANION | 位置共享开关 + 停留 30s 观察 | 4004/4005 不再弹 toast（本轮 silentCodes 的直接判据）；`companion_track` 抽稀有写入 |
| 10 | COMPANION | `/companion/income`、`/companion/reviews` | 数据非空、金额格式与接口一致 |
| 11 | ELDER | `/elder/home`、`/elder/medication`、`/elder/message`、`/elder/health` | 写入口不存在；直接打写接口返回 403（用当前 token 打一次验证服务端强校验） |
| 12 | ADMIN | `/admin/dashboard`、`/admin/order`、`/admin/companion-audit`（通过 comp025 资质） | 看板指标与接口一致；审核后 `companion_profile.audit_status=APPROVED` + `admin_oper_log` 新增 1 行 |
| 13 | ADMIN | `/admin/fulfillment`、`/admin/review-audit`、`/admin/operations`（只读为主） | 列表有数据、分页与筛选可用 |

> 时间允许再加：FAMILY 评价（订单 1019/1031 已完成）+ 订单聊天（`/chat/:orderId`）双端各发一条。
> 优先级：1–12 必做，13 与其后按剩余时间。

## 6 · 本轮已锁定的四个口径（你已确认）

| 决策 | 结论 |
|---|---|
| 靶子订单 | **新建订单跑全链路**：fam001 下「代取药」(SKU 5) 单 → comp001 接单 → 开始服务 → DEPART/ARRIVE → nextNode=`IN_CONSULT`(非必填) → 跳过 → `TAKE_MEDICINE`。全程新行都在 fixture 水位之上，restore 能删干净 |
| 「跳过」口径 | **按 ADR-0025 现状验证**，不重写产品；代码不符 ADR 才算 bug |
| 修复边界 | **只修现有代码**：不新增 HTTP 接口、不改 ADR、不引依赖；改后端则跑 `mvn -B verify` |
| 产物 | 结果写回复正文 + `reports/e2e/`（gitignore）；**不写 `docs/reports/`**，不跑 check_docs |

### 6.1 新建订单能出现在接单大厅的前置条件（已核对代码）

`OrderServiceImpl.hall()` 的筛选：`status=PENDING` + `companion_id IS NULL` + **`visit_time > now()`**。
所以 step2 必须选**未来日期**（日期条 = 今天 + 6 天），否则 comp001 看不到单，会被误判成「接单坏了」。
`hall-candidate-limit=500`，现有 14 条 PENDING 不会触发截断。

> 附带已知现象：订单 `1001` 的 `visit_time=2026-08-21` 已过，**本来就不在大厅里** —— 不是 bug。

## 7 · Files to modify

- 待被测（不改）：`execute.vue` / `request.js` / `execution.js`
- 修复阶段按实际落点（本轮不预先假设；任何修复都留在工作区、不提交）
- 新增产物：`reports/e2e/**`（gitignore，含截图与脚本）
- **Plan 收尾时**：把缺陷清单与复验结果写进回复正文；是否另外落 `docs/reports/` 再定

## 8 · Reuse

| 资产 | 用途 |
|---|---|
| `frontend/e2e/fixtures/{login,captcha}.js` | 验证码旁路与登录步骤的既有逻辑 |
| `frontend/e2e/helpers/accounts.js` | 账号 / 口令 / 角色主页常量 |
| `tools/e2e/l0_identity_gate.py` | 端口身份闸门（含 8081，必须先 10/10） |
| `tools/e2e/fixture.py` | snapshot / restore / verify |
| `docs/agents/FRONTEND_CONTRACT.md` §10.7 / §12.1 | 账号口径与「换账号不清存储」的假绿教训 |

## 9 · Steps

- [x] S1 闸门：起 8081（`python -m uvicorn app.main:app --host 127.0.0.1 --port 8081`，基础模式）→ `l0_identity_gate.py` 必须 10/10
- [x] S2 基线：`fixture.py snapshot`；记录 `companion_order` / `order_checkin` / `internal_message` / `admin_oper_log` 水位，与 fam001 现有绑定老人列表（已知 401 + 9902 这两位）
- [x] S3 ego lite 登录 4 角色（每个角色清存储后再登录，截图留存）
- [x] S4 FAMILY：下单三步 → 列表/详情 → 用药/健康 → 助手
- [x] S5 COMPANION：接单 → 开始服务 → 三次打卡 → **跳过** → 位置共享 30s → 收入/评价
- [x] S6 ELDER 只读断言（含直接打写接口验 403）
- [x] S7 ADMIN：看板 / 订单 / 资质审核 / 履约 / 评价巡查
- [x] S8 逐条判定 → 有缺陷就最小修复 → 复验同一条链路（**不提交**）
- [x] S9 收尾：`fixture.py restore` + `verify`；若改过前端代码跑 `pnpm run lint:check`（必要时 `pnpm run test`）；改过后端才跑 `mvn -B verify`
- [x] S10 输出：链路结果表 + 缺陷清单（文件:行/复现/期望-实际）+ 改动清单 + 回滚是否干净

## 10 · Verification

- 每条断言的证据类型（页面文本 / 接口 JSON / DB 行）在回复里逐条标注，缺证据的判「未验证」而不是「通过」。
- 回滚判据：`fixture.py verify` 退出码 0；订单 1001/1007/1019/1031 行数与列值回到跑前。
- 高危信号一律红：`console` 报错、NS_ERROR、401/403 非预期、`degraded` 与 LLM 配置矛盾、`localStorage` 出现证件号。

## 11 · 关键链路的详细判据（本轮重点：跳过）

新建订单（代取药，`required_nodes=DEPART,ARRIVE,FINISH`）的节点顺序：

```
DEPART(1) → ARRIVE(2) → IN_CONSULT(3) → TAKE_MEDICINE(4) → LEAVE(5) → FINISH(6)
                            ↑ 非必填，nextNode 到它时应出现「跳过这一格」
```

| 步 | 操作 | 断言 |
|---|---|---|
| a | 刷新定位（CDP 覆盖到订单经纬度） | 页面出现「经度 … · 纬度 …」，无「无法获取定位」提示 |
| b | 开始服务 | DB `status=IN_SERVICE`、`start_time` 非空；`order_status_log` +1 |
| c | 打卡 DEPART / ARRIVE | 每步 `order_checkin` +1；进度条当前格前移 |
| d | 观察下一格 = 取药（非必填） | 主按钮旁出现「跳过这一格，直接打卡「就诊中」」；卡片文案为「这一格不是必填，可以跳过」 |
| e | 点跳过 → 取消 | **不发请求**（请求计数不变），无新增 `order_checkin` |
| f | 点跳过 → 确认 | 仅 +1 条 `order_checkin`（`node=IN_CONSULT`，**没有** `TAKE_MEDICINE`）；`progress.nextNode=FINISH`；无红色 error toast |
| g | 反向：下一格是必填时（DEPART/ARRIVE/FINISH） | **不出现**跳过按钮 |
| h | 反向：`service_sku_id` 为空的订单（1007） | **不出现**跳过按钮（口径不明时不替陪诊员跳格） |
| i | `silentCodes` | 停留 30s 观察位置上报：4004/4005 不弹红 toast；`companion_track` 只按抽稀写入 |

## 12 · 风险与预案

| 风险 | 预案 |
|---|---|
| 验证码钩子拿不到 captchaKey | 退化为「`redis-cli --scan --pattern 'captcha:*'` + TTL 最接近 300」的兜底；仍不行就截图识码 |
| geolocation 覆盖无效 | 用 CDP `Emulation.setGeolocationOverride` 后 `reload()` 再操作；仍不行则改用 `page.evaluate` 打桩 `navigator.geolocation`（只在验证环境，不进仓库） |
| 新建订单在接单大厅看不到 | 回落到 `9010114`（SKU=ESCORT、已由 comp001 接单、无打卡记录），跑完手工回滚该行 |
| 下单/接单链路本身坏了（发现 bug） | 这属于本轮要发现的问题：先修，再继续 |
| 8081 起不来（依赖缺失） | 只验「助手不可用 → 后端兜底 FAQ / 10002」降级路径，并在结果里标注助手页未全验 |
