# 3 · 前端编码规范（ESLint 9 + Prettier 3 为基线）

> 本文件是 `AGENTS.md` **§3** 的落地位置；小节编号与拆分前一致，其它文档里的 `AGENTS.md §3.N` 引用照旧可用。

---

## 3.1 风格基线

格式化的取值（分号 / 引号 / 行宽 / 缩进 / 尾逗号 / 箭头括号 / 行尾）以 `frontend/.prettierrc.json` 为准，本文不抄。

## 3.2 ESLint 9 扁平配置

规则以 `frontend/eslint.config.js` 为准。判据是 `pnpm run lint:check` 0 警告，跑法见 [`verify-checklist.md`](verify-checklist.md)。

## 3.3 Vue 3 + Vite 项目约定

- **全部用 `<script setup>`**（Composition API），**不要**写 Options API。
- 组件文件名 PascalCase（`BasicLayout.vue`），目录按业务归类。
- 路由用 `() => import('@/views/...')` 懒加载。
- Pinia store 现有 `app.js` / `user.js` 是 options 风格，新增 store **保持一致**；先用现有两个 store 试，确认复用不了再新建 `store/modules/<name>.js`。
- 状态值与后端枚举一致（`ELDER` / `FAMILY` / `COMPANION` / `ADMIN`）。

## 3.4 SCSS / 样式

- 编译期令牌在 `frontend/src/styles/variables.scss`，运行期 CSS 自定义属性在 `frontend/src/styles/index.scss` 的 `:root`。组件的**令牌名以 `index.scss` 为准**，本文不抄清单（抄了必漂移）。
- **不要**在 `vite.config.js` 里配 SCSS `additionalData` 全局注入（项目刻意避免，会触发 Sass 模块循环错误）。需要变量时显式 `@use '@/styles/variables.scss' as *;`。
- Element Plus 主题通过 `index.scss` 里的 `--el-color-primary: var(--nl-primary-text);` 等覆盖实现。

### 3.4.1 `var(--nl-*)` 的令牌名必须真实存在、且不写 fallback

由 `gate_check.py --only css-tokens` 强制（违规时按报错信息给出的替换动作改）。新增令牌的三步顺序见 [`doc-sync.md`](doc-sync.md) 的「新增 / 修改样式令牌」行。

## 3.5 适老化（老人模式）硬约束（M11 验收）

| 项 | 数值 / 实现 |
|---|---|
| 老人模式基线字号 | ≥ 18px（`--nl-font-body` 在 `elderly-mode` 下切到 `$elderly-font-min`） |
| 可点击元素最小高度 | ≥ 48px（`$elderly-touch-min`，按下 `--nl-touch-min` 切换） |
| 文字对比度 | ≥ 4.5:1（WCAG AA，`$elderly-contrast-ratio`） |
| 老人模式触发方式 | `<html>` 上加 class `elderly-mode`（由 `appStore.applyElderlyClass()` 维护，**不要**靠刷新页面） |
| 老人模式菜单 | `meta.elderlyHidden: true` 的路由隐藏 —— **仅后台侧栏**（`layouts/AdminLayout.vue`）消费该 meta；移动端底部 TabBar（`components/NlAppTabBar.vue`）是硬编码的，新增移动端路由要自己在 TabBar 里排除 |
| 核心流程点击次数 | ≤ 3 次 |
| 老人模式生效范围 | **仅 Mobile 形态（视口 < 768px）**；Desktop 形态下开关禁用并隐藏 |

新增样式时**必须考虑**老人模式下的可读性 / 可点击性。涉及字号、按钮、表格、菜单时，**先看** `elderly.scss` 是怎么改 CSS 变量的，跟着改而非重复写硬编码。

> **普通形态的触控区下限是 44px，不是 48px**（2026-11-23 决策，见 [`design.md`](../design/design.md) v1.3）：
> 窄屏密集场景（列表、表格操作列）按 **≥44px** 兜底 —— 44px 是 WCAG 2.2 / Apple HIG 的通行下限，
> 而 48px 会把列表每行再撑高 24px，与 VISUAL_DENSITY=6 冲突。
> **上表那条 ≥48px 只约束老人模式**（`elderly.scss` 里 `--nl-touch-min` 切到 48px），两者不冲突。

**桌面端豁免（`docs/adr/0007` Q4 = II，2026-09-18 决策）**

上表的 ≥18px 字号与 ≥48px 触控区是**按 390 宽手机屏定制的基线**，不是全站通用值。老人模式**只在 Mobile 形态生效**：

- 18px 正文 + 56px 按钮套进 Desktop 的 720px 居中列会破坏信息密度，而 Desktop 形态本身不是老人主场景；
- 因此视口 ≥ 768px 时**禁用并隐藏**开关，Desktop 形态不需要满足上表数值。

