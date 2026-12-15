<!-- ppt-master-schema: spec-lock/v1 -->
# Execution Lock

## canvas
- viewBox: 0 0 1280 720
- format: ppt169

## communication
- primary_language: zh-CN
- audience: 软件工程课程设计评审老师与同学；重点看 v6.0 之后的迭代成果、工程质量与产品闭环
- objective: 先总体介绍项目定位与全貌，再重点汇报 v6.0 及以后的治理收口、履约补强、产品化与体验重构，使评审认可落地深度与工程门禁质量
- core_message: 银龄伴诊是四角色协同的就医陪诊与用药协同平台；v6.0 之后围绕信任治理、履约体验、产品化体验三条线完成闭环收口与重构
- consumption_mode: balanced

## mode
- mode: custom
- mode_behavior: 汇报体（briefing）：每页先给结论判断，再用条目、规则清单与截图证据展开，按模块递进收束。

## visual_style
- visual_style: custom
- visual_style_behavior: 浅色商务编辑风：白底 + 浅灰面板 + 细分割线，青蓝主色承担标题与强调，琥珀色点缀关键状态；卡片圆角克制、留白充足，截图带细边框与轻微阴影；装饰克制，不做花哨渐变。

## colors
- background: #FFFFFF
- secondary_bg: #F4F7FA
- primary: #1F6FB2
- accent: #E8913A
- secondary_accent: #3FA7A0
- body_text: #1D2430
- secondary_text: #5A6572
- divider: #DCE4EC

## typography
- font_family: Microsoft YaHei, Arial, sans-serif
- title_family: Microsoft YaHei, Arial, sans-serif
- body_family: Microsoft YaHei, Arial, sans-serif
- body: 24
- title: 38
- subtitle: 28
- annotation: 18
- lead: 26
- hero_number: 44
- footnote: 16

## icons
- library: tabler-outline
- stroke_width: 2
- inventory: users, heartbeat, map-pin, shield-check, settings, star, alert-triangle, message-circle

## images
- p03-elder: images/elder-home.png | source=user | crop=no-crop
- p03-family: images/family-home.png | source=user | crop=no-crop
- p03-companion: images/companion-workbench.png | source=user | crop=no-crop
- p03-admin: images/admin-dashboard.png | source=user | crop=no-crop
- p08-medication: images/family-medication.png | source=user | crop=no-crop
- p09-review: images/03-评价巡查.png | source=user | crop=no-crop
- p10-message: images/06-家属消息中心.png | source=user | crop=no-crop
- p12-mobile: images/11-家属移动首页.png | source=user | crop=no-crop
- p13-map-family: images/s14-family-map-near.png | source=user | crop=no-crop
- p13-map-companion: images/s14-companion-map.png | source=user | crop=no-crop
- p17-timeline: images/09-订单详情时间线.png | source=user | crop=no-crop
- p17-checkin: images/08-订单执行打卡.png | source=user | crop=no-crop
- p18-login: images/login.png | source=user | crop=no-crop
- p19-order-detail: images/family-order-detail.png | source=user | crop=no-crop

## page_visualizations
- P06: table/metric_table
- P11: table/record_table
- P14: table/record_table

## page_rhythm
- P01: anchor
- P02: anchor
- P03: dense
- P04: dense
- P05: dense
- P06: dense
- P07: anchor
- P08: dense
- P09: dense
- P10: dense
- P11: dense
- P12: dense
- P13: dense
- P14: dense
- P15: breathing
- P16: breathing
- P17: dense
- P18: dense
- P19: dense
- P20: dense
- P21: anchor

## pptx_structure
- mode: flat

## forbidden
- `mask`, `<style>`, `class`, external CSS, `<foreignObject>`, `textPath`, `@font-face`, `<animate*>`, `<set>`, `<script>` / event attributes, `<iframe>`
- HTML named entities in text; write typography as raw Unicode and escape XML reserved characters
- 不生成 AI 配图、不联网找图，产品证据只使用仓库已有截图 (user)
