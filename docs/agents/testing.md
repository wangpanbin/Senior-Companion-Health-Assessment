# 6 · 测试与质量

> 本文件是 `AGENTS.md` **§6** 的落地位置；小节编号与拆分前一致。

---

## 6.1 后端单测（JUnit5 + Mockito）

- 单测位置 `backend/src/test/java/org/company/nianglin/`，包结构与 main 镜像。
- 测试方法命名：`methodNameShouldXxx`，类级别 `@DisplayName("中文场景")`。
- 业务 Service 优先用 Mockito 单测；Controller 层可以用 `@WebMvcTest` 做切片。
- 新增单测**优先**补**隐私脱敏**（`MaskUtil`）与**订单状态机**（`OrderStatus` / `OrderTransitionService`）这两类高风险回归。
- 验收用例：M2 必须覆盖 **4 角色 × 3 类接口（只读 / 写 / 管理）= 12 条越权用例**。

## 6.2 前端

- 单测落在 `frontend/src/__tests__/`（工具类 / store / 组合式函数）与
  `frontend/src/components/__tests__/`（共享组件）。**页面级不写单测**，靠下面的 Playwright 套件覆盖。
  用例份数以 `pnpm run test` 实跑输出为准，本文不抄数字。
- **E2E（Playwright）**：套件在 `frontend/e2e/`，跑法与前置见 `docs/agents/FRONTEND_CONTRACT.md` §13。
  改动登录态 / 路由守卫 / 页面主流程后，先跑 `pnpm exec playwright test specs/01-auth.spec.js`
  （含 F-01 两会话回归），再按影响面跑对应 spec。`playwright.config.js` 里 `video: 'off'`，**不需要 ffmpeg**。

## 6.2b 新增实体的两处登记（测试会挡）

新建带 `@TableName` 的实体后有两处必须同步，两处都已被自动检查覆盖，漏了会在 `mvn test` 阶段直接红：

| 登记处 | 不登记的现象 | 守它的测试 |
|---|---|---|
| `backend/sql/V*.sql`（建表） + `docs/db/`（重跑 `gen_db_docs.py`） | 库里有表、字典里没有 | 无自动检查；`docs/agents/database.md` 有约定 |
| `test/.../support/MybatisLambdaCache.ENTITY_CLASSES` | 纯 Mockito 单测**单独跑红、全量跑绿**（假绿，靠执行顺序决定成败） | `MybatisLambdaCacheCompletenessTest` |

## 6.3 静态检查

- 前端：`pnpm lint`（ESLint + Prettier）必须 0 警告，`pnpm format` 批量格式化；命令与判据见 [`verify-checklist.md`](verify-checklist.md)。
- 后端：Alibaba Java 规范插件在 `git commit` 前必须过（计划书要求），AI 输出 Java 时按以下硬要求自查：
  - 类、字段、方法注释齐全；
  - `static final` 常量命名 `UPPER_SNAKE_CASE`；
  - `Long` 比较必须 `L` 后缀；
  - 集合初始化必须指定容量；
  - `@Resource` / `@Autowired` 用构造注入（Lombok `@RequiredArgsConstructor` + `final`）。
