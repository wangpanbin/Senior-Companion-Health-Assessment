<script setup>
/**
 * 管理后台 · 数据看板（W-01 · docs/design/design.md §4）
 *
 * - 顶部日期筛选（今日 / 7 天 / 30 天 / 90 天）
 * - 4 个 KPI 卡：订单总数 / 完成订单 / 完成率 / 用户数
 * - 订单趋势：ECharts 折线（按后端返回的序列渲染，可能含新增/完成/取消三条）
 * - 完成率：ECharts 环形（直接用后端算好的完成率，避免前端再算一遍口径漂移）
 * - 漏服率：ECharts 折线（由漏服统计接口按周期算出的漏服率）
 * - 用户构成：ECharts 柱状（后端总览里的各角色人数）
 * - 陪诊员排行 Top 10（横向条 + 前三名奖牌色）
 *
 * 所有数字都来自 statistics 接口，前端不再本地造数据。
 * 后端没有「按月的用户增长曲线」这个接口，原模板的「本年累计增长」无真实数据源，
 * 因此把右下角那个图改成了「用户构成（角色分布）」，用总览里真实存在的角色人数字段。
 */
import { ref, onMounted, onBeforeUnmount, watch, nextTick, computed } from 'vue'
import * as echarts from 'echarts/core'
import { LineChart, BarChart, PieChart } from 'echarts/charts'
import {
  TitleComponent,
  TooltipComponent,
  GridComponent,
  LegendComponent,
  DataZoomComponent
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { NlCard, NlSkeleton, NlEmpty } from '@/components'
import {
  getOverview,
  getOrderTrend,
  getCompanionRank,
  getMedicationMissedStat
} from '@/api/statistics'
import { lastNDays } from '@/utils/format'

echarts.use([
  LineChart,
  BarChart,
  PieChart,
  TitleComponent,
  TooltipComponent,
  GridComponent,
  LegendComponent,
  DataZoomComponent,
  CanvasRenderer
])

/* ============ 时间窗 ============ */
const range = ref('7d') // 1d / 7d / 30d / 90d
const rangeMap = { '1d': '今日', '7d': '近 7 天', '30d': '近 30 天', '90d': '近 90 天' }
// 不同时间窗对应不同统计粒度：90 天用周粒度，否则按天，避免横轴点过密
const RANGE_DAYS = { '1d': 1, '7d': 7, '30d': 30, '90d': 90 }
const RANGE_GRAN = { '1d': 'DAY', '7d': 'DAY', '30d': 'DAY', '90d': 'WEEK' }

/** 把前端的时间窗翻译成后端要的 startDate/endDate/granularity */
function rangeParams() {
  const n = RANGE_DAYS[range.value] || 30
  const { startDate, endDate } = lastNDays(n)
  return { startDate, endDate, granularity: RANGE_GRAN[range.value] || 'DAY' }
}

/* ============ 数据来源（全部来自后端，不再写死） ============ */
const loading = ref(true)
const overview = ref(null) // 总览（嵌套结构）
const orderTrend = ref(null) // 订单趋势 ChartDataVO
const companionTop = ref([]) // 陪诊员排行

// KPI 直接从总览里取，完成率后端已经算成 "86.13%" 这种字符串，这里只做展示裁剪
const kpi = computed(() => {
  const o = overview.value
  if (!o) return { totalOrders: 0, completed: 0, completionRate: 0, users: 0 }
  const order = o.order || {}
  // 完成率是带百分号的字符串，转成数字供圆环与文字展示
  const rate = parseFloat(String(order.completedRate || '0').replace('%', '')) || 0
  return {
    totalOrders: order.totalCount || 0,
    completed: order.completedCount || 0,
    completionRate: rate,
    users: (o.user && o.user.totalCount) || 0
  }
})

/* ============ ECharts 实例 ============ */
const orderChartRef = ref(null)
const completionChartRef = ref(null)
const missedChartRef = ref(null)
const growthChartRef = ref(null)
let orderChart, completionChart, missedChart, growthChart

/* ============ 图表调色板（色值真源 = 设计令牌） ============ */

/**
 * 从 :root 读设计令牌的实际色值。
 *
 * <p>为什么不能直接写 'var(--nl-primary)'：ECharts 画在 canvas 上，
 * canvas 的 fillStyle 不解析 CSS 变量，塞进去只会画成黑色或透明。
 * 令牌的真值仍然只在 variables.scss 一处，这里只是运行期取一次。</p>
 */
function token(name) {
  return window.getComputedStyle(document.documentElement).getPropertyValue(name).trim()
}

/** 令牌色值 → rgba(...)：渐变的半透明停靠点用得上 */
function withAlpha(color, alpha) {
  const hex = color.replace('#', '').trim()
  const full =
    hex.length === 3
      ? hex
          .split('')
          .map((c) => c + c)
          .join('')
      : hex
  if (full.length !== 6) return color
  const r = parseInt(full.slice(0, 2), 16)
  const g = parseInt(full.slice(2, 4), 16)
  const b = parseInt(full.slice(4, 6), 16)
  return `rgba(${r}, ${g}, ${b}, ${alpha})`
}

/** 字号令牌 → 数字（ECharts 的 fontSize 只吃 number） */
function tokenPx(name, fallback) {
  const parsed = parseInt(token(name), 10)
  return Number.isNaN(parsed) ? fallback : parsed
}

/**
 * 图表统一调色板。
 *
 * <p>趋势三条序列固定用「主色 / 成功色 / 警告色」，与列表页的状态色语义一致；
 * 坐标轴与分割线走中性色，避免图表比正文更抢眼。</p>
 */
function chartPalette() {
  return {
    primary: token('--nl-primary'),
    success: token('--nl-success'),
    warning: token('--nl-warning'),
    purple: token('--nl-purple'),
    border: token('--nl-border'),
    divider: token('--nl-divider'),
    text3: token('--nl-text-3'),
    card: token('--nl-bg-card')
  }
}

/** 订单趋势最多三条序列：新增 / 完成 / 取消，配色固定取三枚语义色 */
function trendColors() {
  const p = chartPalette()
  return [p.primary, p.success, p.warning]
}

/* ============ 渲染：订单趋势 ============ */
function renderOrderChart() {
  if (!orderChartRef.value) return
  orderChart = orderChart?.dispose() || echarts.init(orderChartRef.value)

  const trend = orderTrend.value
  const categories = (trend && trend.categories) || []
  const seriesRaw = (trend && trend.series) || []
  const palette = chartPalette()
  const colors = trendColors()
  // 后端保证 categories 与各 series.data 长度一致且缺口补 0，前端直接照画即可
  const series = seriesRaw.map((s, idx) => {
    const color = colors[idx % colors.length]
    return {
      name: s.name,
      type: 'line',
      data: s.data || [],
      smooth: true,
      symbol: 'circle',
      symbolSize: 5,
      itemStyle: { color },
      lineStyle: { width: 2, color },
      // 只有第一条序列加面积渐变，避免多条线叠在一起看不清
      areaStyle:
        idx === 0
          ? {
              color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
                { offset: 0, color: withAlpha(palette.primary, 0.25) },
                { offset: 1, color: withAlpha(palette.primary, 0) }
              ])
            }
          : undefined
    }
  })

  orderChart.setOption(
    {
      grid: { top: 36, left: 36, right: 12, bottom: 24 },
      tooltip: { trigger: 'axis' },
      legend:
        series.length > 1
          ? { top: 0, right: 0, icon: 'circle', itemWidth: 8, itemHeight: 8 }
          : undefined,
      xAxis: {
        type: 'category',
        data: categories,
        boundaryGap: false,
        axisLine: { lineStyle: { color: palette.border } },
        axisLabel: { color: palette.text3, fontSize: tokenPx('--nl-font-caption', 11) }
      },
      yAxis: {
        type: 'value',
        axisLine: { show: false },
        axisLabel: { color: palette.text3, fontSize: tokenPx('--nl-font-caption', 11) },
        splitLine: { lineStyle: { color: palette.divider } }
      },
      series
    },
    true
  )
}

