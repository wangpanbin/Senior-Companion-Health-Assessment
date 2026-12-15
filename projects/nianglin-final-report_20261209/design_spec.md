<!-- ppt-master-schema: design-spec/v1 -->
# 银龄伴诊最终汇报 - Design Spec

## I. Project Information

| Item | Value |
| --- | --- |
| Project Name | 银龄伴诊 · 老年人就医陪诊与用药协同管理平台 · 最终汇报 |
| Canvas Format | ppt169（1280 × 720，16:9） |
| Page Count | 21 |
| Primary Language | zh-CN |
| Target Audience | 软件工程课程设计评审老师与同学；已了解项目背景，重点看 v6.0 之后的迭代成果、工程质量与产品闭环 |
| Communication Intent | 先总体介绍项目定位与全貌，再重点汇报 v6.0 及以后的治理收口、履约补强、产品化与体验重构；最后总结成果与边界 |
| Desired Audience Outcome | 评审能看清项目从主流程跑通到治理闭环、体验重构的完整脉络，认可 v6.0 之后各模块的落地深度与工程门禁质量 |
| Core Message / Ask / Action | 银龄伴诊是四角色协同的就医陪诊与用药协同平台；v6.0 之后围绕信任治理、履约体验、产品化体验三条线完成了闭环收口与重构 |
| Delivery Context | 主讲式课堂最终汇报（约 15–20 分钟），PPT 同时作为会后留档材料 |
| Artifact Afterlife | 课程设计结项汇报留档、项目交接参考 |
| Reading Mode | balanced |
| Content Strategy | 以仓库 README / CHANGELOG / 验收报告为准，按确认大纲重组，不引入未在仓库中记录的功能与数字 |
| Design Style | 教育/医疗风稳重可信的商务浅色风，青蓝主色，产品截图作为证据嵌入 |
| AI Image Acquisition Path | not applicable（仅使用仓库已有 provided 截图，不生成 AI 配图、不联网找图） |
| Generation Mode | continuous |
| Spec Refinement | disabled |
| Speaker Notes | enabled — 课程主讲需要，每页讲稿要点；备注为补充讲解，不替代页面要点 |
| Custom Animations | enabled — 用户明确要求加入自定义动画；页面内按条目依次淡入，跨页连续单元做 Morph 候选，范围限于本 deck 内页面与对象 |
| Narration Audio | disabled — 无旁白音频需求 |
| Created Date | 2026-12-09 |

## II. Canvas Specification

| Property | Value |
| --- | --- |
| Format | ppt169 |
| Dimensions | 1280 × 720 |
| viewBox | `0 0 1280 720` |
| Margins | 上下 48px，左右 64px |
| Content Area | 1152 × 624（x:64–1216，y:48–672） |

## III. Visual Theme

### Theme Style

- **Mode**: briefing（汇报体：先结论后证据，逐模块给出落地事实）
- **Visual style**: custom — 浅色商务编辑风：白底 + 浅灰面板 + 细分割线，青蓝主色承担标题与强调，琥珀色点缀关键状态；卡片圆角克制，留白充足，截图带细边框与轻微阴影
- **Theme**: 医疗与教育场景的可信、稳重、清晰
- **Tone**: 专业、克制、可信，不做花哨渐变与装饰

### Color Scheme

| Role | HEX | Purpose |
| --- | --- | --- |
| Background | #FFFFFF | 页面主底 |
| Secondary background | #F4F7FA | 面板、卡片底、分区底色 |
| Primary | #1F6FB2 | 主标题、主强调、主色图形 |
| Accent | #E8913A | 关键状态、收藏/高亮、强调条目 |
| Secondary accent | #3FA7A0 | 辅助类别、健康/用药类标识 |
| Body text | #1D2430 | 正文与主要文字 |
| Secondary text | #5A6572 | 注释、说明、页脚、副标题 |
| Divider | #DCE4EC | 细分割线、卡片边框 |

## IV. Typography System

### Font Plan

| Role | Character (Reference) | Primary | English if non-English | Fallback tail |
| --- | --- | --- | --- | --- |
| Title | 稳重无衬线 | Microsoft YaHei | Arial | sans-serif |
| Body | 中性无衬线 | Microsoft YaHei | Arial | sans-serif |

