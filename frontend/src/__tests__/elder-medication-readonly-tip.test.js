/**
 * 老人端用药页 · 只读提示里的「模式名」条件
 *
 * 回归点：medication.vue 的 NlNoticeBar 曾无条件渲染「您正在使用「老人模式」只读视图…」，
 * 未开启老人模式时也在说「老人模式」（首页同期已修，本页当时漏掉）。
 *
 * 判据三条：
 *   1) elderlyMode = true  → 原文案逐字不变；
 *   2) elderlyMode = false → 不出现「老人模式」字样，但保留「只读 / 家属代为确认」两个事实；
 *   3) 两态色调都是 warning（不许顺手改色调）。
 *
 * 注：docs/agents/testing.md §6.2 写的是「页面级不写单测，靠 Playwright 覆盖」。
 * 本文件是该规则之外的一次性回归断言：只锁这条提示的文案分支，不碰页面主流程。
 */
import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

/* 老人模式开关可控：本页只读 elderlyMode 一个字段 */
const appState = vi.hoisted(() => ({ elderlyMode: false }))
vi.mock('@/store/modules/app', () => ({ useAppStore: () => appState }))

/* 后端接口全部打桩：本测试只关心提示条，不让真实请求 / 拦截器介入 */
vi.mock('@/api/user', () => ({ getProfile: vi.fn(() => Promise.resolve({})) }))
vi.mock('@/api/medication', () => ({
  getTodayTasks: vi.fn(() => Promise.resolve([])),
  getMedicationCalendar: vi.fn(() => Promise.resolve(null)),
  listMedicationPlans: vi.fn(() => Promise.resolve({ records: [] }))
}))

/* mock 落位后再取组件 */
const { default: Medication } = await import('@/views/elder/medication.vue')

/** 页面壳 / 底栏 / 合规条与本断言无关，打桩掉；提示条保持真组件（被测的就是它） */
const PageShellStub = { name: 'NlPageShell', template: '<div class="shell-stub"><slot /></div>' }

async function mountPage() {
  const wrapper = mount(Medication, {
    global: {
      stubs: { NlPageShell: PageShellStub, NlAppTabBar: true, NlComplianceBar: true }
    }
  })
  await flushPromises() // onMounted(reloadAll) 是异步的
  return wrapper
}

function noticeBar(wrapper) {
  const bar = wrapper.find('.nl-noticebar')
  expect(bar.exists(), '用药页必须渲染只读提示条').toBe(true)
  return bar
}

beforeEach(() => {
  appState.elderlyMode = false
})

describe('老人端用药页 · 只读提示', () => {
  it('开启老人模式：原文案逐字不变', async () => {
    appState.elderlyMode = true
    const text = noticeBar(await mountPage()).text()

    expect(text).toContain('您正在使用「老人模式」只读视图，服药确认将由家属代为完成。')
    expect(text, '开启时不该出现通用只读说明').not.toContain('本页只展示信息')
  })

  it('未开启老人模式：不出现「老人模式」，但保留只读与家属代确认', async () => {
    appState.elderlyMode = false
    const text = noticeBar(await mountPage()).text()

    expect(text, '关闭时不能再说「老人模式」').not.toContain('老人模式')
    expect(text, '只读这一事实要保留').toContain('只读')
    expect(text, '家属代为确认这一事实要保留').toContain('服药确认将由家属代为完成')
  })

  it('两态色调都是 warning', async () => {
    appState.elderlyMode = true
    expect(noticeBar(await mountPage()).classes(), '开启时色调应为 warning').toContain('is-warning')

    appState.elderlyMode = false
    expect(noticeBar(await mountPage()).classes(), '关闭时色调应为 warning').toContain('is-warning')
  })
})