/* ============ 渲染：完成率环形 ============ */
function renderCompletionChart() {
  if (!completionChartRef.value) return
  completionChart = completionChart?.dispose() || echarts.init(completionChartRef.value)

  const rate = kpi.value.completionRate
  const palette = chartPalette()
  completionChart.setOption(
    {
      series: [
        {
          type: 'pie',
          radius: ['70%', '88%'],
          avoidLabelOverlap: false,
          startAngle: 90,
          itemStyle: { borderRadius: 6, borderColor: palette.card, borderWidth: 2 },
          label: { show: false },
          labelLine: { show: false },
          data: [
            { value: rate, name: '已完成', itemStyle: { color: palette.success } },
            { value: Math.max(100 - rate, 0), name: '未完成', itemStyle: { color: palette.border } }
          ]
        }
      ]
    },
    true
  )
}

/* ============ 渲染：漏服率 ============ */
function renderMissedChart() {
  if (!missedChartRef.value) return
  missedChart = missedChart?.dispose() || echarts.init(missedChartRef.value)

  // medication-missed 返回的是「任务总数 / 已服用 / 漏服」三条计数的序列，
  // 而卡片标题是「漏服率（%）」，所以这里按周期现算漏服率 = 漏服 / 任务总数 * 100
  const chart = (medicationStat.value && medicationStat.value.chart) || null
  const categories = (chart && chart.categories) || []
  const seriesRaw = (chart && chart.series) || []
  const total = seriesRaw[0] && seriesRaw[0].data ? seriesRaw[0].data : []
  const missed = seriesRaw[2] && seriesRaw[2].data ? seriesRaw[2].data : []
  const rateData = categories.map((_, i) => {
    const t = Number(total[i]) || 0
    const m = Number(missed[i]) || 0
    return t > 0 ? Number(((m / t) * 100).toFixed(2)) : 0
  })

  const palette = chartPalette()

  missedChart.setOption(
    {
      grid: { top: 16, left: 36, right: 12, bottom: 22 },
      tooltip: { trigger: 'axis', valueFormatter: (v) => `${v}%` },
      xAxis: {
        type: 'category',
        data: categories,
        axisLine: { lineStyle: { color: palette.border } },
        axisLabel: { color: palette.text3, fontSize: tokenPx('--nl-font-micro', 10) }
      },
      yAxis: {
        type: 'value',
        axisLine: { show: false },
        axisLabel: {
          color: palette.text3,
          fontSize: tokenPx('--nl-font-micro', 10),
          formatter: '{value}%'
        },
        splitLine: { lineStyle: { color: palette.divider } }
      },
      series: [
        {
          name: '漏服率',
          type: 'line',
          data: rateData,
          smooth: true,
          symbol: 'circle',
          symbolSize: 5,
          itemStyle: { color: palette.warning },
          lineStyle: { width: 2, color: palette.warning },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: withAlpha(palette.warning, 0.25) },
              { offset: 1, color: withAlpha(palette.warning, 0) }
            ])
          }
        }
      ]
    },
    true
  )
}