新增老人模式代码**不得绕过**这条豁免（三重防御落在 `appStore.setElderlyMode()` / `applyElderlyClass()` / `styles/elderly.scss`，改之前先读那三处）；也不要在 Desktop 形态下「顺手支持」老人模式，或为绕过豁免而在 `elderly.scss` 里写媒体查询。

## 3.6 Axios 封装与接口调用

- 业务代码**只能** `import request from '@/utils/request'`，由 `gate_check.py --only frontend-imports` 强制。
- token 注入、公开接口的 `skipAuth: true`、响应拆包、业务错误提示、401 刷新与并发刷新队列，**全部已在 `frontend/src/utils/request.js` 实现** —— 业务代码直接 `await api.xxx()` 取数据，不判 `res.code`、不自己写刷新。

## 3.7 Pinia 状态

- `userStore`：登录态与角色 getter；userInfo 只缓存 `id / username / nickname / role / avatar`，**禁止**写完整手机号 / 身份证号。
- `appStore`：UI 全局（`title / sidebarMode / elderlyMode`）。**没有**全局 loading 计数器，三态反馈由页内承担（`NlSkeleton` 加载中 / `NlEmpty` 空 / `NlEmpty type="network"` 失败重试）。要加全局进度就做成真能被观察的实现（请求拦截器计数 + 顶部条），不要再往 store 里放一个没人订阅的计数器。

## 3.8 localStorage 读写

- 所有 key 集中在 `frontend/src/utils/auth.js`（key 名以该文件为准），**不要**在业务代码里散写 `localStorage.setItem('xxx', ...)`。
- `clearAuth()` 是清空登录态的唯一入口，登出 / 401 都用它。
- **禁止**写入密码、身份证号、完整手机号。

## 3.9 路由与守卫

- 路由表集中在 `frontend/src/router/routes.js`，每个路由必须带 `meta.module`（对应 `docs/plan/plan.md` 的模块编号）。
- 角色守卫在 `router/index.js` 的 `beforeEach`，通过 `AUTH_ENABLED` 开关开启。
- `meta.roles` 为空数组表示所有已登录角色可访问；不要在路由组件内部再判角色。
- 老人模式下 `meta.elderlyHidden: true` 的路由会从菜单隐藏，但**仍可通过 URL 进入** —— 这是设计如此（老人模式下也需要排障入口）。
- **带 params 的路由**：`route.params.x` 必须是 `computed` + `watch` 重拉，不能快照成常量
  （Vue Router 4 同路由换 params 会复用组件实例，`onMounted` 不再触发）—— 详见
  [`interaction-checklist.md`](interaction-checklist.md) §0.2 / §1.1–1.3。
- 角色主页只有 `router/index.js` 的 `ROLE_HOME` 一份真源（`roleHomePath()` / `resolveRedirect()` 都从它派生），别处不许抄。

## 3.10 API 封装规则

- 函数命名用动词：`getXxx` / `listXxx` / `createXxx` / `updateXxx` / `removeXxx` / `acceptXxx` / `cancelXxx` / ...
- 新增 `src/api/<module>.js` 的登记（`src/api/index.js` 出口）与文件头要求由 `gate_check.py --only frontend-api` 强制，规则不再写进文档。
- **后端有端点但前端 0 调用**要显式记一笔（是「预留」还是「漏接」），不要让它默默躺着。历史上「用户可感知的功能断点」就是这么积起来的。

## 3.11 表单校验：一律 `el-form rules`

- **错误必须落在字段上**：用 `:model` + `:rules` + `prop`，提交前 `await formRef.value.validate()`。
  禁止「`if (!xxx) ElMessage.warning(...)` 然后 return」—— 提示只在屏幕顶部闪 3 秒，
  用户不知道该改哪个框，而且手写判断极易漏掉「全空格」这类输入。
- **跨字段联动**（上限 > 下限、两次密码一致）才写自定义 `validator`，仍挂在 `rules` 上，
  不要退回手写 if。
- **手写规则要 `trim()` 后再判**：`required` 对 `'   '` 是放行的；本项目多次踩过
  「空格通过前端 → 后端 `@NotBlank` 400」。
- 取值范围**从数据行读**（如运营参数的 `min` / `max`），不要在模板和 validator 里各抄一份。
- 提交函数里的 in-flight 锁必须在**任何 `await` 之前**同步置位（`validate()` 本身是 await）。
- **接口先行约定**：后端未交付前用 `Promise.resolve({...mock...})` 占位，但路径 / 参数 / 响应结构必须与 `docs/api/` 对齐，**不要**等后端写完再调。