- **Title stack**: Microsoft YaHei, Arial, sans-serif
- **Body stack**: Microsoft YaHei, Arial, sans-serif
- **Role rationale**: 数据/编号用与正文同族的 sans-serif 即可，不另起 monospace 角色；页脚沿用 Body 家族缩小一档。

### Font Size Hierarchy

| Purpose | Anchor Size (px) |
| --- | ---: |
| Body | 24 |
| Title | 38 |
| Subtitle | 28 |
| Annotation | 18 |
| Lead | 26 |
| Hero number | 44 |
| Footnote | 16 |

## V. Layout Principles

### Deck-wide Direction

- **Hierarchy direction**: 顶部标题 → 一句话结论 → 证据/截图/条目 → 收尾要点，视线自上而下
- **Composition tendency**: 内容页以「左要点 + 右截图」或「上下分区」为主，同模块卡片等宽并列；总览页用横向结构
- **Cross-page continuity**: 每页顶部统一标题栏与主色细横条；章节归属用左侧色标或小标签；页脚带项目名与页码
- **Spacing posture**: 整体开放，信息密的页面（P10/P11/P14/P19）适度收紧卡片间距
- **Spacing anchors**: 页边距 64px；块间距 24px；列间距 24px；卡片圆角 12px；正文行距 1.5

## VI. Icon Usage Specification

- **Primary bundled library**: tabler-outline，stroke_width 2
- **Brand-logo library**: 不使用（无真实品牌标识需呈现）

| Icon Path | Suitable Scenarios |
| --- | --- |
| tabler-outline/users | 四角色页角色标识 |
| tabler-outline/heartbeat | 健康/用药类条目 |
| tabler-outline/map-pin | 位置地图条目 |
| tabler-outline/shield-check | 治理/合规/门禁条目 |
| tabler-outline/settings | 工程底座与配置条目 |
| tabler-outline/star | 收藏/熟识度条目 |
| tabler-outline/alert-triangle | 风险/健壮性条目 |
| tabler-outline/message-circle | 反馈/聊天条目 |

## VII. Visualization Reference List

| Page | Family | Template | Usage |
| --- | --- | --- | --- |
| P06 | table | metric_table | 后端/前端/工程规模指标分组展示 |
| P11 | table | record_table | 健壮性加固问题—修复对照清单 |
| P14 | table | record_table | 业务闭环代表性规则条目清单 |

## VIII. Image Resource List

| Filename | Dimensions | Ratio | Purpose | Type | Image pattern | Crop Policy | Acquire Via | Status | Reference | text_policy | page_role |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| family-home.png | 1920×1080 | 1.78 | 家属端首页，四角色/总览配图 | Existing | 单图置于要点旁，带细边框 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| family-medication.png | 1920×1080 | 1.78 | 用药计划/漏服提醒截图 | Existing | 单图右侧证据 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| 03-评价巡查.png | 1920×1080 | 1.78 | 管理端评价巡查/裁定入口 | Existing | 单图右侧证据 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| 06-家属消息中心.png | 1920×1080 | 1.78 | 消息/反馈入口截图 | Existing | 单图右侧证据 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| 11-家属移动首页.png | 1920×1080 | 1.78 | 移动端/窄屏形态截图 | Existing | 单图证据 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| s14-family-map-near.png | 1920×1080 | 1.78 | 家属端订单详情地图 | Existing | 地图页主截图 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| s14-companion-map.png | 1920×1080 | 1.78 | 陪诊员打卡页地图 | Existing | 地图页对照截图 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| 09-订单详情时间线.png | 1920×1080 | 1.78 | 订单时间线/凭证卡 | Existing | UI 重构对照截图 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| 08-订单执行打卡.png | 1920×1080 | 1.78 | 打卡执行页截图 | Existing | UI 重构备选 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| login.png | 1920×1080 | 1.78 | 登录页响应式截图 | Existing | 登录三页重构证据 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| family-order-detail.png | 1920×1080 | 1.78 | 订单详情候选卡 | Existing | 收藏/熟识度页截图 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| elder-home.png | 1920×1080 | 1.78 | 老人端首页 | Existing | 四角色配图 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| companion-workbench.png | 1920×1080 | 1.78 | 陪诊员工作台 | Existing | 四角色配图 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |
| admin-dashboard.png | 1920×1080 | 1.78 | 管理端驾驶舱 | Existing | 四角色配图 | no-crop | user | existing | — | 仅截图内原有文字 | evidence |

## IX. Content Outline

### Part 1: 开场与总体介绍

