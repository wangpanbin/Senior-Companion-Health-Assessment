/* eslint-disable */
/**
 * ⚠️ 本文件由 `python tools/gen_frontend_registrations.py` 自动生成，**不要手改**。
 *
 * 它按「frontend/src 里真正用到的」列出 Element Plus 组件与图标，
 * 目的是把全量注册（入口 1065 KB）换成按需注册，同时不引入
 * `unplugin-vue-components`（AGENTS.md §0.2 禁止新增依赖）。
 *
 * 模板里新增一个 `el-xxx` 或一个图标后，跑一次生成脚本即可；
 * 忘了跑也不会静默出错 —— `gate_check.py` 的 frontend-registrations 一项会判红。
 *
 * 自动生成时间无意义，故不写入任何时间戳，保证同一份源码得到同一份产物。
 */

// 逐组件从 `element-plus/es/components/<目录>` 引 —— 不走 `from 'element-plus'` 主桶。
// 主桶会连带把全部组件的 JS 拉进来（实测入口 1065 KB）；深引用后可摇掉未用部分。
import { ElAlert } from 'element-plus/es/components/alert/index.mjs'
import { ElBadge } from 'element-plus/es/components/badge/index.mjs'
import { ElButton } from 'element-plus/es/components/button/index.mjs'
import { ElCheckTag } from 'element-plus/es/components/check-tag/index.mjs'
import { ElCheckbox, ElCheckboxGroup } from 'element-plus/es/components/checkbox/index.mjs'
import { ElConfigProvider } from 'element-plus/es/components/config-provider/index.mjs'
import { ElAside, ElContainer, ElHeader, ElMain } from 'element-plus/es/components/container/index.mjs'
import { ElDatePicker } from 'element-plus/es/components/date-picker/index.mjs'
import { ElDescriptions, ElDescriptionsItem } from 'element-plus/es/components/descriptions/index.mjs'
import { ElDialog } from 'element-plus/es/components/dialog/index.mjs'
import { ElDivider } from 'element-plus/es/components/divider/index.mjs'
import { ElDrawer } from 'element-plus/es/components/drawer/index.mjs'
import { ElDropdown, ElDropdownItem, ElDropdownMenu } from 'element-plus/es/components/dropdown/index.mjs'
import { ElEmpty } from 'element-plus/es/components/empty/index.mjs'
import { ElForm, ElFormItem } from 'element-plus/es/components/form/index.mjs'
import { ElIcon } from 'element-plus/es/components/icon/index.mjs'
import { ElImage } from 'element-plus/es/components/image/index.mjs'
import { ElInput } from 'element-plus/es/components/input/index.mjs'
import { ElInputNumber } from 'element-plus/es/components/input-number/index.mjs'
import { ElLink } from 'element-plus/es/components/link/index.mjs'
import { ElMenu, ElMenuItem } from 'element-plus/es/components/menu/index.mjs'
import { ElPagination } from 'element-plus/es/components/pagination/index.mjs'
import { ElRadioButton, ElRadioGroup } from 'element-plus/es/components/radio/index.mjs'
import { ElOption, ElSelect } from 'element-plus/es/components/select/index.mjs'
import { ElSkeleton } from 'element-plus/es/components/skeleton/index.mjs'
import { ElSwitch } from 'element-plus/es/components/switch/index.mjs'
import { ElTable, ElTableColumn } from 'element-plus/es/components/table/index.mjs'
import { ElTabPane, ElTabs } from 'element-plus/es/components/tabs/index.mjs'
import { ElTag } from 'element-plus/es/components/tag/index.mjs'
import { ElTimePicker } from 'element-plus/es/components/time-picker/index.mjs'
import { ElTooltip } from 'element-plus/es/components/tooltip/index.mjs'
import {
  AlarmClock,
  ArrowDown,
  Bell,
  Calendar,
  ChatDotRound,
  ChatLineSquare,
  Clock,
  Close,
  Compass,
  DataBoard,
  Document,
  Download,
  EditPen,
  Expand,
  FirstAidKit,
  Fold,
  HomeFilled,
  InfoFilled,
  List,
  Location,
  Menu,
  Money,
  Odometer,
  Plus,
  Service,
  Setting,
  Star,
  StarFilled,
  SwitchButton,
  Tickets,
  TrendCharts,
  User,
  UserFilled,
  WarningFilled,
} from '@element-plus/icons-vue'