/* ============ 渲染：用户构成（角色分布柱状图） ============ */
function renderGrowthChart() {
  if (!growthChartRef.value) return
  growthChart = growthChart?.dispose() || echarts.init(growthChartRef.value)

  // 后端没有「按月用户增长」接口，这里用总览里真实存在的角色人数字段画构成
  const u = (overview.value && overview.value.user) || {}
  const cats = ['老人', '家属', '陪诊员', '管理员']
  const data = [u.elderCount || 0, u.familyCount || 0, u.companionCount || 0, u.adminCount || 0]
  const palette = chartPalette()

  growthChart.setOption(
    {
      grid: { top: 20, left: 36, right: 12, bottom: 24 },
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      xAxis: {
        type: 'category',
        data: cats,
        axisLine: { lineStyle: { color: palette.border } },
        axisLabel: { color: palette.text3, fontSize: tokenPx('--nl-font-caption', 11) }
      },
      yAxis: {
        type: 'value',
        axisLine: { show: false },
        axisLabel: { color: palette.text3, fontSize: tokenPx('--nl-font-caption', 11) },
        splitLine: { lineStyle: { color: palette.divider } }
      },
      series: [
        {
          type: 'bar',
          data,
          barWidth: '46%',
          itemStyle: {
            borderRadius: [6, 6, 0, 0],
            // 渐变两端同源：深色用 --nl-purple，浅色是它叠在白底上的淡紫
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: palette.purple },
              { offset: 1, color: withAlpha(palette.purple, 0.65) }
            ])
          }
        }
      ]
    },
    true
  )
}

function renderAll() {
  renderOrderChart()
  renderCompletionChart()
  renderMissedChart()
  renderGrowthChart()
}

function handleResize() {
  orderChart?.resize()
  completionChart?.resize()
  missedChart?.resize()
  growthChart?.resize()
}

/* ============ 数据加载 ============ */
const medicationStat = ref(null)
// 空态：不是 loading 且总览为空（后端返回 null 或完全无数据）
const isEmpty = computed(() => !loading.value && !overview.value)
/** R4：五个统计接口并行拉取，任一失败都归到可重试的错误态，而不是「暂无数据」 */
const loadError = ref(false)