#### Slide 01 - 封面

- **Audience move**: 从不知道本次汇报内容 → 明确这是银龄伴诊项目的最终结项汇报
- **Relationships**: 主标题与副标题为父子关系；项目名与团队/日期为并列从属
- **Composition**: 居中主标题 + 副标题 + 底部团队与日期，主色细横条作封面钩子
- **Title**: 银龄伴诊
- **Core message**: 老年人就医陪诊与用药协同管理平台 · 课程设计最终汇报
- **Content**: 主标题「银龄伴诊」；副标题「老年人就医陪诊与用药协同管理平台」；底部「课程设计最终汇报 · 2026-12」；核心钩子：让不会用手机的老人，也能有人陪着把病看好
- **Motion suggestion**: 主标题由淡入放大，副标题与底部信息依次淡入

#### Slide 02 - 项目一句话定位

- **Audience move**: 了解项目不是预约黄页，而是围绕完整就医过程的协同平台
- **Relationships**: 定位句与四条价值主线为总分关系；四条主线并列
- **Composition**: 上方定位句作为焦点，下方四列价值主线卡片
- **Title**: 项目定位
- **Core message**: 围绕一次完整就医过程，把老人、家属、陪诊员、平台用一套状态机与数据契约接起来
- **Content**: 一句话定位：让不会用手机的老人，也能有人陪着把病看好；四条主线：有人陪（陪诊服务：下单→接单→打卡→完成→评价）；有人知（家属协同：进度、位置、消息、助手）；有人管（履约治理：风险分级、催单、改派、审核仲裁）；持续优化（用药协同、健康档案、数据看板、智能调度）

#### Slide 03 - 四类角色与各自价值

- **Audience move**: 从泛泛了解产品 → 清楚四类角色分别能做什么、边界在哪
- **Relationships**: 四角色为并列成员；每角色的「价值」与「权限边界」为从属关系
- **Composition**: 四列角色卡片并列，每卡含角色名、一句话价值、核心操作边界
- **Title**: 四类角色与价值
- **Core message**: 老人只读、家属代管协同、陪诊员接单履约、平台仲裁治理，权限边界在服务端强校验
- **Content**: ELDER 老人：不用学新东西也能把病看好；只读健康/用药/进度，写操作由家属代做，服务端 403 强校验；FAMILY 家属：出差也能看到父母挂号、医嘱、用药；绑老人、下单、看进度位置、代管用药、评价投诉、订单聊天、智能助手；COMPANION 陪诊员：接单稳定、凭证齐全、评价公正、纠纷可申诉；资质入驻、接单大厅、打卡上报、结算收入、被评价、申诉；ADMIN 平台：数据可看、纠纷可调、过程可追溯；资质审核、用户管理、订单仲裁改派、投诉反馈处理、运营看板、操作日志
- **Images**: elder-home.png、family-home.png、companion-workbench.png、admin-dashboard.png 作为四角色小图
- **Motion suggestion**: 四张角色卡依次淡入上浮

#### Slide 04 - 产品边界（刻意不做的事）

- **Audience move**: 明确项目的合规与产品红线，避免被误解为功能未完成
- **Relationships**: 五条边界为并列；每条边界与其替代形态为从属说明
- **Composition**: 五张边界条目横排或纵向列表，每条配替代形态
- **Title**: 刻意不做的事
- **Core message**: 这些不是没做完，而是刻意划定的产品边界
- **Content**: 不做诊断、不开药方：药品字典只给通用信息 + 免责声明，助手命中医疗建议一律拒答；不做在线支付：线上记账 + 线下结算，费用后端按服务类型与时段报价；不做自由加好友式 IM：只有按订单的家属↔陪诊员聊天，老人只读、管理员仲裁只读；不做路线导航：地图只显示直线距离，无路线规划/ETA/语音导航；不做大字号皮肤：老人模式是字号、触控、对比度、菜单、文案的整套横切体系

#### Slide 05 - 系统架构图

