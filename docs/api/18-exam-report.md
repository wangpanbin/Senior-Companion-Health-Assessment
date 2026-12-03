# 18 · 报告资料库（电子健康档案 · 既往检查报告归档）

> **定位**：给既往的检查报告、化验单建立一个集中归档，陪诊员到院后可直接出示，减少老人翻找纸质单据。
>
> **合规红线（必须先读）**：本模块**只做归档与展示**，不做任何解读。
> 接口**不得**返回「结论 / 建议 / 异常判定 / 参考区间对比」类字段；
> `ocrText` 只做**原样文字归档**，用于检索与出示，不得据此生成任何判断。
> 所有读接口的响应体都带 `disclaimer`，前端必须在页面上展示。

---

## 0 · 与既有能力的关系

| 既有 | 复用方式 |
|---|---|
| `POST /api/file/upload`（`bizType` 必填） | **新增 `bizType=EXAM_REPORT`**；仅白名单加一个枚举值，不改上传实现 |
| `sys_file` 表 | 报告文件的物理落盘与元数据仍由它承载，`exam_report.file_id` 外键式引用（逻辑关联，不建物理外键） |
| `ElderService#requireAccessible` | 家属侧访问老人档案的统一守卫，本模块直接复用，不另写一套归属判定 |

支持的文件类型：**PDF**、**JPG / PNG**（与 §10-file-upload 的类型白名单一致，不允许其它扩展名）。

---

## 1 · 数据模型 `exam_report`（Flyway `V25`）

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | bigint PK | |
| `elder_id` | bigint NOT NULL | 报告所属老人；访问守卫的主体 |
| `file_id` | varchar(64) NOT NULL | 指向 `sys_file`，**唯一**（一个文件只归一次档） |
| `file_type` | varchar(16) NOT NULL | `PDF` / `IMAGE`（由后端按扩展名判定，不接受前端传入） |
| `title` | varchar(100) NOT NULL | 报告名称，如「血常规」「胸部 CT」 |
| `report_type` | varchar(32) | `LAB` 化验 / `IMAGING` 影像 / `OTHER`；可空 |
| `hospital` | varchar(100) | 出具医院；可空 |
| `report_date` | date | 报告日期；可空（老人常记不清，不强制） |
| `ocr_text` | mediumtext | OCR 归档文本，**原样**存储 |
| `ocr_status` | varchar(16) | `NONE` / `PENDING` / `DONE` / `FAILED`，默认 `NONE` |
| `upload_by` | bigint NOT NULL | 上传人 user_id |
| `remark` | varchar(200) | 备注；可空 |
| `create_time` / `update_time` / `deleted` | | 同其它表，逻辑删除 |

索引：`idx_elder_date (elder_id, report_date)`；`uk_file (file_id)`。

> **为什么 `file_type` 由后端判定**：前端传什么都不能作为白名单依据；扩展名判定与上传侧保持一致，避免出现「上传时是 jpg、归档时声称是 pdf」。

---

## 2 · 接口一览

所有接口前缀 `/api`，响应统一 `Result<T>`（`{ code, message, data, success }`）。

| # | 方法 | 路径 | 说明 | 角色 |
|---|---|---|---|---|
| 1 | POST | `/api/file/upload` | 上传报告文件（`bizType=EXAM_REPORT`） | FAMILY |
| 2 | POST | `/api/exam-report` | 建归档记录 | FAMILY |
| 3 | GET | `/api/exam-report` | 分页列表（按老人，可按标题/医院搜索） | FAMILY / ELDER / COMPANION / ADMIN |
| 4 | GET | `/api/exam-report/{id}` | 详情（含 `ocrText`、受控读取地址） | 同上 |
| 5 | DELETE | `/api/exam-report/{id}` | 逻辑删除 | 上传人 / 绑定家属 / ADMIN |
| 6 | GET | `/api/exam-report/{id}/file` | 受控读取原件（流式、内联） | 同 #3 |

> 上传（#1）不新建接口，只把 `EXAM_REPORT` 加进 `FileBizType` 白名单。
>
> ⚠️ **ELDER 只读**：项目硬规则「老人账号只读」，故建档（#2）与删除（#5）仅 FAMILY 可用；
> 老人本人可以**看**（#3/#4/#6），不能建也不能删。这是与全局规则一致的口径，
> 不要因为「报告是他自己的」就放开写权限。

---

### 2.1 `POST /api/exam-report`

请求：

```json
{
  "elderId": 401,
  "fileId": "9f2c0b7e4a1d4c5e8b3a7f6d2e1c0b9a",
  "title": "血常规",
  "reportType": "LAB",
  "hospital": "海南省人民医院",
  "reportDate": "2026-08-20",
  "remark": "复查用"
}
```

校验：

| 情况 | 结果 |
|---|---|
| `fileId` 不存在 / `biz_type` 不是 `EXAM_REPORT` / 不属于当前用户 | `PARAM_ERROR(400)` |
| `title` 空白或 > 100 字 | `PARAM_ERROR(400)` |
| `reportType` 不在枚举内 | `PARAM_ERROR(400)` |
| 老人档案不存在或无权访问 | `ELDER_NOT_FOUND(2001)` |
| 该 `fileId` 已归档过 | `PARAM_ERROR(400)`（`uk_file` 兜底） |

