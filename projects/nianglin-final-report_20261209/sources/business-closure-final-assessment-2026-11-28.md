# 银龄伴诊 · 核心功能梳理与业务闭环缺口最终评估

| 项 | 内容 |
|---|---|
| 文档性质 | 功能地图梳理 + 业务闭环缺口评估 + 修改意见（**最终合并版**） |
| 基线 | `HEAD = 576efdf`（2026-11-27），工作区干净（`git status` 0 行） |
| 取证方式 | README → PRD → `docs/api/` → 后端 `service` / `controller` / `task` → 前端 `routes` / `views` → 迁移脚本，逐层交叉核对；**未连库、未启服务**，并发与脏数据相关判断均为静态推导 |
| 评审过程 | ① 本机梳理出 12 条新缺口（N1–N12）并复核上一轮 7 条阻塞项；② 草稿提交 **MiniMax Code（MiniMax-M3）** 独立交叉评审，评审方全程回代码取证、逐条给行号；③ 双方分歧逐条对齐后合并成本文 |
| 定级口径 | **P0 阻塞**＝用户可见的业务断裂 / 数据不可信 / 不可恢复的卡死；**P1 严重**＝闭环缺口但已落库数据不受损；**P2 一般**＝口径漂移、展示不一致；**DOC**＝文档与实现不符（答辩风险） |
| 统计 | P0 **9** · P1 **6** · P2 **5** · DOC **5**（共 25 条，其中 7 条为上一轮遗留、18 条为本轮新增） |

> **两轮评审的一致结论**：`OrderStatus` + `OrderTransitionService` 这一层（单一入口、`canTransitTo` 唯一调用点、乐观锁、终态封闭、风险同条 UPDATE 收敛）是全项目质量最高的部分，**本文 25 条没有一条污染它**。所有问题都出在状态机的**管辖范围之外**——旁路写业务事实、文档承诺未落地、口径三处分裂。这一点应在答辩时作为「架构分层做得对」的加分项讲，而不是当短板。

---

# 第一篇 · 项目定位与核心功能地图

## 1. 定位（承接 README / PRD §1）

**一句话**：让不会用手机的老人，也能有人陪着把病看好。

不做诊断、不碰在线支付、不做自由 IM——做老年人就医场景的「协同操作系统」：把家属、陪诊员、平台运营用一套**轻量状态机 + 数据契约**接起来，让 60+ 群体的就医路径不再依赖某一个「会弄手机的家属」。

四条角色价值（PRD §3）：

| 角色 | 一句话价值 | 系统里的体现 |
|---|---|---|
| 老人 ELDER | 不用学新东西也能把病看好 | **全平台只读**（`ElderReadOnlyInterceptor` 写操作一律 403） |
| 家属 FAMILY | 出差也能看到父母挂了什么号、医生说了什么、药有没有吃 | 下单 / 绑老人 / 看进度 / 代确认服药 / 评价 / 投诉 |
| 陪诊员 COMPANION | 接单稳定、凭证齐全、评价公正、纠纷可申诉 | 抢单 / 6 节点打卡 / 录费用 / 被评价 / 申诉 |
| 平台 ADMIN | 数据可看、纠纷可调、过程可追溯 | 资质审核 / 封禁 / 仲裁 / 结算核定 / 统计导出 |

三条不可逾越的合规红线（README「合规约束」）：**不做诊断开药方**（词表拦截 `ComplianceCheckUtil`）、**隐私最小化**（`MaskUtil` + 身份证 AES + localStorage 禁写敏感项）、**一期不做在线支付/地图导航/IM**（已按 ADR-0011 / ADR-0022 有限放开 IM 与地图，**支付红线不变**）。

## 2. 已交付能力全景（21 个 Controller / 约 150 个端点 / 29 张表）

| 域 | 模块 | 核心能力 | 端点归属 |
|---|---|---|---|
| 骨架 | M0/M1 | 统一响应 `Result<T>`、全局异常、Knife4j、Flyway 29 表 | `HealthController` |
| 认证 | M2 | 4 角色 JWT（access/refresh）、BCrypt、图形验证码、`jti` 黑名单、登录失败锁定、短信验证码找回密码 | `AuthController` |
| 档案 | M3 | 老人档案（身份证加密）、家属绑定（唯一主要家属）、陪诊员资质申请与审核、接单状态开关 | `UserController` / `ElderController` |
| 订单 | M4 | 5 状态 + 2 终态状态机、乐观锁抢单、拒单留痕、时间线、费用明细、催单、候选推荐 | `OrderController` |
| 执行 | M5 | 6 节点打卡（不可回退）、2000m 距离校验、轨迹点、实时位置（ADR-0022）、STOMP 进度推送 | `ExecutionController` |
| 用药 | M6 | 药品字典、用药计划 CRUD、每日 07:00 生成任务、30min 漏服扫描、三级提醒升级、站内信 + 短信双通道 | `MedicationController` |
| 评价投诉 | M7 + E4 | 一单一评、1–5 星 + 标签、回复、评分聚合、申诉、管理员裁定无效 | `ReviewController` / `ComplaintController` |
| 站内信 | M8 | 模板消息、SSE 未读推送、通知偏好、已读/删除 | `MessageController` / `MessageSseController` |
| 后台 | M9 | 资质审核、封禁/解封/重置密码、订单仲裁、改派、投诉处理、操作日志 | `AdminController` |
| 统计导出 | M10 | 5 类图表、EasyExcel 双导出、运营驾驶舱、指标字典 | `StatisticsController` / `SettlementExportController` |
| 适老化 | M11 | 老人模式（≥18px / ≥48px 触控 / ≥4.5:1）、`elderlyHidden` 菜单精简 | 前端全局 |
| 聊天 | M13 | 按订单的家属↔陪诊员聊天（文字/图片/mp4）、ELDER 只读、ADMIN 仲裁只读 | `ChatController` / `AdminChatController` |
| 健康 | V3.2 / V4 | 体征记录（去重）、健康总览、健康时间线、用药日历 | `ElderHealthController` / `FamilyHealthController` |
| 陪诊员台 | V3.3 | 工作台、趋势、画像、收入 | `CompanionStatisticsController` |
| 履约 | V3.1 | 履约风险分级 + 催单 + 风险中心 | `OperationsController` |
| 助手 | V3.7 | Python 侧车（8081）· 意图 → FAQ 检索 → 护栏 → 叙述，无 LLM 也可降级运行 | `AssistantController` |
| 结算 | V4 | 结算台账、单条/批量核定（线上记账 + 线下结算） | `SettlementExportController` |
| 其他 | V4/V6 | 检查准备提醒、产品反馈通道、账号注销、个人数据导出、运营参数（`OPS_PARAM`） | `ExamPrepController` / `FeedbackController` / `OperationParamController` |

