<!-- ppt-master-schema: spec-lock/v1 -->
# Execution Lock

## canvas
- viewBox: 0 0 1280 720
- format: ppt169

## communication
- primary_language: zh-CN
- audience: 已听过前两次迭代的评阅教师、答辩老师与同学；会后读者与后续维护者
- objective: 用 12–15 分钟说明项目定位与技术栈，聚焦 v6.0..HEAD 的增量、真实截图和验证证据，同时保留未达目标与交接边界。
- core_message: 银龄伴诊从主链可验收推进到服务可运营、诊后可举证、交付可验证；完整不等于功能多，而是说到的有证据、没做到的讲清楚。
- consumption_mode: balanced

## mode
- mode: custom
- mode_references: pyramid
- mode_behavior: 结论先行，按范围→增量→证据→偏差→交接推进；每页标题写判断句，数据页同时给出来源与未达目标。

## visual_style
- visual_style: custom
- visual_style_references: editorial, data-journalism
- visual_style_behavior: 暖纸证据链；以编辑式标题、边注、细分隔线和不对称栏网格组织页面，以数据新闻式对照、测试口径和来源行承载证据；真实截图置于克制窗口框，陶土橙只标当前状态与关键变化。

## colors
- background: #F2EEE7
- secondary_background: #FAF7F1
- primary: #1E1B18
- accent: #C0562F
- secondary_accent: #2F7D6D
- text: #302A26
- secondary_text: #6F645C
- divider: #D8CFC2
- surface: #FAF7F1
- grid: #E7DFD3
- positive: #2F7D6D
- warning: #8A6116
- negative: #A43F2B

## typography
- font_family: Microsoft YaHei, Arial, sans-serif
- title_family: SimHei, Arial, sans-serif
- body_family: Microsoft YaHei, Arial, sans-serif
- data_family: Arial, sans-serif
- footnote_family: Microsoft YaHei, Arial, sans-serif
- body: 24
- title: 42
- subtitle: 32
- annotation: 18
- lead: 30
- footnote: 16
- display: 64
- data: 28

## icons
- library: tabler-outline
- inventory: heart, users, clipboard-list, map-pin, chart-bar, shield-check, git-branch, database, device-mobile, settings, circle-check, alert-triangle, file-text, arrow-right
- stroke_width: 2

## images
- service_catalog: images/service-catalog.png | source=user | crop=adaptive
- order_scenarios: images/order-scenarios.png | source=user | crop=adaptive
- companion_checkpoints: images/companion-checkpoints.png | source=user | crop=no-crop
- family_map_aftercare: images/family-map-aftercare.png | source=user | crop=adaptive
- elder_health: images/elder-health.png | source=user | crop=no-crop
- admin_review_ruling: images/admin-review-ruling.png | source=user | crop=adaptive
- family_workbench: images/image_002.png | source=user | crop=no-crop
- companion_hall: images/image_003.png | source=user | crop=no-crop
- elder_home: images/image_004.png | source=user | crop=no-crop
- admin_dashboard: images/admin-dashboard.png | source=user | crop=adaptive

## page_rhythm
- P01: breathing
- P02: anchor
- P03: breathing
- P04: dense
- P05: anchor
- P06: dense
- P07: breathing
- P08: breathing
- P09: dense
- P10: breathing
- P11: dense
- P12: dense
- P13: dense
- P14: dense
- P15: dense
- P16: dense
- P17: breathing
- P18: breathing

## page_visualizations
- P09: table/feature_matrix
- P12: table/metric_table
- P13: chart/dumbbell_chart
- P16: table/comparison_matrix

## pptx_structure
- mode: flat

## forbidden
- `mask`, `<style>`, `class`, external CSS, `<foreignObject>`, `textPath`, `@font-face`, `<animate*>`, `<set>`, `<script>` / event attributes, `<iframe>`
- HTML named entities in text; write typography as raw Unicode and escape XML reserved characters
- 不裁掉关键标签与状态 (user)
- 补拍失败也不伪造界面 (user)
- 不使用 AI 图片、网络图片或装饰性插画 (user)