- **Audience move**: 从产品视角 → 建立三进程技术形态的整体认识
- **Relationships**: 前端、后端、AI 助手为并列三进程；外围 MySQL/Redis/对象存储/地图为支撑组件；浏览器只经后端 `/api` 访问
- **Composition**: 中央三进程拓扑图，外围组件环绕，箭头标明调用方向
- **Title**: 系统架构
- **Core message**: 前端 SPA、后端 API、独立 AI 助手服务三进程，同域对外只暴露 `/api`
- **Content**: 前端 SPA：Vue 3.5 + Vite + Element Plus + Pinia，5141；后端 API：Spring Boot 3.3.5（JDK 21）+ MyBatis-Plus + Security/JWT + Redis + Flyway，8080；AI 助手服务：Python 3.12 + FastAPI + LangChain，仅监听 127.0.0.1:8081；外围：MySQL 8.0、Redis 缓存与分布式锁、对象存储（可切本地/OSS）、百度地图 JSAPI（受限页面）；助手服务经后端门面访问，浏览器不直连 8081
- **Motion suggestion**: 三进程依次出现，外围组件随后淡入

#### Slide 06 - 规模数据指标

- **Audience move**: 用现取数字建立对项目体量与测试覆盖的认识
- **Relationships**: 后端、前端、工程三组指标为并列分组；组内数字与标签为从属
- **Composition**: 三组指标卡片并列，每组含关键数字与说明
- **Title**: 规模与质量指标
- **Core message**: 179 端点、39 表、后端实跑 2051 测试、前端 328 E2E 用例，工程门禁覆盖静态一致性与跨进程回归
- **Content**: 后端：179 端点、29 Controller、39 表、@Test 方法 1663、实跑 2051；前端：57 路由、46 单测文件、34 E2E spec、实跑 328 用例；工程：470 提交（390 非合并 + 80 合并）、27 条 ADR、四类测试体系；取数口径：`python tools/repo_metrics.py`，基线 v3.0
- **Visualization**: metric_table 分组指标（Native-ready: metric_table=no）
- **Fact IDs**: F001（README 技术形态）, F002（repo_metrics 规模）

### Part 2: v6.0 及以后总体脉络

#### Slide 07 - v6.0 → v7.6 演进主线

- **Audience move**: 先拿到 v6.0 之后的整体阶段地图，再逐模块展开
- **Relationships**: 三个阶段为时序并列；阶段内标签与落地内容为从属
- **Composition**: 三段横向时间线，每段标注阶段名、标签区间、核心内容
- **Title**: v6.0 之后的演进主线
- **Core message**: 治理与闭环收口 → 履约体验补强 → 产品化与体验重构，三段递进
- **Content**: 阶段一 治理与闭环收口（v6.0–v6.7）：漏服多级升级、检查准备提醒、评价公信力、产品反馈通道、健壮性加固；阶段二 履约体验补强（v6.8–v7.0）：实时位置地图、日志加固、业务闭环 27 单补齐；阶段三 产品化与体验重构（v7.1–v7.6）：404 兜底、UI 设计系统重构、登录响应式、landing 融合、收藏与熟识度第六维
- **Motion suggestion**: 时间线自左向右推进，三段依次点亮

### Part 3: 重点内容 · 治理与闭环收口

#### Slide 08 - v6.0 基线：V5.0 里程碑收尾

- **Audience move**: 了解 v6.0 标签作为基线收掉了哪些 V5.0 里程碑事项
- **Relationships**: 四项收尾事项为并列；提醒机制与额度归还为从属说明
- **Composition**: 左侧要点列表，右侧用药/提醒截图
- **Title**: v6.0 基线里程碑收尾
- **Core message**: 漏服多级升级、检查准备提醒、健康证到期提醒、找回密码去短信化，AI 工具层与静态门禁落地
- **Content**: 漏服多级升级提醒：站内信 + 站外短信，频次与日额度可配，停用任务归还当日额度；检查准备提醒：静态字典 + 就诊前一天站内信；陪诊员健康证到期校验与提醒；找回密码去短信化；AI 工具层与 static-gates 门禁落地
- **Images**: family-medication.png（备选 12-家属用药计划.png）
- **Fact IDs**: F003（CHANGELOG v6.0）

#### Slide 09 - 评价公信力闭环（E4 · v6.4）

- **Audience move**: 理解评价如何从「单方评分」走到「可巡查、可裁定、可回写聚合」
- **Relationships**: 背景、落地入口、E2E 校验为递进关系；两个管理端入口并列
- **Composition**: 左侧背景与机制，右侧巡查/裁定入口截图
- **Title**: 评价公信力闭环
- **Core message**: 管理端巡查 + 申诉裁定双入口，违规评价置无效并回写聚合，跨进程 E2E 五条断言锁住全链路
- **Content**: 背景：评价可被申诉，平台需要裁定与巡查入口；落地：评价巡查列表端点 + 申诉裁定两个管理端入口；违规评价置无效并回写评分聚合；裁定无效后允许重新评价；跨进程 E2E 脚本覆盖 PRD §13.3 五条断言
- **Images**: 03-评价巡查.png
- **Fact IDs**: F004（CHANGELOG v6.4）

