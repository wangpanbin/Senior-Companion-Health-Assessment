<!-- ppt-master-schema: design-spec/v1 -->
# 银龄伴诊第三次迭代暨最终总结复盘 - Design Spec

## I. Project Information

| Item | Value |
| --- | --- |
| Project Name | 银龄伴诊 · 第三次迭代暨最终总结复盘 |
| Canvas Format | PPT 16:9（1280×720） |
| Page Count | 18 |
| Primary Language | zh-CN |
| Target Audience | 软件工程课程设计的评阅教师、答辩老师与同学，已听过前两次迭代，无需重复基础知识。 |
| Communication Intent | 先复盘第三次迭代的增量与证据，再如实说明未达目标和验证边界，最终回答项目是否形成完整、可交接的交付。 |
| Desired Audience Outcome | 听众能说清项目解决什么问题、采用什么技术、v6.0 之后新增了什么，并认可成果与不足都有可复核证据。 |
| Core Message / Ask / Action | 银龄伴诊在第三次迭代中，从主链可验收推进到服务可运营、诊后可举证、交付可验证；完整不等于功能多，而是说到的有证据、没做到的讲清楚。 |
| Delivery Context | 主要为有主讲的 12–15 分钟课堂最终答辩；次要为会后独立阅读和项目归档。 |
| Artifact Afterlife | 作为课程终稿答辩材料、项目交接说明和后续维护基线。 |
| Reading Mode | balanced |
| Content Strategy | 允许把长篇报告重组为演示型页面，但保留所有关键数字、版本口径、性能未达目标与验证边界；不把历史截图冒充本轮新增功能。 |
| Design Style | 暖纸证据链：结论先行，编辑式标题与细规则、真实截图、数据新闻式来源行共同构成克制可信的最终复盘。 |
| AI Image Acquisition Path | not applicable |
| Generation Mode | continuous |
| Spec Refinement | disabled |
| Speaker Notes | enabled — final Stage-2 proactive policy |
| Custom Animations | disabled — final Stage-2 proactive policy |
| Narration Audio | disabled — final Stage-2 proactive policy |
| Created Date | 2026-12-15 |

## II. Canvas Specification

| Property | Value |
| --- | --- |
| Format | ppt169 |
| Dimensions | 1280 × 720 |
| viewBox | `0 0 1280 720` |
| Margins | 左右 64 px；上 48 px；下 40 px |
| Content Area | x=64–1216；y=48–680；页脚与来源行位于底部安全区 |

## III. Visual Theme

### Theme Style

- **Mode**: custom
- **Mode References**: pyramid
- **Mode Behavior**: 以 pyramid 为唯一叙事骨架：开场先给“从可验收到可运营、可举证、可验证”的结论，主体按范围→增量→证据→偏差→交接推进；每页标题写判断句，数据页同时给出来源与未达目标。
- **Visual style**: custom
- **Visual Style References**: editorial, data-journalism
- **Visual Style Behavior**: 以 editorial 建立标题、边注、细分隔线与不对称栏网格，以 data-journalism 承载性能对照、测试口径和来源行；暖纸色大面积留白，截图置于克制的窗口框中，陶土橙只标当前状态与关键变化。
- **Theme**: 暖纸证据链。跨页使用“证据轨”母题：页眉短规则 + 当前页编号 + 来源行；版本、履约与三次迭代页可让同一轨道继续推进，但每页独立可读。
- **Tone**: 克制、诚实、专业、有收尾感；不庆功化，不用夸张口号掩盖缺口。

### Color Scheme

| Role | HEX | Purpose |
| --- | --- | --- |
| Background | #F2EEE7 | 全套暖纸底色 |
| Secondary background | #FAF7F1 | 截图窗口、信息面板与表格底色 |
| Primary | #1E1B18 | 主标题、核心数字与关键轮廓 |
| Accent | #C0562F | 当前节点、差异、关键结论；不大面积铺色 |
| Secondary accent | #2F7D6D | 已完成、正向改进、健康协同 |
| Body text | #302A26 | 正文与主要标签 |
| Secondary text | #6F645C | 注释、来源、次级说明 |
| Divider | #D8CFC2 | 分隔线、表格线与窗口边框 |
| Surface | #FAF7F1 | 卡片与图表承载面 |
| Grid | #E7DFD3 | 图表网格与弱分隔 |
| Positive | #2F7D6D | 改善、通过、已完成 |
| Warning | #8A6116 | 未达目标、效度威胁、注意事项 |
| Negative | #A43F2B | 越界、拒绝与真实缺陷 |