async function loadDashboard() {
  loading.value = true
  const params = rangeParams()
  try {
    // 五个统计接口并行拉取，互不依赖
    const [ov, trend, rank, med] = await Promise.all([
      getOverview(params),
      getOrderTrend(params),
      getCompanionRank({ ...params, limit: 10, metric: 'ORDER_COUNT' }),
      getMedicationMissedStat(params)
    ])
    overview.value = ov
    orderTrend.value = trend
    companionTop.value = rank || []
    medicationStat.value = med
    loadError.value = false
  } catch {
    // 拦截器已弹过错误提示，这里只兜底把数据清空，交给错误态展示
    overview.value = null
    orderTrend.value = null
    companionTop.value = []
    medicationStat.value = null
    loadError.value = true
  } finally {
    loading.value = false
    // DOM 此刻才真正渲染出来，等下一帧再量尺寸画 ECharts，否则拿不到宽高
    await nextTick()
    renderAll()
  }
}

onMounted(() => {
  loadDashboard()
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
})

// 切换时间窗重新拉数并重绘，不在前端本地切分（本地切分只能切已加载的那一段）
watch(range, loadDashboard)
</script>

<template>
  <div class="dash">
    <!-- 筛选 -->
    <section class="dash__filter">
      <el-radio-group v-model="range" size="default">
        <el-radio-button value="1d">今日</el-radio-button>
        <el-radio-button value="7d">近 7 天</el-radio-button>
        <el-radio-button value="30d">近 30 天</el-radio-button>
        <el-radio-button value="90d">近 90 天</el-radio-button>
      </el-radio-group>
      <span class="nl-caption nl-text-muted">范围 · {{ rangeMap[range] }}</span>
    </section>

    <NlSkeleton v-if="loading" :count="6" />

    <NlEmpty
      v-else-if="loadError"
      type="network"
      title="数据看板加载失败"
      action-text="重试"
      @action="loadDashboard"
    />

    <NlEmpty
      v-else-if="isEmpty"
      type="empty"
      title="暂无数据"
      description="当前时间范围内还没有可统计的数据"
      action-text="刷新"
      @action="loadDashboard"
    />

    <template v-else>
      <!-- KPI -->
      <section class="kpi-grid">
        <div class="kpi">
          <div class="kpi__label">订单总数</div>
          <div class="kpi__val is-num">{{ kpi.totalOrders.toLocaleString() }}</div>
          <div class="kpi__trend is-num">本周期全部订单</div>
        </div>
        <div class="kpi">
          <div class="kpi__label">完成订单</div>
          <div class="kpi__val is-num">{{ kpi.completed.toLocaleString() }}</div>
          <div class="kpi__trend is-num">含已评价</div>
        </div>
        <div class="kpi">
          <div class="kpi__label">完成率</div>
          <div class="kpi__val kpi__val--success is-num">{{ kpi.completionRate }}%</div>
          <div class="kpi__trend">未完成 {{ (100 - kpi.completionRate).toFixed(1) }}%</div>
        </div>
        <div class="kpi">
          <div class="kpi__label">用户数</div>
          <div class="kpi__val is-num">{{ kpi.users.toLocaleString() }}</div>
          <div class="kpi__trend is-num">全量累计</div>
        </div>
      </section>

      <!-- 第一行：订单趋势 + 完成率 -->
      <div class="row">
        <NlCard title="订单趋势" class="row__main">
          <div ref="orderChartRef" class="chart chart--lg" />
        </NlCard>
        <NlCard title="完成率" class="row__side">
          <div class="completion">
            <div ref="completionChartRef" class="chart chart--ring" />
            <div class="completion__center">
              <div class="completion__val is-num">{{ kpi.completionRate }}%</div>
              <div class="completion__lbl">已完成</div>
            </div>
          </div>
        </NlCard>
      </div>

      <!-- 第二行：漏服率 + 用户构成 -->
      <div class="row">
        <NlCard title="漏服率（%）">
          <div ref="missedChartRef" class="chart chart--sm" />
        </NlCard>
        <NlCard title="用户构成（角色分布）">
          <div ref="growthChartRef" class="chart chart--lg" />
        </NlCard>
      </div>

      <!-- 陪诊员 Top 10 -->
      <NlCard title="陪诊员排行 · Top 10（按接单数）" plain>
        <ol class="rank-list">
          <li v-for="c in companionTop" :key="c.rank" class="rank-item">
            <span :class="['rank-item__num', `is-top-${Math.min(c.rank, 3)}`]">{{ c.rank }}</span>
            <span class="rank-item__name">{{ c.companionName }}</span>
            <div class="rank-item__bar">
              <div
                class="rank-item__fill"
                :style="{ width: `${(c.orderCount / (companionTop[0]?.orderCount || 1)) * 100}%` }"
              />
            </div>
            <span class="rank-item__count is-num">{{ c.orderCount }}</span>
            <span class="rank-item__rate is-num">{{ c.completedRate }}</span>
          </li>
        </ol>
      </NlCard>
    </template>
  </div>