#### Slide 10 - 产品反馈通道（v6.6）

- **Audience move**: 看清与订单解耦的第三条反馈通道如何闭环
- **Relationships**: 四态流转为顺序关系；双词表口径与终态通知为从属规则
- **Composition**: 上排四态流程条，下排词表与闸门规则，配反馈入口截图
- **Title**: 产品反馈通道
- **Core message**: 客户端提建议 → 管理端四态处理闭环，双词表校验，只有终态下发站内信
- **Content**: 状态机：PENDING → PROCESSING → RESOLVED / REJECTED，四态不可回退；入参只过敏感词（建议不被医疗词表误杀），平台自产文案过医疗建议词表；只有终态下发站内信；入参 trim 复核、日期筛选、分页、上传类型闸门
- **Images**: 06-家属消息中心.png
- **Fact IDs**: F005（CHANGELOG v6.6）

#### Slide 11 - 健壮性与性能加固（v6.7）

- **Audience move**: 了解后端在事务、缓存、幂等、查询上的隐患修复
- **Relationships**: 四项加固为并列；每项「问题 → 修复」为对照关系
- **Composition**: 问题—修复对照小表，四行并列
- **Title**: 健壮性与性能加固
- **Core message**: 解耦 Redis 与事务、释放幂等键、收敛无界查询，抄送失败不重发主提醒
- **Content**: Redis 与事务解耦，避免事务回滚后缓存残留；下单/聊天幂等键释放，防泄漏；无界查询收敛为分页/时间下界；抄送失败不再重发主提醒，补三条关键行为测试
- **Visualization**: record_table 对照清单（Native-ready: record_table=no）
- **Fact IDs**: F006（CHANGELOG v6.7）

#### Slide 12 - 匹配修复与依赖、触控打磨（v6.1–v6.5）

- **Audience move**: 掌握区域维度静默失效的根因修复，以及依赖升级与触控/窄屏打磨
- **Relationships**: 根因修复、依赖升级、触控打磨三组并列；区域码修复的根因与结果为因果
- **Composition**: 三列要点，配移动端/窄屏截图
- **Title**: 匹配修复与界面打磨
- **Core message**: 区域码改为写入时解析，修掉新订单区域维度静默失效；依赖对齐 Node 22.12，触控区 ≥44px
- **Content**: 区域码改为写入时解析：旧逻辑运行时解析导致新数据落库后取不到区域；前端依赖三升：axios 1.21 / plugin-vue 6 / vitest 5.1，Node 下限对齐 22.12；移动端触控区 ≥44px，管理端窄屏溢出修复 + 窄屏形态提示条
- **Images**: 11-家属移动首页.png
- **Fact IDs**: F007（CHANGELOG v6.1/v6.2/v6.3/v6.5）

### Part 4: 重点内容 · 履约体验补强

#### Slide 13 - 家属端实时位置地图（v6.8 · ADR-0022）

- **Audience move**: 理解位置共享的范围收窄、数据口径、隐私边界与降级策略
- **Relationships**: 背景、范围、关键决策、降级为递进；家属端与陪诊员打卡页两截图并列
- **Composition**: 左侧要点分栏，右侧两张地图截图对照
- **Title**: 家属端实时位置地图
- **Core message**: 只在指定页面渲染直线距离，位置抽稀落库、事件定向推送，三级降级保证「地图可以没有，信息不能没有」
- **Content**: 背景：接单后到打卡前是家属最焦虑窗口，旧版只有一行时间线；范围：仅 FAMILY 订单详情 + COMPANION 打卡页渲染，只画直线距离，不做导航；坐标 WGS84 落库、渲染前转 BD09；抽稀：位移 ≥50m 或间隔 ≥120s 落库，单均约 360 条 → 约 50 条；LOCATION 事件只推 FAMILY + COMPANION，陪诊员可暂停共享；三级降级：无 AK 提示未配置，加载失败/超时切文字模式，成功出地图；坐标不进日志，位置事件不含姓名/手机号/身份证
- **Images**: s14-family-map-near.png、s14-companion-map.png
- **Fact IDs**: F008（ADR-0022）