## IV. Typography System

### Font Plan

| Role | Character (Reference) | Primary | English if non-English | Fallback tail |
| --- | --- | --- | --- | --- |
| Title | 有力、紧凑、适合判断句 | SimHei | Arial | sans-serif |
| Body | 中性、清晰、适合投影与会后阅读 | Microsoft YaHei | Arial | sans-serif |
| Data | 等宽数字感、精确 | Arial | Arial | sans-serif |
| Footnote | 克制、可读 | Microsoft YaHei | Arial | sans-serif |

- **Title stack**: SimHei, Arial, sans-serif
- **Body stack**: Microsoft YaHei, Arial, sans-serif
- **Data stack**: Arial, sans-serif
- **Footnote stack**: Microsoft YaHei, Arial, sans-serif
- **Role rationale**: Data 用 Arial 的 lining figures 保持版本号与指标数字清楚；Footnote 沿用正文中文面孔但缩小并降低视觉权重。

### Font Size Hierarchy

| Purpose | Anchor Size (px) |
| --- | ---: |
| Body | 24 |
| Title | 42 |
| Subtitle | 32 |
| Annotation | 18 |
| Lead | 30 |
| Footnote | 16 |
| Display | 64 |
| Data | 28 |

## V. Layout Principles

### Deck-wide Direction

- **Hierarchy direction**: 页眉编号/章节 → 判断式标题 → 主证据（截图、结构或图表）→ 解释与限制 → 来源行。
- **Composition tendency**: 封面和结论页大留白；功能页以“一个主截图 + 一个解释侧栏”或“两个对照证据”为主；数据页围绕图表而非卡片堆叠。
- **Cross-page continuity**: 左上角章节编号与右下页码稳定；证据轨在 P05–P06、P16 出现并推进；同一事实只在一个主页面完整展开。
- **Spacing posture**: balanced；P01/P02/P18 更开放，P04/P12/P13/P16 信息密度较高但不牺牲字号。
- **Spacing anchors**: page margin 64 px；block gap 24 px；column gutter 32 px；corner radius 12 px；body leading 36 px。

## VI. Icon Usage Specification

- **Primary bundled library**: tabler-outline
- **Stroke Width**: 2

| Icon Path | Suitable Scenarios |
| --- | --- |
| icons/tabler-outline/heart.svg | 健康协同、关怀定位 |
| icons/tabler-outline/users.svg | 四角色、家庭协作 |
| icons/tabler-outline/clipboard-list.svg | 清单、判据、交付项 |
| icons/tabler-outline/map-pin.svg | 履约位置与距离 |
| icons/tabler-outline/chart-bar.svg | 性能、运营指标 |
| icons/tabler-outline/shield-check.svg | 权限、隐私、合规 |
| icons/tabler-outline/git-branch.svg | Git 区间、版本与标签 |
| icons/tabler-outline/database.svg | 数据库与迁移 |
| icons/tabler-outline/device-mobile.svg | 移动端、适老化 |
| icons/tabler-outline/settings.svg | 配置、运营参数、工程门禁 |
| icons/tabler-outline/circle-check.svg | 已验证、完成状态 |
| icons/tabler-outline/alert-triangle.svg | 未达目标、边界与风险 |
| icons/tabler-outline/file-text.svg | 报告、ADR、接口契约 |
| icons/tabler-outline/arrow-right.svg | 流程推进与阶段关系 |

## VII. Visualization Reference List

| Page | Family | Template | Usage |
| --- | --- | --- | --- |
| P09 | table | feature_matrix | 对比四角色对诊后清单的读写权限与阶段限制 |
| P12 | table | metric_table | 对比四层测试的规模、职责与实跑口径 |
| P13 | chart | dumbbell_chart | 展示三项 p95 与两项首屏体积的改前改后差异 |
| P16 | table | comparison_matrix | 对比三次迭代的目标、方法、代价与沉淀 |

## VIII. Image Resource List

