# 16 · 诊后清单（检查报告 / 医嘱要点 / 复诊时间）

> **模块定位**：把「查了什么、医生说了什么、什么时候该去复查」做成**结构化、可回溯、带提醒**的诊后记录，补全诊后闭环。
>
> **合规定位（红线-1 的边界论证，见 [ADR-0027](../adr/0027-aftercare-checklist.md) §四）**：
> 清单内容**全部来自家属 / 陪诊员的人工录入**，平台不产生任何诊断或用药建议 ——
> 医嘱要点是**用户转述的医生原话**，属用户数据，因此入参只过 `SensitiveWordUtil`（辱骂 / 违规引流），
> **不过** `ComplianceCheckUtil`（医疗建议词表）；
> 而**平台自产的所有文案**（提醒模板、页面免责标注、打印件、本文档、FAQ）仍过医疗建议词表，命中即拦。
> 内容**不由 LLM 生成**（ADR-0020 边界不变），助手侧仅以 FAQ 静态条目应答。
>
> **数据真源**：`aftercare_checklist`（一单一清单容器）+ `aftercare_report` / `aftercare_advice` / `aftercare_followup`（`V23__aftercare_checklist.sql`）。

---

## 〇、安全边界

| 端点 | 角色门槛 | 归属校验 | 无关方 / 越权 |
|---|---|---|---|
| `GET /api/aftercare/order/{orderId}` | FAMILY / COMPANION / ELDER（ADMIN 403） | `OrderService#requireInvolved` | `13004`（无关方） |
| `POST /api/aftercare/order/{orderId}` | FAMILY / COMPANION | 同上 | `13004` |
| `PUT /api/aftercare/order/{orderId}` | FAMILY / COMPANION | 同上 | `13004` |
| `POST /api/aftercare/order/{orderId}/report` · `/advice` · `/followup` | FAMILY / COMPANION | 同上 | `13004` |
| `PUT` / `DELETE /api/aftercare/report/{id}` · `/advice/{id}` · `/followup/{id}` | FAMILY / COMPANION | 条目 → 清单 → 订单 → `requireInvolved` | `13003`（不存在或已删除）/ `13004` |
| `PUT /api/aftercare/followup/{id}/status` | FAMILY / COMPANION | 同上 | `13003` / `13004` / `13006` |
| `POST /api/aftercare/report/{id}/attachment` | FAMILY / COMPANION | 同上 | `13003` / `13004` / `13007` |
| `GET /api/aftercare/report/{id}/attachment/{fileId}` | FAMILY / COMPANION / ELDER | 同上 | `13003` / `13004` |

> **ADMIN 一律 403（读也 403）** —— 诊后清单含检查报告原件与医嘱转述，属医疗信息；
> 这条口径**比 ADR-0011 的「聊天仲裁只读」更严**，不要类推（见 ADR-0027 §三）。
>
> **403 与 13004 的分工**（两处口径不要混）：
> **ADMIN** 由控制器注解 `@PreAuthorize` 直接挡在业务层之外，落到 **HTTP 403**；
> **无关方**（角色对、但不是这一单的家属 / 陪诊员 / 老人）由
> `OrderService#requireInvolved` 判定，返回业务码 **13004**（HTTP 200）。
> Service 内另有一层 ADMIN 兜底（返回 `13004`），防的是将来有人放开注解。
>
> **ELDER 只读**由 `ElderReadOnlyInterceptor` 全局兜底（非 GET 一律 403），本模块**不新增** `@AllowElderWrite`。
>
> **订单状态门禁**（写在 Service，不靠注解）：允许写 `IN_SERVICE / COMPLETED / REVIEWED / CANCELLED`；
> `PENDING / ACCEPTED` 一律 `13002`。

---

## 一、数据模型

### 1.1 `aftercare_checklist`（清单容器，一单一清单）

| 列 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT PK | |
| `order_id` | BIGINT NOT NULL | `uk_aftercare_order(order_id)` —— 一单一清单的唯一真源 |
| `elder_id` / `family_id` / `companion_id` | BIGINT | 冗余自订单，用于归属校验与时间线聚合 |
| `remark` | VARCHAR(500) NULL | 整体备注（过敏感词） |
| `last_operator_id` / `last_operate_time` | BIGINT / DATETIME | 最后修改人与时间（**不建完整审计流**） |
| `deleted` / `create_time` / `update_time` | — | 继承 `BaseEntity` 口径 |

