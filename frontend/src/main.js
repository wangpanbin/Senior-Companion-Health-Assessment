import { createApp } from 'vue'
import { createPinia } from 'pinia'
import installElementPlus from '@/plugins/element-plus.generated'

import 'element-plus/dist/index.css'
import '@/styles/index.scss'
import '@/styles/elderly.scss'

import App from './App.vue'
import router from './router'

/**
 * 应用入口
 *
 * 按需引入 Element Plus
 * --------------------
 * 这里曾经是 `app.use(ElementPlus)` + `import * as ElementPlusIconsVue` 全量注册，
 * 代价是入口 chunk 固定 **1065 KB JS（gzip 333 KB）**，而实测真正用到的只有
 * 44 个组件和 34 个图标 —— `@element-plus/icons-vue` 一共导出 **878** 个图标，
 * 其余 844 个纯粹是白拉的。
 *
 * 标准解法是 `unplugin-vue-components`，但它是**新增依赖**，AGENTS.md §0.2 不允许。
 * 所以改成「代码生成 + 门禁」：`src/plugins/element-plus.generated.js` 由
 * `tools/gen_frontend_registrations.py` 扫描模板生成，漏注册会被
 * `gate_check.py` 的 frontend-registrations 一项判红，不会静默白屏。
 *
 * 两件刻意保留的事：
 *   1. `element-plus/dist/index.css` 仍是全量（363 KB / gzip 49 KB）。
 *      按组件引 style 要把 44 条内部路径写进产物，收益只有 49 KB gzip，
 *      却把升级 Element Plus 时最容易断的地方埋进构建 —— 不值。
 *   2. 中文 locale 不再在 `app.use` 里传，改由 `App.vue` 的 `<el-config-provider>`
 *      提供（它本来就传了 `:locale="zhCn"`，只是之前被全局 locale 盖住了）。
 *      config-provider 走 provide/inject，teleport 到 body 的弹层也拿得到。
 */
const app = createApp(App)

installElementPlus(app)

app.use(createPinia())
app.use(router)

app.mount('#app')