| Filename | Dimensions | Ratio | Purpose | Type | Image pattern | Crop Policy | Acquire Via | Status | Reference | text_policy | page_role |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| service-catalog.png | 3840×2160 | 1.78 | P07 六类服务与价格的真实界面证据 | Screenshot | 服务目录作为页面主证据，聚焦服务名称、参考时长和价格 | adaptive | user | Existing | walkthrough-video/assets/shots/ch2-step1-sku-picked.png；仅裁空白与无关头部，必须保留六类服务及价格 | none | local |
| order-scenarios.png | 3840×2160 | 1.78 | P07 场景包与费用说明的真实界面证据 | Screenshot | 与服务目录形成下单前→确认时的连续证据 | adaptive | user | Existing | walkthrough-video/assets/shots/ch2-step3-confirm.png；必须保留照护场景、费用说明和线下结算提示 | none | local |
| companion-checkpoints.png | 750×1624 | 0.46 | P08 六节点顺序打卡与当前状态证据 | Screenshot | 手机全图竖向展示，与家属侧地图构成双视角 | no-crop | user | Existing | walkthrough-video/assets/shots/ch4-node2-arrive.png | none | local |
| family-map-aftercare.png | 3840×2160 | 1.78 | P08 家属端直线距离、更新时间与诊后区域证据 | Screenshot | 聚焦地图卡片和距离文案，与陪诊员手机截图并列 | adaptive | user | Existing | walkthrough-video/assets/shots/ch5-family-map.png；必须保留直线距离、更新时间和非导航声明 | none | local |
| elder-health.png | 750×1624 | 0.46 | P09 健康记录只读与“不做健康判断”边界证据 | Screenshot | 手机全图作为诊后数据汇入健康侧的边界旁证 | no-crop | user | Existing | walkthrough-video/assets/shots/ch7-elder-health.png | none | local |
| admin-review-ruling.png | 3840×2160 | 1.78 | P10 评价单向裁定、理由和通知规则证据 | Screenshot | 对话框为视觉焦点，周边原生注释说明治理闭环 | adaptive | user | Existing | walkthrough-video/assets/shots/ch6-admin-ruling-dialog.png；必须保留裁定理由和单向裁定说明 | none | local |
| image_002.png | 1440×923 | 1.56 | P11 家属工作台角色证据 | Screenshot | 四角色界面矩阵中的家属视图 | no-crop | user | Existing | C32-迭代3-报告-银龄伴诊.docx 图 1 | none | local |
| image_003.png | 1440×901 | 1.60 | P11 陪诊员接单大厅角色证据 | Screenshot | 四角色界面矩阵中的陪诊员视图 | no-crop | user | Existing | C32-迭代3-报告-银龄伴诊.docx 图 2 | none | local |
| image_004.png | 1440×911 | 1.58 | P11 老人只读首页角色证据 | Screenshot | 四角色界面矩阵中的老人视图 | no-crop | user | Existing | C32-迭代3-报告-银龄伴诊.docx 图 3 | none | local |
| admin-dashboard.png | 3840×2160 | 1.78 | P11 管理端数据看板角色证据 | Screenshot | 四角色界面矩阵中的管理员视图 | adaptive | user | Existing | walkthrough-video/assets/shots/ch8-admin-dashboard.png；保留数据看板标题与核心指标 | none | local |

## IX. Content Outline

### Part 1: 项目定位与复盘范围

#### Slide 01 - 银龄伴诊：第三次迭代暨最终总结复盘

- **Audience move**: 从“又是一次功能汇报”→知道这是以证据和边界为核心的最终收尾。
- **Relationships**: 项目名与第三次迭代/最终总结是层级关系；复盘区间限定后续全部内容。
- **Composition**: 大留白封面，一条六节点证据轨从标题下方延伸，当前终点用陶土橙标记。
- **Title**: 银龄伴诊
- **Core message**: 把一次陪诊，做成可追踪、可举证、可交接的服务。
- **Content**: 第三次迭代暨最终总结复盘 · 老年人就医陪诊与用药协同管理平台 · 复盘范围 Git v6.0..HEAD · 2026-11-18—2026-12-15。
- **Cover impact**: 绑定 hook“把一次陪诊，做成可追踪、可举证、可交接的服务。”；完整项目名与副标题保留为原生文本。
- **Motion suggestion**: 六节点证据轨可作为后续 P05/P06 版本轨的 Morph 候选；仅建议，不启用自定义动画。

#### Slide 02 - 第三次迭代完成的是三次跃迁

- **Audience move**: 从等待功能清单→先掌握本轮结论与整体规模。
- **Relationships**: 三条跃迁并列支撑总论；规模数字描述同一 Git 区间而非三条跃迁的各自产出。
- **Composition**: 上方一句总结，中部三条跃迁，下方四个规模锚点。
- **Title**: 从“主链可验收”，走向可运营、可举证、可验证
- **Core message**: 第三次的重点不是继续堆功能，而是让服务能定价、诊后能留证、交付能被机器复核。
- **Content**: 可运营＝六类 SKU / 报价与价格快照 / 评价与反馈治理 · 可举证＝六节点履约 / 直线距离 / 诊后清单与报告资料库 · 可验证＝四层测试 / 九类门禁 / 性能探针与撤回清单 · 216 次提交 / 16 个功能标签 / 179 个端点 / 39 张表。
- **Fact IDs**: 无外部 facts.json；数字来源为当前 HEAD 的 Git 与 repo_metrics 实测。