索引：`uk_aftercare_order(order_id)` · `idx_aftercare_elder_time(elder_id, update_time)`。

### 1.2 `aftercare_report`（检查报告条目）

`checklist_id` / `order_id` / `elder_id` / `item_name VARCHAR(100) NOT NULL`（检查项目名）/
`result_text VARCHAR(500)`（结果摘要）/ `reference_range VARCHAR(255)`（参考范围）/
`exam_date DATE` / `hospital VARCHAR(100)` / `department VARCHAR(100)` /
`attachments JSON`（`[{fileId, url}]`，≤3）/ `sort_no` / `operator_id` / 审计字段。
索引：`idx_report_checklist(checklist_id, deleted)`。

### 1.3 `aftercare_advice`（医嘱要点条目）

`checklist_id` / `order_id` / `elder_id` /
`advice_type VARCHAR(20) NOT NULL`（`ck_aftercare_advice_type IN ('MEDICATION','RECHECK','PRECAUTION','OTHER')`）/
`medicine_name VARCHAR(100)` / `frequency VARCHAR(50)` / `time_points VARCHAR(100)` /
`content VARCHAR(500) NOT NULL`（要点正文）/ `sort_no` / `operator_id` / 审计字段。
索引：`idx_advice_checklist(checklist_id, deleted)` · `idx_advice_medication(order_id, advice_type)`。

### 1.4 `aftercare_followup`（复诊条目）

`checklist_id` / `order_id` / `elder_id` / `followup_date DATE NOT NULL` /
`period VARCHAR(10)`（`ck_aftercare_followup_period IN ('AM','PM','ANY')`）/
`hospital VARCHAR(100)` / `department VARCHAR(100)` /
`status VARCHAR(20) NOT NULL DEFAULT 'PENDING'`（`ck_aftercare_followup_status IN ('PENDING','DONE','CANCELLED')`）/
`done_time DATETIME` / `remark VARCHAR(255)` / `operator_id` / 审计字段。
索引：`idx_followup_scan(followup_date, status, deleted)`（提醒扫描）· `idx_followup_checklist(checklist_id, deleted)`。

### 1.5 上限（`nianglin.aftercare.*` 可调）

| 项 | 默认 | 错误码 |
|---|---|---|
| 检查报告条目 | ≤20 | `13008` |
| 医嘱要点条目 | ≤20 | `13008` |
| 复诊条目 | ≤10 | `13008` |
| 每条报告附件 | ≤3 | `13007` |
| 单个附件 | ≤10 MB，jpg / png / webp / pdf | `13007` |

---

## 二、接口列表

### 1. 读取清单

`GET /api/aftercare/order/{orderId}`　权限：FAMILY / COMPANION / ELDER（`requireInvolved`）

返回清单容器 + 三类条目。**清单尚未创建时返回 `data: null`**（不是 `13001` —— 「这一单还没建清单」是正常状态）。

> 因全局 `default-property-inclusion: non_null`，`data` 为空时该字段**不会出现在 JSON 里**，
> 前端按 `res.data == null`（含 undefined）判断即可。