响应 `data`：同 2.3 的详情结构。

---

### 2.2 `GET /api/exam-report`

查询参数：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `elderId` | long | 是 | 老人 ID |
| `keyword` | string | 否 | 模糊匹配 `title` / `hospital` |
| `reportType` | string | 否 | 过滤类别 |
| `page` | int | 否 | 默认 1 |
| `size` | int | 否 | 默认 10，上限 50 |

响应 `data`：`PageResult<ExamReportVO>`，**列表不返回 `ocrText`**（体积大，只在详情给）。

```json
{
  "total": 12, "page": 1, "size": 10, "pages": 2,
  "records": [
    {
      "id": 1001,
      "elderId": 401,
      "title": "血常规",
      "reportType": "LAB",
      "reportTypeLabel": "化验",
      "fileType": "PDF",
      "hospital": "海南省人民医院",
      "reportDate": "2026-08-20",
      "fileUrl": "/api/exam-report/1001/file",
      "ocrStatus": "DONE",
      "uploadByName": "家属01",
      "createTime": "2026-08-21 10:00:00"
    }
  ]
}
```

---

### 2.3 `GET /api/exam-report/{id}`

响应 `data`：

```json
{
  "id": 1001,
  "elderId": 401,
  "title": "血常规",
  "reportType": "LAB",
  "reportTypeLabel": "化验",
  "fileType": "PDF",
  "hospital": "海南省人民医院",
  "reportDate": "2026-08-20",
  "fileUrl": "/api/exam-report/1001/file",
  "ocrText": "……（OCR 原样文本，可能为空）",
  "ocrStatus": "DONE",
  "uploadByName": "家属01",
  "remark": "复查用",
  "createTime": "2026-08-21 10:00:00",
  "disclaimer": "本资料库仅归档与展示您上传的报告原件，不提供任何解读、结论或用药建议，请以医生意见为准。"
}
```

| 情况 | 结果 |
|---|---|
| `id` 不存在或已删除 | `NOT_FOUND(404)` |
| 无权访问该老人 | `ELDER_NOT_FOUND(2001)` |

---

### 2.4 `DELETE /api/exam-report/{id}`

逻辑删除。仅**上传人本人 / 该老人的绑定家属 / ADMIN** 可删；其他人 `FORBIDDEN(403)`。

> 删除只删归档记录，**不删物理文件** —— 物理文件可能被同一老人的其它记录或聊天引用，清理交由独立的文件生命周期任务（不在本期）。

---

## 3 · 访问权限（本模块的核心约束）

| 角色 | 可见范围 |
|---|---|
| FAMILY | 仅其**绑定关系存在**的老人（`ElderService#requireAccessible`） |
| ELDER | 仅本人 |
| COMPANION | **仅当该老人存在一条本人接单、且处于 `ACCEPTED` / `IN_SERVICE` 的订单** —— 对应「到院出示」这一真实场景。`PENDING` 尚未分配陪诊员，不构成可见依据 |
| ADMIN | 只读全量（用于纠纷仲裁时核对材料） |

> ⚠️ 陪诊员的可见性是**订单驱动**的：订单结束（`COMPLETED` / `REVIEWED` / `CANCELLED`）后即不可再访问，
> 避免陪诊员长期留存老人病历。判定直接在 `companion_order` 上按 `elder_id + companion_id + 状态`
> 查一条，不复用 `OrderService#requireInvolved` —— 后者针对「某一笔订单」，而这里拿到的是老人。
> **列表、详情、受控读取三个读入口共用同一判定**（列表按 `elderId` 判，详情与读取按实体判）。

---

## 4 · OCR 的边界

- `ocr_status = NONE` 表示**未做 OCR**（默认）；`PENDING` 由独立任务推进，`DONE` / `FAILED` 为终态。
- OCR 只产出**原样文字**，写入 `ocr_text`；**不产出结构化指标、不做参考区间比对、不生成任何提示语**。
- 前端在展示 `ocrText` 时，必须与原件并列展示，并保留第 2.3 节的 `disclaimer`。
- **不做 OCR 也不影响功能可用**：没有 OCR 时列表与详情照常展示原件。这是刻意的降级设计 —— OCR 只是检索增强。

---

## 5 · 前端落点

| 位置 | 内容 |
|---|---|
| `family/elder-health.vue` | 健康档案页嵌入 `ExamReportPanel`：列表 + 上传弹窗 + 详情抽屉三合一，上传与建档都在弹窗内完成，不再单开上传页 |
| `components/health/ExamReportPanel.vue` | 面板本体；原件预览走 axios blob → `objectURL`，抽屉关闭时 `revokeObjectURL` |

**本期只有家属端一个落点**：老人端健康页与陪诊员执行页的只读入口未做 ——
陪诊员到院出示目前通过家属已授权的详情页 / 接口完成，页面入口留到下一迭代。

**必须常驻免责声明**（《设计定位》§5.2 的页面级免责条已有组件 `NlComplianceBar`，直接复用）。

---

## 6 · 本期不做

- 报告解读 / 指标趋势 / 异常标注 —— **红线明确禁止**
- OCR 之外的自动分类（靠用户手填 `reportType`）
- 物理文件的级联删除与回收站
- 报告分享给第三方（微信/短信）—— 涉及隐私外发，需单独评审