#### Slide 03 - 项目定位：四角色围绕一张订单协同

- **Audience move**: 从“老年健康 App”这一宽泛印象→理解陪诊状态机、角色责任和产品红线。
- **Relationships**: 老人—家属—陪诊员—管理员通过订单发生 link；下单→接单→履约→诊后→评价具有 order；三条红线约束全部角色与链路。
- **Composition**: 中央一张订单主链，四角色分布两侧，底部三条边界横贯全页。
- **Title**: 不是诊断工具，而是四角色协同的陪诊证据链
- **Core message**: 平台把线下服务拆成可追踪状态、可核对凭证和明确责任，而不是替医生做判断。
- **Content**: 老人＝只读查看 / SOS 等显式例外 · 家属＝下单 / 绑定 / 诊后协同 · 陪诊员＝接单 / 打卡 / 服务记录 · 管理员＝资质 / 改派 / 结算 / 治理 · 主链＝下单→接单→六节点履约→诊后→评价 · 边界＝不诊断与用药建议 / 隐私最小化 / 不在线支付、不路线导航、不自由 IM。

#### Slide 04 - 技术栈与架构：单体保事务，旁路隔离模型风险

- **Audience move**: 从技术名词堆砌→理解每项选型对应的业务约束。
- **Relationships**: 浏览器只与后端 /api 通信；后端连接 MySQL/Redis/存储并通过 HTTP 调用助手；四层测试从外部验证各进程；模块化单体内部按域分包。
- **Composition**: 左侧三进程架构流，右侧六层技术栈与选型理由。
- **Title**: 模块化单体保证事务一致，旁路助手隔离模型风险
- **Core message**: 订单、执行、用药、诊后共享事务边界；AI 故障不能拖垮主链。
- **Content**: 前端＝Vue 3.5 / Vite 6 / Element Plus 2.13 / Pinia / Router / Axios / Sass · 后端＝JDK 21 / Spring Boot 3.3.5 / Security / JWT / MyBatis-Plus · 数据＝MySQL 8 / Redis / Flyway V1–V26 · 存储＝本地磁盘与 OSS 双实现 / 私有对象 / 受控读取 · 助手＝Python 3.12 / FastAPI / LangChain / 本地 FAQ 降级 · 测试＝JUnit 5 / Mockito / Vitest / Playwright / pytest · 不拆微服务的原因＝4 人 17 周与跨域事务成本。

#### Slide 05 - 复盘口径：Git v6.0 不是产品 V6.0

- **Audience move**: 从版本号可能混淆→能准确复述本稿统计窗口与数字出处。
- **Relationships**: Git 标签与产品版本存在映射；v6.0 与 HEAD 限定起止；16 个功能标签属于该区间；当前未打标提交也属于最终收尾。
- **Composition**: 左侧大号映射，右侧区间数据，底部完整取数命令。
- **Title**: 先统一口径：本稿只讲 `v6.0..HEAD`
- **Core message**: Git v6.0 是产品 V5.0 快照，本稿覆盖 v6.1–v7.6 及后续未打标收尾，不重复此前主链。
- **Content**: 起点＝v6.0 / dbb70c7 / 2026-11-18 / 产品 V5.0 · 终点＝HEAD / 1339df8 / 2026-12-15 · 216 次提交 · 2052 个文件变更 · 16 个功能标签 · 行变更只描述仓库规模，不解释为业务代码量 · 命令＝`git rev-list --count v6.0..HEAD` / `git diff --shortstat v6.0..HEAD` / `python tools/repo_metrics.py`。
- **Motion suggestion**: P01 的证据轨在这里转化为版本区间轨，起点与终点是 Morph 候选。

### Part 2: v6.0 之后的增量与真实界面

#### Slide 06 - 十六个标签形成四段收敛