**响应**

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "id": 9001,
    "orderId": 1001,
    "elderId": 2001,
    "remark": "老人当天精神不错，全程配合",
    "lastOperatorId": 3001,
    "lastOperateTime": "2026-12-03 10:20:00",
    "createTime": "2026-12-03 09:00:00",
    "updateTime": "2026-12-03 10:20:00",
    "reportCount": 2,
    "adviceCount": 1,
    "followupCount": 1,
    "editable": true,
    "reports": [
      {
        "id": 9101,
        "checklistId": 9001,
        "orderId": 1001,
        "itemName": "血常规",
        "resultText": "已出报告，未见明显异常项",
        "referenceRange": null,
        "examDate": "2026-12-03",
        "hospital": "示例医院",
        "department": "内科",
        "attachments": [{ "fileId": "f_8001", "url": "/uploads/202612/abc.pdf" }],
        "createTime": "2026-12-03 09:10:00",
        "updateTime": "2026-12-03 09:10:00"
      }
    ],
    "advices": [
      {
        "id": 9201,
        "checklistId": 9001,
        "orderId": 1001,
        "adviceType": "MEDICATION",
        "adviceTypeLabel": "用药",
        "medicineName": "示例药名",
        "frequency": "每日两次",
        "timePoints": "08:00,20:00",
        "content": "按就诊医院交代的用法服用",
        "createTime": "2026-12-03 09:20:00",
        "updateTime": "2026-12-03 09:20:00"
      }
    ],
    "followups": [
      {
        "id": 9301,
        "checklistId": 9001,
        "orderId": 1001,
        "followupDate": "2026-12-17",
        "period": "AM",
        "periodLabel": "上午",
        "hospital": "示例医院",
        "department": "内科",
        "status": "PENDING",
        "statusLabel": "待复诊",
        "doneTime": null,
        "remark": null,
        "createTime": "2026-12-03 09:30:00",
        "updateTime": "2026-12-03 09:30:00"
      }
    ]
  }
}
```

| 字段 | 说明 |
|---|---|
| `editable` | 当前用户能否写（订单状态门禁 + 角色），前端据此决定是否渲染编辑入口 |
| `reportCount` / `adviceCount` / `followupCount` | 三类条目数（供列表与时间线展示） |
| `attachments[].url` | **仅作标识，不可直连** —— `/uploads/**` 对 `AFTERCARE_REPORT` 已被守卫拦截，读取走 `GET /api/aftercare/report/{id}/attachment/{fileId}` |
| `adviceTypeLabel` / `periodLabel` / `statusLabel` | 后端下发的中文标签（前端 `labels.js` 仅兜底） |

**错误场景**：`13004` 与该订单无关 · `3001` 订单不存在 · `403` ADMIN（含读）。

### 2. 创建清单（幂等）

`POST /api/aftercare/order/{orderId}`　权限：FAMILY / COMPANION

已存在则返回现有清单（不报冲突、不产生第二行）。响应同 §1。

**错误场景**：`13002` 订单状态不允许（`PENDING` / `ACCEPTED`）· `13004` 无关方。

### 3. 更新清单备注

`PUT /api/aftercare/order/{orderId}`　权限：FAMILY / COMPANION

请求体 `{ "remark": "…" }`（≤500，过敏感词）。成功时刷新 `lastOperatorId` / `lastOperateTime`。

**错误场景**：`13001` 清单尚未创建 · `13002` · `13004`。

### 4. 检查报告条目

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/aftercare/order/{orderId}/report` | 新增 |
| PUT | `/api/aftercare/report/{id}` | 编辑 |
| DELETE | `/api/aftercare/report/{id}` | 软删除 |

请求体（新增 / 编辑同构）：

```json
{
  "itemName": "血常规",
  "resultText": "已出报告，未见明显异常项",
  "referenceRange": null,
  "examDate": "2026-12-03",
  "hospital": "示例医院",
  "department": "内科"
}
```

`itemName` 必填（≤100）；其余可空。**附件不在本接口上传**，走 §6。

**错误场景**：`13001` 清单未创建 · `13002` · `13003` 条目不存在或已删除 · `13004` · `13008` 条目数超限。

### 5. 医嘱要点条目

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/aftercare/order/{orderId}/advice` | 新增 |
| PUT | `/api/aftercare/advice/{id}` | 编辑 |
| DELETE | `/api/aftercare/advice/{id}` | 软删除 |

请求体：

```json
{
  "adviceType": "MEDICATION",
  "medicineName": "示例药名",
  "frequency": "每日两次",
  "timePoints": "08:00,20:00",
  "content": "按就诊医院交代的用法服用"
}
```

`adviceType` 取值 `MEDICATION`（用药）/ `RECHECK`（复查）/ `PRECAUTION`（注意事项）/ `OTHER`；
`content` 必填（≤500）。

> **入参只过 `SensitiveWordUtil`，不过 `ComplianceCheckUtil`**（ADR-0027 §四）：
> 医嘱转述是用户数据，平台不产生建议。命中敏感词返回 `6003`。

**错误场景**：`13001` · `13002` · `13003` · `13004` · `13008` · `6003` 含敏感词。

### 6. 复诊条目

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/aftercare/order/{orderId}/followup` | 新增 |
| PUT | `/api/aftercare/followup/{id}` | 编辑 |
| DELETE | `/api/aftercare/followup/{id}` | 软删除 |
| PUT | `/api/aftercare/followup/{id}/status` | 标记 `DONE` / `CANCELLED` |

请求体（新增 / 编辑）：

```json
{
  "followupDate": "2026-12-17",
  "period": "AM",
  "hospital": "示例医院",
  "department": "内科",
  "remark": null
}
```

`followupDate` 必填且**不得早于今天**（`13005`）；`period` 取 `AM` / `PM` / `ANY`。

状态标记请求体 `{ "status": "DONE" }`。`DONE` / `CANCELLED` 为**终态**，
终态条目既不能改内容也不能改回 `PENDING`（`13006`）。

**错误场景**：`13001` · `13002` · `13003` · `13004` · `13005` · `13006` · `13008`。

### 7. 检查报告附件（专属端点）

`POST /api/aftercare/report/{id}/attachment`　权限：FAMILY / COMPANION

`multipart/form-data`，字段名 `file`。**专属端点，不走通用上传**
（`FileBizType.AFTERCARE_REPORT` 刻意不进通用白名单，照 `CHECKIN` 先例）。

- 单文件 ≤10 MB；类型 `image/jpeg` / `image/png` / `image/webp` / `application/pdf`，
  **按文件头（magic bytes）判定，不信任前端 `Content-Type`**。
- 每条报告最多 3 个附件（`13007`）。
- 成功后把 `{fileId, url}` 追加进该条目的 `attachments`。

**响应** `{ "fileId": "f_8001", "url": "/uploads/202612/abc.pdf", "size": 204800 }`

**错误场景**：`13003` 条目不存在 · `13004` 无关方 · `13007` 数量或格式超限。

### 8. 读取检查报告附件（受控）

`GET /api/aftercare/report/{id}/attachment/{fileId}`　权限：FAMILY / COMPANION / ELDER（`requireInvolved`）

返回文件字节流（服务端转发，OSS 模式下**不 302**，因此不产生可泄露的直链）。
响应头带 `X-Content-Type-Options: nosniff` 与 `Content-Disposition: inline`。

> **为什么必须走本端点**：`UploadAccessGuardFilter` 已把 `AFTERCARE_REPORT` 加入受控读取名单，
> `/uploads/**` 直连一律 403 —— 否则决策「ADMIN 不可见」形同虚设。

**错误场景**：`13003` · `13004` · `13007`（`fileId` 不属于该条目）。

---

## 三、复诊提醒（定时任务，非 HTTP）

- **触发**：**每小时**扫描（`AftercareFollowupScheduler`），沿用 `ExamPrepScheduler` 四件套：
  `@ConditionalOnProperty` 开关 + cron + `RedisLockUtil.tryLock` + 方法内吞异常。
- **扫描口径**：`aftercare_followup` 中 `deleted = 0 AND status = 'PENDING'`
  且 `followup_date` ∈ {今天, 明天}，`LIMIT 500`（绕开分页插件 `maxLimit=100`）。
- **两档**：
  - `D1`（复诊前 1 天）：`followup_date = 明天`，全天可发。
  - `D0`（复诊当天）：`followup_date = 今天`，**仅在 08:00–10:00 窗口内发**
    （`nianglin.aftercare.day-of-window-start` / `-end`，用 `ClockConfig` 的 `Clock` 判定）。
- **收件人**：下单家属 + 就诊老人本人（ELDER 账号缺失时静默跳过）；`bizId = orderId`、`bizType = AFTERCARE`。
- **幂等与补偿**：Redis `aftercare:remind:{followupId}:{D1|D0}:{followupDate}` `SET NX`，TTL 48 小时；
  **键先占后发，发送失败立即释放** —— 否则一次 DB 抖动就让这一档永久丢失。
- **文案**：只陈述事实「{when}（{followupDate}）{时段}在{医院}（{科室}）有复诊安排」，
  两侧尾句不同 —— **家属侧**尾句「可在订单详情查看诊后清单」+ `linkUrl` → `/family/order/{orderId}`；
  **老人侧**尾句「具体以就诊医院要求为准」+ `linkUrl` → `/elder/health`。
  两侧出站前各自过 `ComplianceCheckUtil` 词表（命中即拦截，宁可不发）。
- **两侧是两个独立消息类型，不是 `audience` 占位符分流**：
  家属 = `AFTERCARE_FOLLOWUP_REMIND`、老人 = `AFTERCARE_FOLLOWUP_REMIND_ELDER`（两者 `bizType` 都是 `AFTERCARE`）。
  原因是 `MessageTemplateUtil#linkUrl` 的签名只有 `(type, bizId)`，拿不到受众，
  而两侧落点确实不同 —— 与 `ELDER_SOS` / `ELDER_SOS_FAMILY` 同一套理由。
- **用户自由文本不进消息**：只带日期 / 时段 / 医院 / 科室，`remark` 不进正文
  （消息会长期留在消息中心，自由文本带进去就收不回来）。
- **提醒不改状态**：`PENDING` 条目被提醒后仍是 `PENDING`；只有家属标记 `DONE` / `CANCELLED` 才结束。
- **失败隔离**：单条失败只记日志，不中断整批。
- **渠道**：仅站内信，**不发短信**。

---

## 四、合规红线（本模块专属）

1. **两套词表，按内容来源分流**（ADR-0027 §四）：
   - 平台自产文案（提醒模板 / 页面标注 / 打印件 / 本文档 / FAQ）→ `ComplianceCheckUtil`，命中即拦；
   - 用户录入内容（药名 / 频次 / 时间点 / `content` / 结果摘要 / 备注）→ 仅 `SensitiveWordUtil`。
2. **不由 LLM 生成任何清单内容**；助手侧仅静态 FAQ 应答（`FAQ_PLATFORM`）。
3. **所有展示面带免责**：「家属/陪诊员转述，不构成医疗建议，以就诊医院为准」。
4. **不做健康判断**：时间线条目只陈述计数与复诊状态，不出现「偏高 / 异常 / 建议」。
5. **禁词**：平台文案不得命中 `backend/src/main/resources/compliance/medical-advice-words.txt`。

---

## 五、隐私与附件安全

1. 附件走专属端点 + `requireInvolved` 归属校验；`AFTERCARE_REPORT` **不进通用上传白名单**。
2. `UploadAccessGuardFilter` 拦截名单包含 `AFTERCARE_REPORT`：`/uploads/**` 直连一律 403。
3. OSS 模式对象 private + 短期签名（默认 600 秒）：**前端每次渲染都重新走业务端点取字节**，
   禁止缓存永久 URL、禁止写进对外物料。
4. **日志只打** `orderId` / `checklistId` / `itemId` / `fileId` / `bizType` / `operatorId`；
   **不打**检查项目名、结果、药名、姓名、手机号、身份证号、原始文件名。
5. localStorage 不写任何清单内容。
6. 全名豁免台账（`docs/agents/business-rules.md` §4.6）**不需要新增行** —— 清单不返回老人全名。

---

## 六、验收标准

- [ ] `IN_SERVICE` 及之后可创建清单并录入三类条目；`PENDING` / `ACCEPTED` 返回 `13002`
- [ ] 同一订单重复创建返回同一条清单（不产生第二行）
- [ ] 家属 / 陪诊员 / 老人可读；无关方一律 `13004`；**ADMIN（含读）一律 403**
- [ ] ELDER 任何写操作 403（`ElderReadOnlyInterceptor` 兜底）
- [ ] 报告可上传 jpg / png / webp / pdf（≤3 个、≤10MB）；`/uploads/**` 直连被 403 拦
- [ ] 含「剂量」「处方」的医嘱要点能正常保存；含「加微信」的要点返回 `6003`
- [ ] 复诊日期为明天 → 家属与老人各收到 1 条 `D1` 站内信；同档重复扫描不重发
- [ ] 当天 08:00–10:00 再收 1 条 `D0`；窗口外不发送；发送失败后下一轮可补发
- [ ] 标记 `DONE` / `CANCELLED` 后不再提醒；终态条目不可再改（`13006`）
- [ ] 提醒文案过 `ComplianceCheckUtil`，命中即拦；提醒不改 `status`
- [ ] 清单出现在老人健康时间线（`诊后清单` 类目）与「就医过程存证凭证」打印包
- [ ] 医嘱含药名时，转用药计划草稿以清单为线索预填；小结与清单都空时 `summaryMissing = true`
- [ ] `python tools/ai_flow/gate_check.py`（尤其 `--only error-codes` / `md`）与 `python tools/check_docs.py` 全绿
- [ ] Knife4j 可见全部 `/api/aftercare/**` 契约

---

## 七、变更记录

| 版本 | 日期 | 变更内容 |
|---|---|---|
| v1.0.0 | 2026-12-03 | 首版：清单容器 + 三类条目 CRUD + 报告附件专属端点 + 复诊两档提醒（ADR-0027） |