## 3. 五条业务链与闭环判定

判定标准：**发起 → 处理 → 终态 → 结果回流**四段是否闭合；每一段是否有人在状态机之外改业务事实。

### 链① 陪诊链（产品主线）

```
家属下单 → 陪诊员接单 → 6 节点打卡 → 家属看进度 → 完成 → 评价 → （评价无效裁定）
   PENDING  →  ACCEPTED  →  IN_SERVICE →  COMPLETED → REVIEWED
        ↘ 家属取消 / 管理员仲裁 ↘ CANCELLED
```

| 环节 | 判定 | 缺口 |
|---|---|---|
| 下单 | ✅ 闭环 | 缺幂等键（双击可产生两单，仅订单号唯一性兜底） |
| 派单/抢单 | ❌ **断链** | 改派与抢单规则冲突（P0-1）；接单开关完全失效（P0-2） |
| 履约过程 | ❌ **断链** | 完成服务不校验任何打卡（P0-3） |
| 异常终止 | ❌ **断链** | 封禁陪诊员后其名下 `IN_SERVICE` 单永久卡死（P0-4）；过期 `PENDING` 无超时自愈（P1-1） |
| 结算 | ❌ **断链** | 已结算单可被强制取消、台账静默消失（P0-5）；强制完成漏费用汇总（P0-6）；收入口径双 key（P2-3） |
| 评价 | ❌ **断链** | 无陪诊员的单强制完成后无法评价（P0-7）；裁定无效后无正向出口（P1-2） |
| 治理 | ⚠️ 半闭环 | 订单仲裁的两个执法开关只落自由文本（P1-3） |

### 链② 用药链（依从性主线）

```
家属建计划 → 07:00 生成任务 → 确认/补记 → 超时判漏服 → 三级升级（家属→陪诊员→管理员）→ 短信
```

| 环节 | 判定 | 缺口 |
|---|---|---|
| 建计划 | ⚠️ 半闭环 | 晚间建计划即判漏服（P1-4）；修改计划不同步已生成任务（P1-4） |
| 生成 | ⚠️ 半闭环 | 停用不可逆 + 软删任务占唯一键（P1-5，**补「重新启用」即引爆**） |
| 确认 | ❌ **口径断裂** | 补记后「列表已服 / 统计漏服 / 今日已服数不增」三处各说一套（P0-8） |
| 提醒 | ⚠️ 半闭环 | 三级升级已落地，但无时间下界（历史漏服被回溯升级，P2-1） |
| 转计划 | ❌ **断链** | 服务小结未填 → 订单转用药计划永久失效且无补写入口（P0-9） |

### 链③ 治理链（评价公信力 · E4）

```
评价 → 陪诊员回复 → 申诉（15 日时限）→ 管理员结案 → 评价裁定无效
投诉 → 处理中 → 结案 / 驳回
```

| 环节 | 判定 | 缺口 |
|---|---|---|
| 申诉占用 | ⚠️ 半闭环 | 同订单的普通投诉会占位，导致陪诊员申诉直接 409（P1-6） |
| 结案联动 | ❌ **断链** | 申诉结案不联动评价有效性，需管理员再点一次；裁定无效后订单仍在 REVIEWED（P1-2） |
| 超时升级 | ❌ **断链** | 投诉/反馈的 `PROCESSING` 可永久停留，无任何调度器（P1-6） |

### 链④ 健康数据链（V3.2）

```
体征录入 / 用药任务 → 健康总览 → 健康时间线（事件流 + 跳转）
```

| 环节 | 判定 | 缺口 |
|---|---|---|
| 录入 | ✅ 闭环（唯一键去重 + 冲突转 2008） | 去重键不含录入人，家属与陪诊员同分钟录同类体征会撞（P2-2） |
| 总览 | ✅ 闭环 | 今日用药四栏与链②的桶判定同源，受 P0-8 连带 |
| 时间线 | ❌ **断链** | 用药/提醒事件硬编码 `/elder/medication`，家属点了必 403（P0-**现场可直接演示**） |
| 管理端可观测 | ❌ 缺失 | 管理员能读档案却读不到体征与时间线（见第四篇盲区 5）；档案逻辑删除后健康数据无人可达（待连库确认） |

### 链⑤ 触达链（站内信 / 短信 / SSE）

| 环节 | 判定 | 缺口 |
|---|---|---|
| 站内信落库 | ✅ 闭环 | — |
| 实时推送 | ⚠️ 半闭环 | SSE 无事件号、无补投，只能靠客户端重连后重新拉一次；**而 PRD 把「`Last-Event-ID` 离线补齐」标为 ✅**（DOC-1） |
| 短信 | ✅ 闭环（重试 + 死信 + 频控 + 额度归还） | — |
| 送达可观测 | ❌ 缺失 | 推送失败无回流，「通知是否真的到达」在系统内不可观测（两轮评审共同认定的结构性盲区） |

---

# 第二篇 · 最终缺口清单（25 条）

> 每条格式：**编号 · 标题** → 现象与证据 → 影响 → 修复建议。
> `【本轮新增】` 标记为上一轮报告未收录；`【双方一致】` 标记为两轮独立评审均确认。

---

## P0 · 阻塞级（9 条）

### P0-1 · 改派语义与抢单语义直接冲突，且改派只能做一次 【双方一致 · 上一轮 K1】

**证据**
- 改派条件「仍 PENDING 且 `companion_id IS NULL`」：`AdminServiceImpl.java:917-935`
- 大厅**不排除**已有 `companion_id` 的单：`OrderServiceImpl.java:333-345`（只筛 `status` + `visit_time` + 排除自己拒过的）
- 接单直接覆盖 `companion_id`：`OrderServiceImpl.java:541`
- 拒单只写 `order_reject_log`，**不清空** `companion_id`：`OrderServiceImpl.java:586-596`

**复现**：管理员把 PENDING 单改派给 A → B 在大厅看到该单并能抢走 → A 静默失效，改派台账与事实不符。变体：A 拒单后该单**再也无法改派给第三人**（`isNull` 拦住）。

**影响**：管理员调度能力形同虚设；答辩现场另开一个陪诊员账号点接单即可当场推翻。

