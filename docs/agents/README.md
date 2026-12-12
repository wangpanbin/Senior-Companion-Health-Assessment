# docs/agents/ · AI 协作契约区

> 给**在仓库里协作的 AI 工具**看的约定。与产品 / 工程文档（`../prd/`、`../plan/`）不同，这里回答的是「AI 该怎么读文档、怎么留痕迹」。
>
> 文档清单的唯一真源是 [`../DOC-INDEX.md`](../DOC-INDEX.md)；编码细则的入口索引是根 `AGENTS.md` §0.3（按需加载，不再在本页抄一份表格）。
> 术语唯一真源是根 `GLOSSARY.md`，消费方式见 [`domain.md`](domain.md)。

| 文件 | 作用 | 消费方 |
|---|---|---|
| [`domain.md`](domain.md) | 领域文档消费规则 —— 探索代码前先读哪些文件、术语表的唯一真源在哪、什么情况下该记 ADR | `/domain-modeling`、`/tdd` 等技能 |
| [`FRONTEND_CONTRACT.md`](FRONTEND_CONTRACT.md) | 前后端联调契约 —— 字段、鉴权、错误码、E2E 夹具与账号口令出处 | 前端实现 · E2E 套件 · 后端联调 |
| [`interaction-checklist.md`](interaction-checklist.md) | 交互流程验收清单 —— 跳转路径 / 按钮反馈 / 表单校验 / 空态异常 | 改 `frontend/` 交互前 |
| [`modules.md`](modules.md) | 共享模块索引 —— 发订单号 / 读订单成 VO / 判用药桶 分别「该问谁」；含「什么时候该写 ADR」的判据 | 新增能力前 · code review |
| [`designs/`](designs/) | 模块设计评审（M4–M10） | 改对应模块前先读 |
| [`local-runbook.md`](local-runbook.md) | 本地演示造数、跑测前置、Redis / Flyway 排障、清日志 | 起环境 / 排查本地问题时 |
| [`issue-tracker.md`](issue-tracker.md) · [`triage-labels.md`](triage-labels.md) | Issue 管理与分诊标签 | AI 建 / 查 / 分诊 issue 时 |
| [`verify-checklist.md`](verify-checklist.md) | **交付前自检** —— 命令项 + 判据 + 人工判断项 | 每轮改动收尾 |
| [`PLAN_BACKEND.md`](PLAN_BACKEND.md) · [`AUDIT_BACKEND_2026-09-16.md`](AUDIT_BACKEND_2026-09-16.md) · [`BUG_LIST.md`](BUG_LIST.md) · [`FIXTURE_ROLLBACK_PLAN.md`](FIXTURE_ROLLBACK_PLAN.md) | 历史归档与前序计划 | 需要追溯当时的计划 / 缺陷时读，不作现状口径 |
| [`daily-ai-workflow.md`](daily-ai-workflow.md) | 判断某个重复活该不该交给 AI、怎么下指令 | 派活前 |