#### Slide 14 - 业务闭环收口批次（v7.0）

- **Audience move**: 看清订单/结算/用药/治理链 27 单补齐了哪些关键规则
- **Relationships**: A/B 两批为并列；代表性规则为清单条目，每条含规则口径
- **Composition**: 上排批次概览，下排规则清单表格
- **Title**: 业务闭环收口批次
- **Core message**: 24 单 + 3 单补齐订单、结算、用药、治理链关键规则，取消保留下游数据，结算与打卡留痕不可绕过
- **Content**: 批次：A 批 12 单订单结算域，B 批 12 单用药文档域，另补 3 单；代表性规则：取消订单保留下游数据（ADR-0023）；已结算订单不可强制取消；完成服务须有打卡留痕；无陪诊员不可强制完成；封禁须先处理在手订单；指派单不进大厅；下单/聊天幂等键；待接单超时标记、服务中超时升级；漏服扫描加 30 天时间下界
- **Visualization**: record_table 规则清单（Native-ready: record_table=no）
- **Fact IDs**: F009（business-closure 评估）

#### Slide 15 - 日志加固（v6.9）

- **Audience move**: 了解生产环境日志配置兜底与 appender 碰撞修复
- **Relationships**: 两项修复为并列；各自背景与结果为从属
- **Composition**: 两张并列加固卡片
- **Title**: 日志加固
- **Core message**: 补无 profile 兜底，修 prod 下 logback appender 碰撞
- **Content**: 无 profile 兜底：避免本地/生产 profile 缺失时日志配置落空；修复 prod 环境下 logback appender 碰撞导致的日志输出问题
- **Fact IDs**: F010（CHANGELOG v6.9）

### Part 5: 重点内容 · 产品化与体验重构

#### Slide 16 - 404 兜底页重设计（v7.1）

- **Audience move**: 了解兜底页在品牌、分流与适老化上的设计
- **Relationships**: 插画、双按钮、登录态分流、动效关闭为并列设计点
- **Composition**: 左侧设计要点，右侧 404 页面截图占位
- **Title**: 404 兜底页重设计
- **Core message**: 品牌化插画 + 双按钮，按登录态分流，老人模式关闭动效
- **Content**: 品牌化插画 + 双按钮（返回首页 / 返回上一页）；按登录态分流：已登录回角色主页，游客回产品主页；老人模式下关闭动效；配套单测与 E2E
- **Fact IDs**: F011（CHANGELOG v7.1）

#### Slide 17 - 前端 UI 设计系统重构（v7.2 · 展开）

- **Audience move**: 理解全站样式从零散到统一令牌体系的重构落地
- **Relationships**: 设计令牌、基础组件、代表性页面改造为递进层次；五个页面改造为并列条目
- **Composition**: 上排设计令牌与主题，下排代表性页面改造卡片，配对照截图
- **Title**: 前端 UI 设计系统重构
- **Core message**: 设计令牌单一来源 + 四端角色主题，基础组件与代表性页面按令牌重建
- **Content**: 设计令牌：CSS 变量单一来源（--nl-*），ELDER/FAMILY/COMPANION/ADMIN 四端角色主题；基础组件：表单、卡片、时间轴、提醒卡按设计令牌重建；家属端首页：入口分层 + 今日状态条；订单时间轴：状态色 + 光环令牌；用药提醒卡：补「稍后」操作 + 漏服三级触达；票据式凭证卡 NlReceiptCard 接入就诊小结；免责条常驻、字号达标项补齐
- **Images**: 09-订单详情时间线.png（备选 08-订单执行打卡.png）
- **Fact IDs**: F012（CHANGELOG v7.2）

#### Slide 18 - 登录三页响应式 + Landing 融合（v7.3 / v7.4 / v7.5）

- **Audience move**: 掌握登录页响应式、产品主页同域挂载与后台表格溢出修复
- **Relationships**: 登录重构、landing 融合、表格修复三组并列；桌面/移动形态为从属对照
- **Composition**: 三列要点，配登录页与 landing 截图
- **Title**: 登录响应式与产品主页融合
- **Core message**: 登录三页桌面分栏、移动单列；产品主页同域挂载、游客分流；后台表格溢出修复
- **Content**: 登录/注册/找回密码三页：桌面 ≥768px 左右分栏（品牌叙事面板 + 表单卡），移动单列堆叠，角色卡 4 列 → 2×2；共用品牌块组件 NlAuthBrand；产品主页同域挂载：未登录根路径自动分流 landing，服务协议/隐私政策对游客放开；后台表格：操作列 fixed + 滚动条常显 + 长文本 clamp
- **Images**: login.png
- **Fact IDs**: F013（CHANGELOG v7.3/v7.4/v7.5）