</template>

<style scoped lang="scss">
@use '@/styles/variables.scss' as *;

.dash {
  display: flex;
  flex-direction: column;
  gap: $nl-space-5;

  &__filter {
    display: flex;
    gap: $nl-space-3;
    align-items: center;
  }
}

.kpi-grid {
  display: grid;
  // desktop-adapt-v2 T-04：auto-fit + minmax(180px) 让 KPI 数量随容器宽度自适应
  // < 1024 → 2-3 列;≥ 1280 → 4-6 列;不会在小屏挤死、也不会在大屏留白
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: $nl-space-4;
}

.kpi {
  padding: $nl-space-4;
  background: var(--nl-bg-card);
  border: 1px solid var(--nl-border);
  border-radius: $nl-radius-card;

  &__label {
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
  }

  &__val {
    margin-top: $nl-space-2;
    font-size: var(--nl-font-display);
    font-weight: 700;
    color: var(--nl-text-1);

    &--success {
      color: var(--nl-success-text);
    }
  }

  /* R2：这里原本是 var(--nl-success)，四个 KPI 的说明文字全被涂成成功绿，
     包括「本周期全部订单」「全量累计」这种纯中性描述 —— 既语义误用，
     #17B26A 在白底也只有 2.76:1。说明文字一律走中性灰。 */
  &__trend {
    margin-top: $nl-space-2;
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
  }
}

.row {
  display: grid;
  // desktop-adapt-v2 T-04：< 1024 堆叠;≥ 1024 双列,完成率卡片有最小宽度不被压扁
  grid-template-columns: 1fr;
  gap: $nl-space-4;

  &__main,
  &__side {
    margin: 0;
  }
}

@media (min-width: 1024px) {
  .row {
    grid-template-columns: minmax(0, 2fr) minmax(280px, 1fr);
  }
}

.chart {
  width: 100%;
  height: 280px;

  &--lg {
    height: 300px;
  }
  &--sm {
    height: 220px;
  }
  &--ring {
    height: 220px;
  }
}

.completion {
  position: relative;
  height: 220px;

  &__center {
    position: absolute;
    inset: 0;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
  }

  &__val {
    font-size: var(--nl-font-display);
    font-weight: 700;
    color: var(--nl-success-text);
  }

  &__lbl {
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
  }
}

.rank-list {
  padding: 0;
  margin: 0;
  list-style: none;
}

.rank-item {
  display: grid;
  grid-template-columns: 32px 80px 1fr 60px 50px;
  gap: $nl-space-3;
  align-items: center;
  padding: 8px 0;
  font-size: var(--nl-font-body);

  & + .rank-item {
    border-top: 1px dashed var(--nl-divider);
  }

  &__num {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 24px;
    height: 24px;
    font-size: var(--nl-font-caption);
    font-weight: 700;
    color: var(--nl-text-2);
    background: var(--nl-neutral-chip);
    border-radius: 50%;

    /* R2：白字在这三个底色上只有 2.0~2.5:1，不达 AA；换 --nl-text-1 后
       6~8:1，金/银/铜的识别度完全保留。底色收进 --nl-rank-* 令牌。 */
    &.is-top-1 {
      color: var(--nl-text-1);
      background: var(--nl-rank-1);
    }
    &.is-top-2 {
      color: var(--nl-text-1);
      background: var(--nl-rank-2);
    }
    &.is-top-3 {
      color: var(--nl-text-1);
      background: var(--nl-rank-3);
    }
  }

  &__name {
    font-weight: 500;
  }

  &__bar {
    height: 8px;
    background: var(--nl-bg-sunken);
    border-radius: 999px;
    overflow: hidden;
  }

  &__fill {
    height: 100%;
    background: var(--nl-primary-gradient);
    border-radius: 999px;
  }

  &__count {
    color: var(--nl-text-1);
    text-align: right;
    font-weight: 600;
  }

  &__rate {
    color: var(--nl-success-text);
    text-align: right;
    font-size: var(--nl-font-caption);
  }
}
</style>