**修复**：① 大厅与 `accept` 统一加 `companion_id IS NULL`（指派单不进公共大厅）；② 被指派人走独立「我的指派」入口，或**改派即视为已接单**（直接进 `ACCEPTED` 并写流转日志，语义最干净）；③ 拒单时清空 `companion_id`，或改用独立字段 `assigned_companion_id` 与 `companion_id` 分离；④ 允许多次改派，事件表记 `from → to`，条件更新补 `version = version + 1`（否则 ADR-0012 声称的「改派与抢单只有一个成功」不成立）。

---

### P0-2 · 陪诊员「接单开关」是空开关：三处失效、一处假承诺 【本轮新增 · 双方一致，评审方认为比草稿更严重】

**证据（四层）**
1. **自助抢单不受约束**：`OrderServiceImpl` 全文 grep `WorkStatus` **0 命中**；`requireApprovedCompanion`（`:929-946`）只判资质 + 健康证，`hall()`（`:330`）与 `accept()`（`:534`）都只调它。
2. **下单广播不过滤**：`approvedCompanionUserIds()`（`:906-916`）只 `.eq(auditStatus, APPROVED)`，**无 `work_status`**。而 `docs/api/03-order.md:863-864` 白纸黑字要求「只广播给 `auditStatus = APPROVED` **且** `workStatus = AVAILABLE` 的陪诊员：推给休息中或离线的人，他接不了单又被打扰，只会更快地关掉接单开关」——**文档与代码字面冲突**。
3. **前端假承诺**：`frontend/src/views/companion/hall.vue:391-393` 在非 AVAILABLE 时显示「**新订单不会再出现在你的大厅里，已接的订单照常服务**」；抢单按钮（`:489-495`）的 `:disabled` 只绑 `grabbingId`，**不绑 `isAccepting`**。
4. **「唯一判定入口」承诺已破**：`WorkStatus.java:56-62` 注释称 `isAccepting()` 是接单资格的**唯一**判定入口、明令禁止裸字符串比较；而 `MatchingServiceImpl.java:128` 正是 `WorkStatus.AVAILABLE.name().equals(...)` 裸比较，`AdminServiceImpl.java:1001-1002` 却走了 `isAccepting()`——同一条规则三种写法。

**影响**：用户在 UI 上关掉开关、收到「已暂停接单」提示，然后照样被推送新单、照样能抢。答辩时**指着前端那句文案说「你说了不推给我」**比指着枚举注释更有杀伤力。

**修复**：① `hall` + `accept` + `approvedCompanionUserIds` 三处统一走 `WorkStatus.of(x).isAccepting()`；② 前端抢单按钮绑 `isAccepting`，非 AVAILABLE 时给出「切回『可接单』才能抢单」的明确引导；③ 顺手把 `MatchingServiceImpl:128` 收敛到 `isAccepting()`，兑现枚举注释的承诺；④ **已有现成正确写法可抄**：`FulfillmentServiceImpl.java:387`（催单广播）已经用了 `.eq(workStatus, AVAILABLE)`。
> 「休息中的人能不能接已被指派给他的单」这个产品问题**已有答案**：`AdminServiceImpl:1001-1002` 已定「休息中不可被改派」，按同一口径写即可，不必再决策。

---

### P0-3 · 「完成服务」不校验任何打卡，而完成后又无法补打卡 【双方一致 · 上一轮 K4】

**证据**：`OrderServiceImpl` 全文 grep `Checkin` **0 命中**；`complete`（`:637-686`）只做状态流转 + `applyOnComplete` + 通知。打卡要求 `ACCEPTED` / `IN_SERVICE`（`ExecutionServiceImpl.java:490-498`），完成后直接 3002。

**复现**：接单 → 直接 `POST /api/order/{id}/complete` → 订单完成，打卡表 / 轨迹表 / 照片全空 → 健康时间线无任何 CHECKIN 事件。

**影响**：「服务过程留痕」这条主线在接口层完全可选；M5 打卡模块的验收点可被绕过，事后无法补录。答辩问「服务过程留痕怎么保证」直接命中。

**修复**：`complete` 增加前置「至少存在一条 `ARRIVE` 或 `FINISH` 打卡」（阈值可配、可关，默认开）；或完成时事务内自动补一条 `FINISH` 打卡（`source=SYSTEM`），保证留痕不断。

---

### P0-4 · 封禁陪诊员不处理其进行中订单，订单永久停在「服务中」 【双方一致 · 上一轮 K3】

**证据**
- `disableUser`（`AdminServiceImpl.java:344-379`）四步：校验 → 改 `sys_user.status` → `markBanned` + `bumpPasswordVersion` → 发信 → 写审计。**全文无任何订单查询**。
- 封禁即 403，该陪诊员无法打卡/完成（`JwtAuthenticationFilter.java:66-68`）。
- 家属取消只允许 `PENDING`（`OrderTransitionServiceImpl.java:188-197`）。
- 履约风险只扫 `PENDING`（`FulfillmentServiceImpl.java:99-105`）。

**影响**：家属侧「订单永远在服务中」，无任何自助出路；后台无告警；评价入口永不开放（要求 `COMPLETED`）。唯一出口是管理员 `arbitrate` 强制终态。

**修复**：封禁前扫描其名下 `ACCEPTED / IN_SERVICE` 订单，二选一并强制选择：① 自动回 `PENDING` + 清 `companion_id` + 记改派事件（推荐，订单可继续）；② 强制取消并通知家属。两者都必须写 `admin_oper_log` 并向家属发站内信。

---

### P0-5 · 已结算订单可被强制取消，结算台账静默消失，且重试仍返回「成功」 【双方一致 · 上一轮 K5】

**证据**
- `forceTerminal` 只改 `status`，**不碰** `payment_status`（`OrderTransitionServiceImpl.java:101-131`）。
- 台账只收 `COMPLETED / REVIEWED`（`SettlementServiceImpl.java:259-267`，「取消单永不进入」）。
- 而 `confirm` 对 `SETTLED` 在状态校验**之前**就幂等返回 200（`:132`）。

**复现**：COMPLETED → 核定结算（`SETTLED`）→ 仲裁强制取消 → 台账/导出里该单消失 → 再点「核定」仍返回成功、仍显示已结算。

**影响**：线下已付款的记录从对账口径里蒸发，盘点差额无法解释。

**修复**：`forceTerminal → CANCELLED` 前检查 `payment_status = SETTLED`，命中则拒绝并提示先走冲正（本期可只做「拒绝」）；或把台账取数口径从「订单状态」改为「`payment_status = SETTLED`」，与订单状态解耦。

---

### P0-6 · 强制完成绕过费用汇总，结算金额漏掉代垫费用 【双方一致 · 上一轮 K6】

