# 文档索引与真源台账（DOC-INDEX）

> **这张表是文档清单的唯一真源。** 新增 / 改名 / 删除文档时只改这里，不要在 README、`docs/README.md`
> 或各目录的 README 里再抄一份文件清单 —— 抄两份必然漂移。
>
> **「唯一真源事实」一列写的是这份文件**独家**负责的事实。别的地方只能引用它，不能复述它的内容。
> 同一事实出现在两处，以本表登记的那一份为准，另一处必须改成链接。
>
> 维护规则：
> 1. 「生成方式」为「脚本」的文件**禁止手改**，改生成脚本再重跑；首行带 `DO NOT EDIT` 标记。
> 2. 「核对日期」在每次改动该文件时更新；超过一个迭代未核对的，先复核再改。
> 3. 历史证据类（测试报告、评审记录、安全评估、归档计划）**保留当时的时态与数据是正确的**，
>    不参与现状一致性校验，也不允许被拿来当现状引用。

最后整表核对：2026-12-03

---

## 一、入口（4 份，只能有这 4 份）

| 路径 | 唯一真源事实 | 生成方式 | 负责人 | 核对日期 |
|---|---|---|---|---|
| `README.md` | 对外基线：项目定位、四角色价值、产品边界、界面演示、快速开始、接口速查、文档导航 | 手写 | 文档维护 | 2026-12-21 |
| `AGENTS.md` | 编码红线（合规 / 隐私 / 产品边界）、细则索引、验收命令、Git 分支模型 | 手写 | 文档维护 | 2026-12-12 |
| `GLOSSARY.md` | 领域术语与命名（中文名 ↔ 代码标识符）；同义词禁用表 | 手写 | 文档维护 | 2026-12-03 |
| `CHANGELOG.md` | 版本变更记录；**旧表述、进度时态、已废止口径的唯一落点** | 手写 | 文档维护 | 2026-12-03 |

## 二、代码里的真源（文档引用它们，不复制内容）

| 路径 | 唯一真源事实 | 生成方式 | 负责人 | 核对日期 |
|---|---|---|---|---|
| `backend/sql/V*.sql` | 表结构、索引、种子数据（`docs/db/` 的上游） | 手写迁移 | 后端 | 2026-12-03 |
| `backend/sql/V19__service_sku.sql` | 服务 SKU 的价格与履约参数（文档里的金额必须落在此集合内） | 手写迁移 | 后端 | 2026-12-03 |
| `backend/.../constant/OrderStatus.java` | 订单状态机五态与允许迁移（`canTransitTo`） | 手写 | 后端 | 2026-12-03 |
| `backend/.../exception/ResultCode.java` | 错误码码值与含义（与 `docs/api/README.md` 总表双向一致） | 手写 | 后端 | 2026-12-03 |
| `backend/.../resources/compliance/*.txt` | 医疗建议禁用词 / 敏感词 / 固定拒答模板（Java 与 Python 共读） | 手写 | 后端 | 2026-12-03 |
| `frontend/src/router/routes.js` | 页面编号与路由映射（与 `docs/design/design.md` 双向一致） | 手写 | 前端 | 2026-12-03 |
| `frontend/src/styles/variables.scss` | 视觉令牌唯一来源（`--nl-*`） | 手写 | 前端 | 2026-12-03 |
| `ai-service/knowledge/faq.json` | FAQ 条目、标准答案、`source` + `anchor`（锚点过期即 CI 红） | 手写 | AI 服务 | 2026-12-03 |
| `backend/pom.xml` / `frontend/package.json` / `ai-service/requirements.txt` | 依赖清单（新增依赖需报批） | 手写 | 后端 / 前端 / AI | 2026-12-03 |
| `frontend/package.json` 的 `engines.node` | Node 版本下限（README 与 CI 只引用） | 手写 | 前端 | 2026-12-03 |
| `.github/workflows/ci.yml` + `tools/ai_flow/gate_check.py` | CI 门禁清单（文档里不另抄一份「共 N 项」） | 手写 | 文档维护 | 2026-12-03 |

## 三、docs/ 里的真源文档