- **Audience move**: 从 216 次提交的噪声→看懂本轮四个阶段的逻辑顺序。
- **Relationships**: 四阶段具有时间 order；每个标签 membership 到唯一阶段；未打标收尾与 v7.6 之后提交属于第四阶段。
- **Composition**: 横向四阶段时间轴，每段只保留代表性标签与成果。
- **Title**: 16 个标签不是堆功能，而是“基线→治理→闭环→终稿”
- **Core message**: 本轮先修工程与交互基础，再补治理和位置，随后完成业务闭环，最后补诊后、性能与交付证据。
- **Content**: 11/18–11/23＝v6.1–v6.3 / 依赖与 Node 对齐 / 触控 44px / 窄屏溢出 · 11/25–11/27＝v6.4–v6.9 / 评价裁定 / 产品反馈 / 实时位置 / 健壮性 · 11/28–12/02＝v7.0–v7.6 / 业务收口 / UI 重构 / 登录与 landing / 常用陪诊员六维匹配 · 12/05–12/15＝诊后清单 / 性能第一轮 / 九类门禁 / no-prose / 场景包 / 报告资料库 / 终稿。
- **Motion suggestion**: 版本区间轨扩展为四阶段，当前进度由左向右推进；仅作为 Morph 候选。

#### Slide 07 - 服务商品化：六类 SKU 统一报价与历史快照

- **Audience move**: 从“服务类型只是下拉选项”→理解价格、必填字段、打卡节点与历史订单都由同一 SKU 契约驱动。
- **Relationships**: 服务目录与订单确认具有下单顺序；SKU 连接报价、场景、状态校验；场景包只影响准备清单，不影响价格与状态。
- **Composition**: 服务目录为主截图，订单确认局部为第二证据，右侧或底部三条决策说明。
- **Title**: 六类可配置 SKU，让价格不再由前端常量维护
- **Core message**: 服务费由后端报价并在下单事务内快照；管理员改价不改历史订单，代办类服务不再强制选科室。
- **Content**: 六类＝全程陪诊 / 半程陪同 / 短时陪诊 / 代取报告 / 代取药 / 代送资料 · SKU 同时配置基础价 / 夜间加价 / 参考时长 / 必填打卡节点 / 科室医院要求 / 距离阈值 · 三类照护场景＝异地就医协助 / 孕产陪诊 / 术后复查随访 · 结算边界＝线上记账、线下结算、平台不代收 · ADR-0025。
- **Images**: service-catalog.png 与 order-scenarios.png；两图按“选服务→确认订单”排列，保留关键标签。

#### Slide 08 - 履约与位置：同一距离口径，明确不做导航

- **Audience move**: 从“地图功能越完整越好”→理解最小可用扩围与可核对凭证的价值。
- **Relationships**: 陪诊员打卡与家属查看通过同一订单和距离函数 link；六节点有严格 order；位置共享暂停与降级是正常状态分支。
- **Composition**: 左侧手机六节点全图，右侧地图焦点截图，中间或底部用三条规则连接。
- **Title**: 六节点打卡与实时位置，共用同一距离真源
- **Core message**: 家属看到的距医院直线距离与打卡校验使用同一函数和坐标系；只做直线距离，不提供 ETA 或路线导航。
- **Content**: 节点＝出发 / 到达医院 / 就诊中 / 取药 / 离开医院 / 完成服务 · 顺序不可回退 / 同节点只打卡一次 / 超距离拒绝 · 坐标＝WGS84 入参 / 渲染前转 BD09 · 位置＝Redis 最新点 TTL 300 秒 / 轨迹抽稀 / 角色过滤 · 体验＝共享可暂停 / 无 AK、加载失败、超时三级降级 / 降级仍保留文字距离 · ADR-0022。
- **Images**: companion-checkpoints.png 为手机全图；family-map-aftercare.png 聚焦地图和距离文案，两图构成同一订单双视角。

#### Slide 09 - 诊后闭环：记录事实，不替医生下结论

- **Audience move**: 从“诊后小结等于诊断结论”→理解数据模型、权限和健康档案之间的边界。
- **Relationships**: 报告/医嘱/复诊三类条目 parent 到一单一清单；清单 link 到健康时间线、报告资料库与用药草稿；角色×读写权限形成 contrast；复诊两档提醒具有时间 order。
- **Composition**: 左侧三类条目汇入清单并分出三条去向，右侧权限矩阵与手机健康页边界证据。
- **Title**: 诊后清单把一次服务延长到复诊与长期健康档案
- **Core message**: 平台只保存“查了什么、医生说了什么、什么时候复查”，刻意没有结论、建议或异常判定列。
- **Content**: 三类条目＝报告 / 医嘱要点 / 复诊时间 · 三个去向＝健康时间线第 5 类 / 既往报告受控归档 / 用药要点转草稿 · 两档提醒＝前 1 天 + 当天早上 · 权限＝家属与陪诊员按规定阶段写 / 老人只读 / 管理员含读也不可访问 · 状态限制＝待接单与已接单不可写 · 存储＝业务端点鉴权 / 私有对象 / 禁止静态直连 · ADR-0027。
- **Visualization**: `aftercare-permissions` 为四角色×诊后权限矩阵，标明读写、阶段限制与管理员完全不可见。
- **Native-ready**: aftercare-permissions=yes
- **Images**: elder-health.png 保持手机全图，用作“健康数据只记录、不判断”的界面旁证，不声称截图展示已填写诊后清单。