**证据**：正常完成调 `applyOnComplete`（`OrderServiceImpl.java:678`）；强制完成（`:743-767` 与 `OrderTransitionServiceImpl.java:101-131`）只 `setStatus` + `setFinishTime`，**不调**。结算金额 `COALESCE(actual_fee, fee)`（`SettlementServiceImpl`）。

**影响**：有 `ADVANCE`（代垫）明细而 `actual_fee` 为空的单，强制完成后结算金额只取申报 `fee`，代垫不进结算——陪诊员少收钱且系统无任何提示。

**修复**：`forceTerminal → COMPLETED` 同样调 `applyOnComplete`（金额取 0 或沿用已录明细）；或结算金额改为「`fee_item` 汇总优先，无明细才回落 `fee`」，从根上不依赖 `actual_fee`。

---

### P0-7 · 管理员从 PENDING 强制完成 → 该订单永远无法评价 【双方一致 · 上一轮 K7】

**证据**：`forceTerminal` 允许 `PENDING → COMPLETED`；评价要求 `COMPLETED` **且** `companionId != null`，否则抛 `SYSTEM_ERROR("订单数据异常，请联系管理员")`（`ReviewServiceImpl.java:135-139`）。PENDING 单没有陪诊员，强制完成后仍为 null。

**影响**：把系统内部假设暴露给终端用户；且 `REVIEWED` 不可跳过，该单永久停在 `COMPLETED`，评价率分母与该单永久不匹配。

**修复**：无陪诊员的订单不允许强制完成（只允许强制取消）；或允许评价但跳过陪诊员评分（`ReviewCreateDTO.companionId` 可为空，评分不落 `companion_profile`）。

---

### P0-8 · 补记之后，「列表＝已服 / 统计＝漏服 / 今日已服数不增加」三处各说一套 【双方一致 · 上一轮 K2】

**证据**
- 补记：`MISSED → TAKEN` 且置 `was_missed = 1`（`MedicationServiceImpl.java:560-578`）。
- 三桶判定：`was_missed = 1` 一律归**漏服**（`MedicationBucket.java:85-91`；SQL 侧同款：`MedicationBucketSql.java:55-58`）。
- 今日已服按 `bucket = 'TAKEN'` 计数（`ElderHealthReadMapper.java:79/109` 派生 `taken`）。
- 列表展示读的是 `status`，显示「已服」。
- **前端复刻了同一套判定**：`frontend/src/views/elder/medication.vue:64` `if (t?.wasMissed || t?.status === 'MISSED') missed++`。

**复现**：8:00 任务未被确认 → 扫描置 `MISSED` → 家属 9:30 补记 → 列表显示「已服」→ 老人端「今日已服药 0/3」→ 健康中心完成率把这条算作漏服。

**影响**：同一任务在三个页面三个答案，且无任何「补记」字样解释。答辩只要点一次补记就暴露。

**修复（三层统一到「补记」这个第三态）**：`MedicationBucket` 增加 `LATE_TAKEN`（或前端按 `was_missed = 1` 显示「补记」标签）；今日用药拆成 `taken / lateTaken / missed / pending` 四栏；完成率分母口径在 `docs/spec/metric-dictionary.md` 明确「补记计入漏服」并让页面标签与之对齐。

---

### P0-9 · 服务小结缺失 → 「订单转用药计划」对该单永久失效，且无补写入口 【本轮新增 · 双方一致】

**证据**
- `complete` 中 `if (summary != null)` 才写 `serviceSummary`（`OrderServiceImpl.java:654-669`）——**小结是可选字段**。
- 全仓 grep `setServiceSummary` 只有 3 处：`complete` 一处写、`OrderVO` / `AdminOrderVO` 两处读。**没有任何「修改/补写服务小结」的端点**（`OrderController` 15 个端点、`OrderService` 22 个方法均无）。
- 而 `buildDraftFromOrder` 对空小结直接 `CONFLICT("服务小结尚未填写")`（`MedicationServiceImpl.java:409`）。

**影响**：陪诊员一次「没填小结就完成」→ V4 主推的「订单履约 → 用药计划」转化链对该单**永久失效**，无任何补救入口。这是最干净的断点：状态到位、数据缺失、入口不存在。现场演示「从订单生成用药计划」时选错一单就会卡住。

**修复（评审方倾向，本文采纳）**：**降级而非补端点**——把 `MedicationServiceImpl.java:409` 从「拒绝」改为「给出空草稿 + 提示家属手动补录」，V4 的转化链本来就不依赖小结内容；同时 `complete` 对小结给出前端强提示（非强制），避免走向另一端。
> 若团队坚持「小结是履约凭证的一部分」，则应新增 `PUT /api/order/{id}/summary`（含权限、合规校验、流转日志、文档、前端，共 6 处），成本远高于降级方案。

---

## P1 · 严重级（6 条）

### P1-1 · 订单无超时闭环：过期 PENDING 永不自愈，`ACCEPTED` / `IN_SERVICE` 无任何超时兜底 【上一轮 S1，本轮复核确认】

**证据**：`task/` 下 5 个调度器（`MedicationScheduler` / `FulfillmentScheduler` / `SmsRetryScheduler` / `ExamPrepScheduler` / `CompanionCertExpireScheduler`）**无一处理订单状态**；`FulfillmentScheduler` 只升级风险、不取消；`docs/api/03-order.md:1043-1059`「已知限制」自认「没有自动取消过期订单的任务」。

**影响**：就诊时间已过的 PENDING 单只是从大厅消失、状态仍是 PENDING，永久占着家属列表；`IN_SERVICE` 卡住（尤其叠加 P0-4）无出路。

**修复**：`OrderTimeoutScheduler`——PENDING 超过 `visit_time + N 小时` 自动取消（可配）+ 通知家属；`IN_SERVICE` 超 N 小时进风险中心并告警。

---

### P1-2 · 评价被裁定无效后，该单永久没有有效评价，且无法重新评价 【本轮新增 · 双方一致】

**证据**：`create` 同 `orderId` 已有评价即 `REVIEW_ALREADY`（`ReviewServiceImpl.java:126-133`，唯一索引兜底 `:176-179`）；`invalidate` 只 `set(is_valid, 0)`（`:415-421`），**不删记录、不改订单状态**；订单停在终态 `REVIEWED`（`OrderStatus.TRANSITIONS` 中 `REVIEWED → ∅`）。

**影响**：一单恶意差评被「纠正」后的真实结果是「这单等于没人评过」，但订单与评价率统计两边都按「已评价」记；评分聚合（`ReviewReadMapper` 的 `is_valid = 1`）也不再计入。E4「评价公信力闭环」缺最后一步：**无效之后的正向出口**。