#### Slide 19 - 常用陪诊员收藏 + 熟识度第六维（v7.6 · ADR-0026 · 展开）

- **Audience move**: 理解收藏模型、六维匹配口径与「只改排序不改派单」的边界
- **Relationships**: 背景、六维权重、收藏模型、熟识度口径、边界为递进；候选卡收藏开关截图为证据
- **Composition**: 左侧机制分栏，右侧收藏卡片与候选卡截图
- **Title**: 收藏陪诊员与熟识度第六维
- **Core message**: 匹配五维升六维，新增熟识度；收藏只影响推荐排序，不新增派单路径
- **Content**: 匹配引擎五维 → 六维：新增 affinity 熟识度（权重 0.10；skill 0.15→0.10、rating 0.10→0.05 各切一半，区域/时间/距离不动）；收藏模型：family_elder_favorite_companion 表，上限 5 位/老人；收藏/取消/列表三端点，幂等集合语义；设新专属自动把原专属降级为收藏；熟识度按订单重建（老人 × 陪诊员对），不跨订单复用；候选响应带 affinityScore / favoriteLevel / servedElderOrderCount；边界：收藏只改排序，订单归属仍只由管理员改派写入，界面不出现「已指派/自动派单」
- **Images**: family-order-detail.png
- **Fact IDs**: F014（ADR-0026）

### Part 6: 收尾

#### Slide 20 - 工程质量与门禁体系

- **Audience move**: 认识项目质量保障的测试矩阵、静态门禁与合规落地方式
- **Relationships**: 四类测试、静态门禁、可执行合规、文档真源为并列支撑
- **Composition**: 四象限或四列要点
- **Title**: 工程质量与门禁体系
- **Core message**: 四类测试 + 统一静态门禁守住一致性，合规以可执行代码落地，文档单一真源台账
- **Content**: 四类测试：JUnit 后端单测 / Vitest 前端单测 / Playwright E2E / pytest 助手服务；静态门禁：gate_check.py 统一调度（密钥、指标字典、错误码、页面编号、角色集合、状态色、FAQ 锚点、价格口径），本地与 CI 共用同一脚本；合规：Java 与 Python 共读同一份医疗禁用词表，读不到即启动失败；脱敏台账；fail-fast 启动期校验；文档单一真源：DOC-INDEX 台账 + ADR 只增不改
- **Fact IDs**: F015（AGENTS.md 门禁与合规）

#### Slide 21 - 总结与后续方向

- **Audience move**: 回顾全周期成果，明确当前边界与可拓展方向，完成汇报收束
- **Relationships**: 成果回顾、边界重申、后续方向为递进；三条主线与 P07 呼应
- **Composition**: 上排成果三阶段回顾，下排边界与后续方向；结尾 Q&A
- **Title**: 总结与后续方向
- **Core message**: 从主流程跑通到治理闭环、履约补强、产品化重构，项目在合规边界内持续闭环
- **Content**: 成果回顾：主流程跑通 → 治理闭环收口 → 履约体验补强 → 产品化与体验重构；边界重申：不诊断、不在线支付、不导航、不自由 IM；后续方向：性能优化后续轮次、更多服务场景模板、健康档案持续完善（按规划列示，不承诺排期）；致谢与 Q&A
- **Closing impact**: 以「让不会用手机的老人，也能有人陪着把病看好」收束，呼应封面
- **Motion suggestion**: 三条主线依次点亮后落在结语句

## X. Speaker Notes Requirements

- **Generation**: enabled
- **Filename**: 与每页 SVG 同名，置于 `notes/`
- **Content**: 每页写讲解要点与过渡句，事实以仓库来源为准；补充页面未展开的背景与口径，不引入新数字；封面与收尾页保留一句话钩子
- **Total duration**: 15–20 分钟
- **Notes style**: 正式、口语化兼顾，主讲可直接照读要点
- **Presentation purpose**: 支撑课程设计最终汇报，讲清 v6.0 之后的迭代深度与工程质量