#### Slide 10 - 运营治理：每个动作都有状态、理由与通知

- **Audience move**: 从“后台只是列表”→看到平台如何处理信任、反馈与匹配偏好。
- **Relationships**: 评价裁定、反馈处理、收藏匹配三条治理链并列；每条链内部有状态 order；裁定与评分/通知/日志 link。
- **Composition**: 评价裁定对话框为主证据，左侧或下方三条治理链及各自边界。
- **Title**: 运营治理由裁定、反馈和熟识度形成可审计闭环
- **Core message**: 治理不是管理员随意改数据，而是可说明、可通知、可留痕的规则化流程。
- **Content**: 评价＝仅有效→无效 / 理由必填 / 回写评分 / 双方站内信 / 操作日志 / 跨进程验证 · 反馈＝待处理→处理中→已采纳或未采纳 / 终态通知 / 不可回退 · 常用陪诊员＝每位老人最多 5 位 / 收藏幂等 / 熟识度权重 0.10 / 六维匹配 · 边界＝收藏只影响排序，管理员改派仍是唯一派单入口 · v6.4 / v6.6 / v7.6。
- **Images**: admin-review-ruling.png 聚焦裁定理由和单向规则；截图只证明评价治理，不用来冒充反馈或收藏界面。

#### Slide 11 - 四角色与适老化：同一套路由，不同权限与形态

- **Audience move**: 从功能抽象描述→直观看到四角色真实界面和统一设计约束。
- **Relationships**: 四个界面 membership 到同一前端路由体系；角色视图之间是 contrast；设计令牌与运行时老人模式共同作用于全部页面。
- **Composition**: 2×2 真实截图矩阵，每图一个角色标题与一句职责，底部适老化数字锚点。
- **Title**: 四角色共享一套路由，但权限与适老化各自落地
- **Core message**: 新能力优先嵌入既有页面；本轮增加四个业务域能力，路由仅从 54 增至 57。
- **Content**: 家属＝老人卡片 / 三个主入口 / 订单与免责说明 · 陪诊员＝资质状态 / 高额筛选 / 抢单 · 老人＝只读提示 / 大字与订单查看 · 管理员＝真实指标 / 趋势 / 治理入口 · 适老化＝基线字号≥18px / 可点区域≥44px / 对比度≥4.5:1 · 响应式＝移动与桌面同源断点 / 登录三页统一重构。
- **Images**: image_002.png、image_003.png、image_004.png、admin-dashboard.png 组成四角色矩阵；来源分别为 C32 报告与最终演示截图。

### Part 3: 质量证据与工程复盘

#### Slide 12 - 四层测试各自拦截不同风险

- **Audience move**: 从“测试很多”→理解每层能证明什么、不能证明什么。
- **Relationships**: 四层测试并列且互补；静态声明与实跑数量是 contrast；九类门禁与人工判断共同组成交付验收。
- **Composition**: 四层指标表为主体，底部单列口径纪律与人工检查。
- **Title**: 完整不是测试数量，而是每层都有明确判据
- **Core message**: 单测验证规则，端到端验证真实角色链路，跨进程断言验证真 HTTP、真库、真 Redis，门禁防止口径漂移。
- **Content**: 后端＝Surefire 实跑 2051 条 / 状态机 / 权限 / 脱敏 / 事务 / 并发 · 前端＝46 个单测文件 / 空态 / 重复提交 / 三态筛选 / 降级 · 浏览器 E2E＝35 个 spec / Playwright --list 展开 328 例 / 四角色与双形态 · 跨进程＝身份闸门 10 项 + 业务断言 / 推送 / 越权业务码 / 数据一致性 · 静态口径＝@Test 1663，不与 2051 混用 · 九类静态门禁＋文档一致性 · 人工判断＝语义等价 / 交互与老人模式。
- **Visualization**: `test-layers` 为四层测试指标表，行是测试层，列是规模、职责和证明边界。
- **Native-ready**: test-layers=yes