**修复**：出 ADR 明确定义——「评价无效后订单是否可回 `COMPLETED` 供家属重评」，并让 `invalidate` **同事务**联动（当前需要管理员再点一次另一个端点，两个端点之间无任何提示）。倾向：允许重评一次（`order_review` 加 `invalidated` 旧记录 + 允许新增一条有效记录），而不是回退订单状态。

---

### P1-3 · 订单仲裁的两个执法开关只写进一句备注文本，不落任何结构化字段 【本轮新增 · 双方一致】

**证据**
- `ArbitrateDTO` 有 `refundToFamily` / `penaltyToCompanion` 两个布尔（`dto/ArbitrateDTO.java`）。
- `AdminServiceImpl.java:499-507` 两者只做 `remark.append("；标记退费给家属（线下结算）")` / `("；对陪诊员计违规")`。
- `companion_profile` **无违规计数列**；`companion_order` **无退费标记列**；`complaint.penalty_to_target` 只覆盖投诉线，不覆盖订单仲裁线。
- `companion_order.arbitrate_flag` 在全仓 Java 代码里**只出现两处**：实体字段声明 `CompanionOrder.java:171`，与下单时 `setArbitrateFlag(0)`（`OrderServiceImpl.java:226`）——**永远为 0，没有任何写入点**。

**影响**：管理员点了「对陪诊员计违规」，系统里查不到这个事实（除了一行自由文本）。「累计违规 N 次应限制接单」这类治理动作没有数据基础；`arbitrate_flag` 是典型的「建了列、没接线」。

**修复**：仲裁落结构化字段（`companion_order.arbitrate_flag = 1` 至少先接上），并新增累计违规查询；或明确写出「本期只在备注留痕」——但那样就应该**从 DTO 里删掉这两个布尔**，不要让 UI 承诺系统不记录的事实。

---

### P1-4 · 用药计划「创建/修改」与已生成任务脱节 【上一轮 S7 a/b，本轮复核确认】

**证据**
- **晚间创建计划即判漏服**：`createPlan` 立即生成当天全部时点（`MedicationServiceImpl.java:264-267`），而 `generateTasksForPlan` 不过滤已过去的时间点；漏服扫描条件是 `plan_time < now - 60min`（`:631-635`）。
- **修改计划不同步已生成任务**：`updatePlan`（`:276-341`）与 `applyPatch` 全程只改 `medication_plan` 表；当天已生成任务保留旧药名 / 旧剂量 / 旧时点，多余任务还会被判漏服。

**影响**：家属 21:00 建一个「每日 2 次」的计划，当天两次都被判漏服，漏服率凭空变差；改药名后当天任务仍显示旧药名——吃药吃错提示也照旧。

**修复**：生成时跳过已过时点（或对当天已过时点标记 `SKIPPED`）；`updatePlan` 在事务内重算当天未确认任务（删未来 `PENDING` 后重建），并作废对应未发送短信回执（已有 `voidUnsentForTasks` 可复用）。

---

### P1-5 · 停用不可逆 + 软删任务占唯一键：补「重新启用」即必然 100% 静默失败 【本轮新增 · 双方一致，评审方补了关键一层】

**证据**
- `DELETE /api/medication/plan/{id}` → `disablePlan`：置 `DISABLED`，**无重新启用端点**（`MedicationController` 10 个端点已全列）。
- `disablePlan` 用 `taskMapper.delete(...)` 软删未来 `PENDING` 任务（`MedicationServiceImpl.java:376-380`）；`MedicationTask extends BaseEntity`（`MedicationTask.java:28`）→ `BaseEntity` 有 `@TableLogic`，全局配置 `logic-delete-field: deleted`。
- 唯一键 `uk_plan_time(plan_id, plan_time)` **不含 `deleted`**（`V1__init_schema.sql:515`）——软删行仍占该键。
- `generateTasksForPlan` 的 `catch (DuplicateKeyException e)` **只 `log.warn`，不处理、不重试、不抛**（`:743-748`）。
- **评审方补的关键一层**：`generateTasksForPlan` 插入前有一道内存去重护栏（`:710-718`）按 `planId + planDate` 查 `existing`——但该查询走 `taskMapper.selectList`，**`@TableLogic` 会自动追加 `deleted = 0`**，软删行对护栏**不可见**。因此护栏不会命中 → 插入必然撞 `uk_plan_time` → 必然被静默吞。

**影响**：今天靠「不可逆」侥幸不出事。一旦补上「重新启用」（这是必然会被提的需求），同一天同计划重建**必然 100% 静默失败**，表现是「启用了但今天没药」，错误信息为 0、日志一句 warn。这是「修 A 就引爆 B」的耦合，**必须先改唯一键或改硬删，再补重新启用**。

**修复（顺序不能反）**：① 先改 `uk_plan_time` 为 `(plan_id, plan_time, deleted)`（新开迁移）或把任务删除改成硬删未服任务；② 再补 `PUT /api/medication/plan/{id}/enable`；③ 把 `catch (DuplicateKeyException)` 的静默吞改成「计数 + 超阈值告警」，否则同类问题下次仍然查不出来。

---

### P1-6 · 投诉/反馈的 `PROCESSING` 可永久停留；且同订单普通投诉会占位导致申诉 409 【本轮新增 + 上一轮 S2/S3 合并】

**证据**
- `ComplaintStatus`：`PENDING → PROCESSING → RESOLVED/REJECTED`，`PROCESSING` 非终态（`ComplaintStatus.java:35-60`）；`FeedbackStatus` 同构。
- `task/` 下 5 个调度器 grep `Complaint|Feedback` **0 命中**。
- 申诉占位判定按 `orderId` 统计所有未结案投诉、**不分 `type`**（`ComplaintServiceImpl.java:142-147`）——家属先提普通投诉，陪诊员申诉就直接 409。

**影响**：管理员点了「处理中」之后不点结案，投诉永久挂在 `PROCESSING`，用户侧看到的是「正在处理」——一个可以无限期成立的承诺。与订单侧做了风险升级形成鲜明不对称。申诉 409 则直接堵死 E4 的核心申诉路径。

**修复**：① 加「处理中超时」升级（复用 `FulfillmentScheduler` 的锁粒度 + 升级范式）+ 后台红点；② 占用判断加入 `type` 维度（`REVIEW_APPEAL` 按 `reviewId` 独立计数，该函数 `countOpenAppealByReviewId` 已存在，只是被前置的 orderId 判定挡住）。

---

## P2 · 一般级（5 条）