| 路径 | 唯一真源事实 | 生成方式 | 负责人 | 核对日期 |
|---|---|---|---|---|
| `docs/plan/plan.md` | 模块拆分 M0–M14、各模块验收标准、环境要求 | 手写 | 工程 | 2026-12-03 |
| `docs/plan/银龄伴诊项目计划书.md` | 课程立项依据（17 周 / 6 迭代 / 交付物），只读不改 | 手写（原文） | 工程 | 2026-12-03 |
| `docs/prd/PRD.md` | 产品视角总纲：角色、能力地图、范围边界 | 手写 | 产品 | 2026-12-03 |
| `docs/prd/PRD-V3.x-*.md` | 各版产品需求（版本口径，引用时注明版本号） | 手写 | 产品 | 2026-12-03 |
| `docs/api/README.md` | 接口全局约定、统一响应、错误码总表、变更记录 | 手写 | 后端 | 2026-12-03 |
| `docs/api/NN-<module>.md` | 单个模块的接口契约（路径 / 入参 / 出参 / 错误场景） | 手写 | 后端 | 2026-12-03 |
| `docs/adr/NNNN-*.md` | 单条架构决策的背景 / 决策 / 后果；编号只增不改 | 手写 | 架构 | 2026-12-03 |
| `docs/design/design.md` | 视觉规范、设计令牌、页面编号 M-xx / W-xx | 手写 | 前端 | 2026-12-03 |
| `docs/spec/metric-dictionary.md` | 指标字典人读面（与机器面 CI 比对） | 手写 | 后端 | 2026-12-03 |
| `docs/spec/已实现功能汇总.md` | 功能条目与实现落点的对应关系（功能 ↔ 端点 / 页面 / 契约）；不复制阈值、金额、错误码、页面编号 | 手写 | 文档维护 | 2026-12-03 |
| `docs/agents/backend-conventions.md` | 后端分层与编码规范 | 手写 | 后端 | 2026-12-12 |
| `docs/agents/frontend-conventions.md` | 前端分层与编码规范 | 手写 | 前端 | 2026-12-12 |
| `docs/agents/business-rules.md` | 订单状态机、打卡、老人账号、脱敏豁免台账 | 手写 | 后端 | 2026-12-12 |
| `docs/agents/database.md` | Flyway 迁移与数据初始化规则 | 手写 | 后端 | 2026-12-12 |
| `docs/agents/testing.md` | 测试分层与质量门禁 | 手写 | 工程 | 2026-12-12 |
| `docs/agents/git-workflow.md` | 分支模型、提交信息、标签口径（含 Git 标签与产品版本映射） | 手写 | 工程 | 2026-12-12 |
| `docs/agents/api-first.md` | 接口先行的先后顺序 | 手写 | 后端 | 2026-12-12 |
| `docs/agents/doc-sync.md` | 改完代码要同步哪些文档 | 手写 | 文档维护 | 2026-12-12 |
| `docs/agents/modules.md` | 共享模块索引（新增能力前先查） | 手写 | 后端 | 2026-12-03 |
| `docs/agents/FRONTEND_CONTRACT.md` | 前后端联调契约、数据结构与 E2E 前置 | 手写 | 前端 | 2026-12-03 |
| `docs/agents/interaction-checklist.md` | 前端交互自查清单 | 手写 | 前端 | 2026-12-03 |
| `docs/agents/verify-checklist.md` | 交付前自检顺序与判据 | 手写 | 文档维护 | 2026-12-03 |
| `docs/agents/local-runbook.md` | 本地演示造数、跑测前置、Redis / Flyway 坑、日志清理 | 手写 | 工程 | 2026-12-03 |
| `docs/user-guide.md` | 四角色操作手册 | 手写 | 产品 | 2026-12-03 |
| `docs/screenshots/` | README 界面演示配图（当前版本真实界面，演示种子数据，已脱敏或遮蔽） | 手工采集并压缩 | 文档维护 | 2026-12-21 |
| `docs/deployment.md` | 部署步骤、profile 与 fail-closed 配置、排障表 | 手写 | 工程 | 2026-12-03 |
| `docs/db/README.md` 及 `01`–`04` | 由 DDL 生成的 ER 图 / 数据字典 / 索引 / 种子说明 | **脚本**（`backend/sql/tools/gen_db_docs.py`） | 后端 | 2026-12-03 |
| `docs/perf-baseline.md` | 性能基线：后端延迟与 SQL 条数的测量方法、成本模型、当前基线、已知天花板；前端首屏产物体积口径 | 手写（数字由 `tools/perf/` 脚本现取） | 工程 | 2026-12-08 |

## 四、历史证据（只读，不参与现状校验）

这些文件保留**当时**的日期、数据与措辞是正确行为；引用它们时必须同时说明「这是某时的证据」，
不能当作现状。

| 路径 | 内容 | 生成方式 | 负责人 | 核对日期 |
|---|---|---|---|---|
| `docs/reports/**` | 验收 / 联调 / 各迭代测试 / 压测 / 复盘 | 手写（一次性） | 工程 | 2026-12-03 |
| `docs/review/**` | 逐版本评审记录 | 手写（一次性） | 评审人 | 2026-12-03 |
| `docs/security/**` | 安全评估报告 | 手写（一次性） | 安全 | 2026-12-03 |
| `docs/plan/archive/**` | 收敛迭代存档 | 手写（一次性） | 工程 | 2026-12-03 |
| `docs/plan/convergence-*.md`、`gap-closure-*.md`、`desktop-adapt-*.md`、`ui-rework.md` | 专项收敛 / 缺口关闭 / 适配计划 | 手写（一次性） | 工程 | 2026-12-03 |
| `docs/spec/closure-2026-11/**`、`docs/spec/V*-tickets.md` | 收口工单与迭代工单 | 手写（一次性） | 工程 | 2026-12-03 |
| `docs/diagrams/**` | 架构图 / 用例图 / 原型图 | 手写 + 渲染 | 工程 | 2026-12-03 |
| `plans/**` | 会话级专项计划（未入库的临时产物在 `.scratch/`） | 手写（一次性） | 工程 | 2026-12-03 |
| `projects/**` | 答辩 / 汇报报告素材归档工作区（`sources/` 为仓库文档当时的拷贝，快照只读） | 生成（pptx 报告流程） | 文档维护 | 2026-12-15 |

## 五、机器核对

```powershell
python tools/check_docs.py        # 链接 / ADR 编号 / 本机路径 / 术语 / 生成物表头 / 端口重复
python tools/ai_flow/gate_check.py # 全部静态门禁（列表用 --help，不要在这里抄一份）
python tools/gen_frontend_registrations.py --check  # Element Plus 按需注册表是否与模板一致
python tools/perf/frontend_bundle_probe.py --check tools/perf/frontend-baseline.json  # 首屏 JS 体积
python tools/repo_metrics.py      # 端点 / Controller / 表 / 路由等规模数字现取
```

`check_docs.py` 的豁免目录（`docs/plan/archive`、`docs/reports`、`docs/review`、`plans` 等）
就是上表第四节；新增历史证据目录时同步改脚本里的 `ARCHIVE_PREFIXES`，不要靠人记。