#### Slide 13 - 性能第一轮：改善有证据，未达标也留痕

- **Audience move**: 从“优化成功”这一模糊表述→能区分实测改进、原目标偏差和未做事项。
- **Relationships**: 每项改前与改后形成 contrast；三项 p95 共享 ms 单位，两项首屏共享 KB 单位；成本模型解释减少数据库往返与改进之间的 link。
- **Composition**: 两组哑铃图或等价的成对水平比较，右侧突出“目标 vs 实际”，底部来源与撤回清单。
- **Title**: 性能有改善，但原目标没有全部达成
- **Core message**: 同机同夹具含预热下，三项热接口 p95 降低 30%–39%，首屏 gzip 降低 37%；5 倍与减半目标未实现。
- **Content**: 结算列表＝31.91→20.75 ms / -35% · 后台订单列表＝21.08→12.77 ms / -39% · 家属订单列表＝25.81→18.12 ms / -30% · 首屏原始＝1271.8→775.7 KB / -39.0% · 首屏 gzip＝411.1→259.2 KB / -37.0% · 方法＝32 条热接口探针 / N+1 收敛 / V26 复合索引 / 按需注册 · 原目标＝p95 提升 5 倍 / 首屏减半 · 实际＝约 1.6 倍 / gzip -37% · 撤回与延后＝关语句日志 / 合并统计查询 / 异步日期选择器 / 按需样式 / 统一只读事务。
- **Visualization**: `p95-before-after` 表达三项接口改前改后；`bundle-before-after` 表达原始与 gzip 体积改前改后；两组分开使用各自单位。
- **Native-ready**: p95-before-after=no; bundle-before-after=no

#### Slide 14 - AI 协作：人定边界，门禁做裁判

- **Audience move**: 从“AI 提高了很多效率”的空话→看到 AI 产出如何被业务边界与测量纪律约束。
- **Relationships**: 规范层→实现层→验收层具有工作流 order；两个案例说明返工原因；no-prose 三条件对比是 contrast，不能推出因果优越性。
- **Composition**: 上方三层工作流，下方左案例右实验结论，实验用醒目但中性的“不可分辨”。
- **Title**: AI 缩短到第一版，门禁负责把它变成可交付
- **Core message**: 规则有真源、结果可机器验证、动作可逆时才整段交给 AI；业务语义和对外动作仍由人负责。
- **Content**: 规范＝AGENTS.md / ADR / 接口契约 · 实现＝编码助手补模块 / 测试 / 文档 · 验收＝本地与 CI 同命令 / 静态门禁 / 人审语义与体验 · 案例一＝AI 初版给诊后清单加入结论与异常字段，被产品红线否决并重设计 · 案例二＝按需注册不能只改入口，还要深引用与门禁防回退 · no-prose＝三条件九臂 / 修正探针后三组中位数均 10 / 9/9 行为一致 · 结论＝任务与评审均饱和，测量缺乏分辨力，不能宣称某套规范文本形态更优。

#### Slide 15 - 最终交付：代码、契约、证据和复跑入口同时归档

- **Audience move**: 从“项目做完=代码写完”→认可可交接、可复跑、可追溯的交付形态。
- **Relationships**: 代码、文档、测试、视频与报告共同 membership 到最终交付；取数命令与对应数字 link；终验记录和后续专项报告分别覆盖不同时间基线。
- **Composition**: 左侧交付物清单，右侧规模数字和复跑命令，底部时间基线说明。
- **Title**: 最终交付不止代码，还包括可复跑的证据
- **Core message**: 每个关键结论都能回到标签、ADR、接口契约、测试报告或性能原始记录。
- **Content**: 决策＝26 份 ADR · 契约＝16 篇接口文档 + 1 份指标字典 · 数据＝39 张表 / Flyway V1–V26 · 演示＝500 秒产品功能长片 / 真实界面截图 · 报告＝C23 第二轮 / C32 第三轮 / 业务终验 / 性能 / no-prose / 最终复盘清单 · 复跑＝`python tools/repo_metrics.py` / `tools\verify_all.ps1` / 后端 `mvn verify` / 前端 `pnpm verify:local` / 助手 pytest · 口径说明＝业务终验记录于 2026-11-28，后续诊后与性能成果以各专项报告为准，不把旧 PASS 冒充当前全量复跑。

### Part 4: 最终总结与交接