/** 按需注册 Element Plus 组件与图标；在 `main.js` 挂载前调用 */
export default function installElementPlus(app) {
  app.component('ElAlert', ElAlert)
  app.component('ElAside', ElAside)
  app.component('ElBadge', ElBadge)
  app.component('ElButton', ElButton)
  app.component('ElCheckTag', ElCheckTag)
  app.component('ElCheckbox', ElCheckbox)
  app.component('ElCheckboxGroup', ElCheckboxGroup)
  app.component('ElConfigProvider', ElConfigProvider)
  app.component('ElContainer', ElContainer)
  app.component('ElDatePicker', ElDatePicker)
  app.component('ElDescriptions', ElDescriptions)
  app.component('ElDescriptionsItem', ElDescriptionsItem)
  app.component('ElDialog', ElDialog)
  app.component('ElDivider', ElDivider)
  app.component('ElDrawer', ElDrawer)
  app.component('ElDropdown', ElDropdown)
  app.component('ElDropdownItem', ElDropdownItem)
  app.component('ElDropdownMenu', ElDropdownMenu)
  app.component('ElEmpty', ElEmpty)
  app.component('ElForm', ElForm)
  app.component('ElFormItem', ElFormItem)
  app.component('ElHeader', ElHeader)
  app.component('ElIcon', ElIcon)
  app.component('ElImage', ElImage)
  app.component('ElInput', ElInput)
  app.component('ElInputNumber', ElInputNumber)
  app.component('ElLink', ElLink)
  app.component('ElMain', ElMain)
  app.component('ElMenu', ElMenu)
  app.component('ElMenuItem', ElMenuItem)
  app.component('ElOption', ElOption)
  app.component('ElPagination', ElPagination)
  app.component('ElRadioButton', ElRadioButton)
  app.component('ElRadioGroup', ElRadioGroup)
  app.component('ElSelect', ElSelect)
  app.component('ElSkeleton', ElSkeleton)
  app.component('ElSwitch', ElSwitch)
  app.component('ElTabPane', ElTabPane)
  app.component('ElTable', ElTable)
  app.component('ElTableColumn', ElTableColumn)
  app.component('ElTabs', ElTabs)
  app.component('ElTag', ElTag)
  app.component('ElTimePicker', ElTimePicker)
  app.component('ElTooltip', ElTooltip)

  // 图标：模板按 <AlarmClock /> 或 :is="'AlarmClock'" 使用，必须全局注册
  app.component('AlarmClock', AlarmClock)
  app.component('ArrowDown', ArrowDown)
  app.component('Bell', Bell)
  app.component('Calendar', Calendar)
  app.component('ChatDotRound', ChatDotRound)
  app.component('ChatLineSquare', ChatLineSquare)
  app.component('Clock', Clock)
  app.component('Close', Close)
  app.component('Compass', Compass)
  app.component('DataBoard', DataBoard)
  app.component('Document', Document)
  app.component('Download', Download)
  app.component('EditPen', EditPen)
  app.component('Expand', Expand)
  app.component('FirstAidKit', FirstAidKit)
  app.component('Fold', Fold)
  app.component('HomeFilled', HomeFilled)
  app.component('InfoFilled', InfoFilled)
  app.component('List', List)
  app.component('Location', Location)
  app.component('Menu', Menu)
  app.component('Money', Money)
  app.component('Odometer', Odometer)
  app.component('Plus', Plus)
  app.component('Service', Service)
  app.component('Setting', Setting)
  app.component('Star', Star)
  app.component('StarFilled', StarFilled)
  app.component('SwitchButton', SwitchButton)
  app.component('Tickets', Tickets)
  app.component('TrendCharts', TrendCharts)
  app.component('User', User)
  app.component('UserFilled', UserFilled)
  app.component('WarningFilled', WarningFilled)
}