| 编号 | 问题 | 证据 | 修复方向 |
|---|---|---|---|
| **P2-1** | 漏服升级无时间下界：所有 `MISSED` 且 `notify_level < 3` 每轮重查，历史漏服被回溯升级并触达 | `MedicationServiceImpl.java:652-656`、`ReminderLevelPolicy.dueLevel` 只按 `planTime` 正向计算，无「超过 N 天不再升级」 | 加 `planTime >= now - N 天` 的下界 |
| **P2-2** | 体征去重键不含录入人：家属与陪诊员同分钟录同类体征撞 2008 | `V9__vital_sign_record.sql:37-44` | 去重键加 `record_by`，或改为「同人同分钟」去重 |
| **P2-3** | 陪诊员收入：`period_income` 与 `actual_income` **公式逐字相同却是两个 key** | `docs/spec/metric-dictionary.md:130` 与 `:133`；`CompanionStatisticsMapper.java:53/89` 均 `COALESCE(actual_fee, fee)` 不看 `payment_status` | 合并 key，或至少在字典里点明两者公式相同、并说明工作台展示的是「应收」；`unsettled + settled = actual_income` 本身是自洽的 ✅ |
| **P2-4** | 下单 / 聊天均无幂等键：双击或重试产生重复订单 / 重复消息 | `OrderServiceImpl.java:193-245`（仅订单号唯一性兜底）、`ChatSendDTO` 无客户端消息号 | 下单加 `X-Idempotency-Key`（Redis `SET NX`，同款范式已有）；聊天加 `clientMsgId` |
| **P2-5** | 取消不清理下游：打卡/轨迹/聊天/文件/站内信全保留，且迁移脚本**无任何 `FOREIGN KEY`** | `OrderServiceImpl.java:497-524`；`V1__init_schema.sql:294-334` | 明确「取消不删证据」是设计而非遗漏，写进 ADR；至少补一条注释 |

---

## DOC · 文档与实现不符（5 条 · 答辩风险，修复成本最低）

### DOC-1 · SSE 无 `Last-Event-ID` 补投，而 PRD 两处把它标为「离线补齐 ✅」 【本轮新增 · 双方一致，评审方建议升为最高优先级】

**证据**
- 全仓 Java 侧 grep `lastEventId|Last-Event-ID|last-event-id` **0 命中**；`MessageSseHub` 全文无事件缓冲，`sendTo`（`:246-268`）用 `event().name().data()` **从未设置 `.id(...)`** —— 服务端根本不发事件号，客户端 `Last-Event-ID` 头不可能有值。`push` 无连接直接 `return`（`:152-157`）。
- **三份文档三种说法**：
  - `docs/prd/功能拓展规划.md:39`：`| M8 站内信 | 4 类模板、SSE 未读数推送、\`Last-Event-ID\` 离线补齐 | ✅ |`
  - `docs/prd/功能拓展规划.md:78`：A3 资产行又称「M8 已有 `Last-Event-ID` 离线补齐」
  - `docs/api/07-message.md:276`：**「重连后先调 `/api/message/unread-count` 对齐数字」**（与上面相反）
  - `docs/user-guide.md:217`：`断线用 \`Last-Event-ID\` 补齐。`（又与 07-message 相反）
  - `docs/agents/PLAN_BACKEND.md:59`：计划书口径「M8 走 `Last-Event-ID`」（文档承诺，实现没跟上）

**影响**：这是**唯一一条能「一问穿透整份规划表」**的问题。`docs/prd/功能拓展规划.md` §1.2 是评审会读的表，M8 那一行标着 ✅；顺着它追问，会发现 M0–M13 整列 ✅ 的证据链都不可靠（同表还给 M12 标了「517 测试全绿」）。**伤害面从一条放大到整份材料。**

**修复（成本极低，二选一）**：
- **推荐**：改文档——PRD §1.2 与 §2.1 的 A3 行改成「SSE 未读数推送 + 重连后客户端补拉」，同步 `docs/user-guide.md:217`。实现本身（重连即丢、靠调用方补拉）是**可接受的工程取舍**，只是不能标成「离线补齐 ✅」。
- 若要保 ✅：`MessageSseHub` 给每条事件加递增 id + 内存环形缓冲（按 userId 保留最近 N 条），`subscribe` 时读 `Last-Event-ID` 请求头补投。

---

### DOC-2 · `docs/api/README.md` 权限矩阵把「确认服药」划给 ELDER，与项目宪法、代码、前端三处冲突 【本轮新增 · 双方一致，草稿定级已下调】

**证据**
- 矩阵：`docs/api/README.md:397` `| 用药管理 /api/medication/** | 读 / 确认 | 读写 / 确认 | 确认 | 读 |` —— ELDER 列写「读 / 确认」。
- 项目宪法：`docs/api/README.md` §2.4「老人账号（ELDER）只读规则 —— **这是一条不可逾越的产品规则**：老人不做任何写操作，全部由家属代操作」。
- 代码：`MedicationController.java:158` `@PreAuthorize("hasAnyRole('FAMILY','COMPANION')")`；同文件类注释 `:52-54` 与 `@Operation` 都明写「ELDER 调用返回 403」。
- 前端：`elder/medication.vue` 不渲染确认按钮，明写「服药确认请家属在『家属端 · 用药管理』完成」。
- 接口文档正文也对：`docs/api/05-medication.md:479`「权限：FAMILY / COMPANION（老人本人不可操作）」。

**影响**：**代码侧四处一致，孤立的只有矩阵一格** —— 这是文档错误，不是产品争议。但答辩时若被问「老人自己能不能点已服用」，现场翻矩阵那一格会被问穿。

**修复**：矩阵该行 ELDER 列改为「读」。**不需要改 `@PreAuthorize`，不需要动任何代码。**

**但必须补一句（这才是加分项）**：`medication_task.confirm_by` 是落库的，而老人点不了 → 现有数据里 `confirm_by` **必然是 FAMILY / COMPANION**。这意味着「用药依从性」在当前数据模型下**只能表达为「家属代确认率」，无法表达「老人实际服药率」**。这是指标设计的边界，不是 bug，但 `docs/spec/metric-dictionary.md` 通篇没有一句承认它（`:77-95` 定义了六个指标与三桶判定，未提「确认人」）。**主动在答辩时讲清这一点，比被追问好。**

---

### DOC-3 · `docs/api/03-order.md` §五「已知限制」整节过期 【上一轮 S10，本轮复核确认 · 评审方建议并入 DOC-1 一族】