#### Slide 16 - 三次迭代真正演进的是工作方式

- **Audience move**: 从记住本轮功能→理解三次课程交付形成的可复用方法。
- **Relationships**: 三次迭代具有时间 order；每轮目标/方法/代价/经验形成 comparison；第三轮保留前两轮主链与判据并新增运营和证据要求。
- **Composition**: 三行或三列对比矩阵，第三轮用陶土橙标记，底部一句方法论收束。
- **Title**: 从“演示一遍”到“跑一遍”，再到“留下证据”
- **Core message**: 能被机器验证的东西，才是团队真正拥有的东西。
- **Content**: 迭代 1＝主链能跑通 / 状态机单入口 / 代价是权限脱敏与测试靠评审 / 经验是先做最小闭环 · 迭代 2＝主链可验收 / 判据先于代码 / 代价是两周补测试欠账 / 经验是旧债不补无法承载新能力 · 迭代 3＝可运营可举证可验证 / 单一事实源 / 性能基线 / 九类门禁 / 代价是页面变长与目标未全达 / 经验是偏差和撤回清单同样属于交付。
- **Visualization**: `iteration-comparison` 为三次迭代×目标/方法/代价/沉淀的比较矩阵。
- **Native-ready**: iteration-comparison=yes
- **Motion suggestion**: P06 的四阶段轨在这里抽象成三次迭代轨，第三轮高亮；仅作为 Morph 候选。

#### Slide 17 - 收尾不等于隐藏欠账：四项边界进入下一轮

- **Audience move**: 从成果认可→清楚知道哪些结论仍不能下、哪些工作最值得继续。
- **Relationships**: 四项欠账并列；每项现状与下一步形成 link；优先级从高到低为真实用户验证、性能目标、信息层级、区域与知识扩展。
- **Composition**: 四象限或四行“缺口→下一步”，语气中性，不使用失败大红屏。
- **Title**: 项目已收尾，但验证边界与产品欠账必须写清
- **Core message**: 最终总结的可信度来自不夸大：真实用户、性能目标、页面信息层级和运营视图仍有明确后续动作。
- **Content**: 真实老年用户＝本轮只有 3 位非团队同学代跑 / 下一步到社区做真实可用性测试 · 性能＝先量业务可接受上限，再定倍数目标 / 不沿用无依据的 5 倍与减半 · 订单详情＝嵌入式能力导致页面变长 / 下一步优化折叠、未读与信息层级 · 运营与知识＝补区域级运力视图 / 助手扩展到公开就诊须知 / 仍不做诊断与开方。

#### Slide 18 - 最终结论：说到的有证据，没做到的讲清楚

- **Audience move**: 从细节信息→带着一句最终判断离开，并知道项目可以答辩、归档与继续维护。
- **Relationships**: 三条最终成果共同支撑结论；遗留边界不削弱成果，而是构成可信交付的一部分。
- **Composition**: 大结论居中偏左，三条成果简短排布，底部“谢谢聆听·欢迎提问”和复盘区间。
- **Title**: 完整，不等于功能多
- **Core message**: 说到的都有证据，没做到的都说清楚。
- **Content**: 服务可运营＝能定价 / 能治理 / 能解释 · 诊后可举证＝有清单 / 有权限 / 有受控凭证 · 交付可验证＝有测试 / 有门禁 / 有复跑入口 · 收束语＝能被机器验证的东西，才是团队真正拥有的东西 · 银龄伴诊第三次迭代暨最终总结复盘 · Git v6.0..HEAD · 谢谢聆听，欢迎提问。
- **Closing impact**: 绑定 takeaway“说到的都有证据，没做到的都说清楚。”；结尾同时给出三项成果与提问入口，不做信息空白的致谢页。

## X. Speaker Notes Requirements

- **Generation**: enabled
- **Filename**: match each SVG filename under `notes/`
- **Content**: 每页备注以本页结论开场，再补充 2–4 句解释、数字口径或转场；所有数字与限制来自 sources/ 和 sources_factual_summary.md，不添加新事实；P13/P14/P17 必须保留未达目标与效度边界。
- **Total duration**: 13 分 30 秒左右，允许现场在 12–15 分钟内调整；截图页适当停顿，架构与表格页不逐字念。
- **Notes style**: 正式但口语化，适合课堂答辩；避免读报告、避免夸张营销语。
- **Presentation purpose**: 先复盘第三次迭代的增量与证据，再如实说明未达目标和验证边界，最终回答项目是否形成完整、可交接的交付。