**证据**（`docs/api/03-order.md:1043-1059`）
- 「**管理员强制改终态未实现**（M9）」→ 实际已实现（`AdminServiceImpl.java:510`、`OrderTransitionServiceImpl#forceTerminal`）。
- 「**站内信 / WebSocket 推送未实现**（M8 / M5）」→ 实际已实现（`MessageSseHub`、`MessageService`、STOMP 通道）。
- 「`version` 只在接单时递增」→ 部分已变（`transition` 走 `updateById` 会递增 version）。
- 仍成立的只有：① `area` 是地址文本模糊匹配；② 拒单无风控；③ 取消/纠纷原因不做内容合规校验。

**影响**：**这是答辩风险最高的一处「反向误导」**——老师读这一节会以为 M8 / M9 没做，而实际做了。

**修复**：整节重写，只保留仍然成立的 3 条，并补上 `INCOME` 排序未开放、订单无超时取消等新增限制。

---

### DOC-4 · 两处注释/文档与代码不符（不影响行为，但会误导维护）

| 位置 | 说法 | 实际 |
|---|---|---|
| `ElderServiceImpl.java:462-465` | 「没有 `(family_id, elder_id)` 唯一索引」 | `V1__init_schema.sql:215` **有** `uk_family_elder` |
| `docs/api/02-elder-family.md:630-633` | 换家属重绑会 UPDATE 原行 | 实际查不到就 INSERT 新行（`ElderServiceImpl.java:507-520`） |

---

### DOC-5 · 同一「完成率」一名三义、「本区间」三种时间字段 【上一轮 G1/G2，本轮复核确认】

| 口径 | 分母 / 字段 | 证据 |
|---|---|---|
| 管理统计「完成率」 | ÷ 全部订单 | `StatisticsServiceImpl.java:148` |
| 陪诊员工作台「完成率」 | ÷（完成 + 取消） | `CompanionStatisticsServiceImpl.java:89` |
| 驾驶舱「按时完成率」 | 按时完成 ÷ 已完成 | `MetricFormulas.java:78-82` |
| 「本区间」 | 管理统计用 `create_time`、陪诊员端用 `visit_time`、结算台账用 `finish_time` | `docs/spec/metric-dictionary.md:201-202`、`docs/api/09-statistics-export.md:407`、`SettlementServiceImpl` 的 `applyFinishRange` |

**修复**：`docs/spec/metric-dictionary.md` 为三个「完成率」分别命名（如「订单完成率 / 接单完成率 / 按时完成率」），并给「本区间」加统一后缀（`区间（按下单时间）`）。**同名不同分母是答辩时最容易被抓的统计伎俩**，改文档即可，不必改代码。

---

# 第三篇 · 修改意见与排期

## 1. 优先级排序（按「答辩/验收会不会被当场问穿」）

两轮评审在方法论上一致（不问代码难度，只问「现场会不会被推翻」），但在第 1 位与 N6 的处理上有分歧，**合并结论如下**：

| 序 | 条目 | 为什么排在这里 | 工作量大类 |
|---|---|---|---|
| **1** | **DOC-1**（SSE / PRD 口径） | 唯一一条能「一问穿透整份规划表」；**改文档即可，不需实现** | 文档（半天） |
| **2** | **DOC-2 + DOC-3 + DOC-4 + DOC-5** | 同属文档口径；DOC-3 是「反向误导」（说自己没做），DOC-2 是一格错，DOC-5 是统计伎俩 | 文档（1 天） |
| **3** | **P0-2**（接单开关，含广播） | 现场开两个账号就能推翻；前端还有一句假承诺 | 后端 3 处 + 前端 2 处（1 天） |
| **4** | **P0-9**（服务小结断链） | 现场演示「订单转用药计划」选错一单就卡住；降级改法极便宜 | 1 个 if（2 小时） |
| **5** | **P0-3 + P0-1**（打卡前置 / 改派语义） | 现场可直接操作；P0-1 涉及规则层，稍大 | 1–2 天 |
| **6** | **P0-8 + P0-7**（补记三口径 / 无法评价） | 数字自相矛盾、可见错误提示，一眼可见 | 1 天 |
| **7** | **P0-4 + P0-5 + P0-6**（封禁 / 结算 / 费用） | 涉及金额与状态组合，答辩问「钱怎么算」必须答得上 | 2–3 天 |
| **8** | **P1-5 + P1-4**（用药主线：唯一键耦合 / 计划任务脱节） | 当天就可能出问题；P1-5 **必须先改唯一键再补启用** | 2 天 |
| **9** | **P1-1 + P1-6 + P1-2 + P1-3** | 调度器 / 治理闭环，涉及「下一步怎么办」的决策 | 3–5 天（部分需先出 ADR） |
| **10** | **P2-1 ~ P2-5** | 口径与健壮性收尾 | 按需 |

**合并时的两处调整（与初稿不同）**：

1. **DOC-1 从第 7 位提到第 1 位**（采纳评审方意见）。初稿把 DOC 类当并列条目、把代码行为错误排在前面；但 DOC-1 的**单点影响面**（整份规划表的证据链）大于其他所有条目之和，而修复成本最低。
2. **DOC-2 定级下调并简化修法**（采纳评审方意见）。初稿把它定为「本次梳理里最影响答辩可信度的一条」并要求「先定产品口径 → 同时改矩阵、`@PreAuthorize`、指标字典」；复核后确认**代码侧四处一致，孤立的只有矩阵一格**，改一格即可。真正该补的是指标字典那一句「依从性 = 代确认率」。

## 2. 建议的迭代切分

| 迭代 | 目标 | 覆盖条目 | 验收判据 |
|---|---|---|---|
| **收口 A · 口径归零** | 文档与实现一致，不留反向误导 | DOC-1 ~ DOC-5 | `python tools/ai_flow/gate_check.py` 全绿；PRD §1.2 与 `docs/api/07-message.md` 不再互相矛盾；`03-order.md` §五 只剩仍成立的限制 |
| **收口 B · 现场可演示闭环** | 答辩时随手点不出错 | P0-2、P0-3、P0-9 | 休息中的陪诊员收不到新单推送且抢单按钮禁用；未打卡不能完成；空小结的订单仍能生成用药计划草稿 |
| **收口 C · 状态旁路收紧** | 三条旁路全部回到「要么走状态机、要么明确拒绝」 | P0-1、P0-4、P0-5、P0-6、P0-7 | 改派后大厅不可见；封禁陪诊员的手在途单有明确出口；已结算单不可强制取消；强制完成金额正确；不可评价的单不允许被创建 |
| **收口 D · 用药主线** | 补记口径统一 + 计划与任务同源 | P0-8、P1-4、P1-5 | 同一任务在三处三个页面同一个答案；改计划当天任务同步；重新启用后当天任务正常生成 |
| **收口 E · 治理与超时** | 没有「永久停留」的状态 | P1-1、P1-2、P1-3、P1-6 | 投诉/反馈/订单都有超时出口；仲裁的执法开关可查；评价无效后有明确正向路径 |
| **收口 F · 收尾** | 口径与健壮性 | P2-1 ~ P2-5 | 指标字典与 SQL 一一对应（`check_metric_dict_parity.py` 绿） |

## 3. 明确不建议动

- **`OrderStatus` / `OrderTransitionService`**：单一入口、乐观锁、终态封闭、风险同条 UPDATE 收敛——这一层是对的，本文 25 条没有一条污染它，改动风险大于收益。答辩时应作为加分项讲。
- **`MedicationBucket` / `MedicationBucketSql` 的「唯一分类点」设计**：设计本身是对的（一个 `CASE` 派生三桶，SQL 与 Java 不可能打架），P0-8 的问题是**桶的粒度不够**（缺 `LATE_TAKEN`），不是设计错。
- **`ElderReadOnlyInterceptor` + `@AllowElderWrite` 的「默认安全」范式**：DOC-2 的错在矩阵文档，不在这套机制。

---

# 第四篇 · 盲区与待验证

以下为**信息不足、未能确认**的高风险点。答辩前建议逐条补证，**不要凭本文下结论**：

1. **P0-1 ~ P0-7 是「漏做」还是「已接受的技术债」**：仓库内没有 ADR 或遗留清单登记这 7 条（`docs/agents/` 下有一份遗留 Bug 清单，本次未逐条比对）。若属「已被接受」，需要补登记，否则会被读成疏忽。
2. **库内是否已有脏数据**：`payment_status = SETTLED AND status = CANCELLED`、`status = COMPLETED AND companion_id IS NULL`、同一 `elder_id` 多条 `BOUND` 关系——这三个集合的**实际条数**决定 P0-5 / P0-7 是「理论风险」还是「已经在库里」。
3. **多实例部署形态未知**：所有定时任务都假设单实例或 Redis 锁生效；`RedisLockUtil` 在 Redis 抖动时的行为（`docs/adr/0002-m6-redis-lock.md` 称「不可用则放行」，实现是「取不到就跳过」）未复核。若生产多实例且 Redis 抖动，漏服扫描会整轮跳过。
4. **并发验证只覆盖 M4/M5/M6**：改派、结算核定、封禁、投诉处理**均无并发实测**——本文对这几处的并发判断全部是静态推导。
5. **管理员健康数据可达性（未编号，属盲区）**：「ADMIN 无体征/时间线端点」已证（两个 Controller 全单角色）；但「永久死数据」依赖一个未验证前提——`ElderServiceImpl#delete` 的删除语义与 `elderIdOf` 的可见性。**注意本项目实际的口径比初稿窄**：用药读接口（`planPage` / `calendar` / `today`）**没有 `@PreAuthorize`**，归属交给 `requireElderAccess` → `elderService.requireAccessible`（含 ADMIN），所以**盲区在「体征 + 健康时间线」，不在「用药」**。
6. **站内信推送失败无回流**：`MessageSseHub.push` 无连接直接 `return`，`internal_message` 落库成功即视为送达，无送达确认与重试（短信侧有 `SmsRetryScheduler`，站内信侧没有）。**「通知是否真的到达」这条闭环在系统内不可观测**——属结构性盲区，两轮评审共同认定。
7. **前端路由守卫细节**未逐行核验：P0-8（时间线 403）是按 `roles` 声明 + 硬编码路径推导，未在浏览器复现。
8. **行号可能漂移**：本文行号以 `576efdf` 工作区为准。

---

# 附录 · 评审过程与分歧记录

| 项 | 内容 |
|---|---|
| 初稿 | 本机梳理，输出 12 条新缺口（N1–N12）+ 上一轮 7 条阻塞项复核 |
| 独立评审方 | MiniMax Code · `MiniMax-M3`（通过 T3 delegate，`full-access`，只读取证，结束时 `git status` 仍为 0 行） |
| 评审方结论 | 「结构清晰、取证扎实、方向正确；N1–N12 全部成立，**N1/N5/N6/N7 四条经复核后比草稿写的更严重**；K1–K7 七条确认全部仍未修复。草稿唯一实质缺陷是修复顺序排错一条，以及补充项为空」 |
| 评审方新增 | C1（下单广播不过滤 `work_status` → 已并入 **P0-2** 第 2 层）、C2（`isAccepting()` 唯一入口承诺已破 → 已并入 **P0-2** 第 4 层）、C3（`03-order.md` §五 应并入文档一族 → 已并入 **DOC-3**） |
| 评审方补强 | P1-5 增加了「内存去重护栏因 `@TableLogic` 对软删行不可见」这一层，使「补重新启用即 100% 静默失败」从「可能」变为「必然」 |
| **分歧 1（已采纳评审方）** | DOC-1 的排序：初稿第 7 位 → 最终**第 1 位**。理由：它污染的是「整份规划表的证据链」，单点影响面最大，且改文档即可 |
| **分歧 2（已采纳评审方）** | DOC-2 的定级与修法：初稿「最影响答辩可信度」+「跨三层决策」→ 最终**降为改一格**（代码四处一致，只矩阵一格错）；但保留并强调了「补一句：依从性 = 代确认率」这个主动加分项 |
| **分歧 3（部分采纳）** | P0-9 的修法：初稿给「补端点」或「降级」两选；评审方倾向降级。**最终采纳降级**（V4 转化链不依赖小结内容），并把「补端点」列为团队若坚持「小结是履约凭证」时的备选 |
| **分歧 4（已修正初稿）** | P2-3（收入口径）：初稿称「指标字典没有一处说明哪个是实收」——**事实错误**。`docs/spec/metric-dictionary.md:133-135` 已明确定义 `actual_income` / `unsettled_amount` / `settled_amount`，且 `unsettled + settled = actual_income` 自洽。真实问题只有一个：**`period_income`（`:130`）与 `actual_income`（`:133`）公式逐字相同却是两个 key**。已改写 |
| **共同结论** | 25 条没有一条污染 `OrderStatus` / `OrderTransitionService`；该层应作为「架构分层做得对」的加分项讲 |

> 本报告为最终合并版。初稿 `reports/_draft-closure-findings-2026-11-28.md` 与上一轮 `reports/business-closure-audit-2026-11-27.md` 保留作为审计链路，本文结论以三者为交叉证据。
