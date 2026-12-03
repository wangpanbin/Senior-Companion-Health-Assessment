import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import NlSosPanel from '@/components/NlSosPanel.vue'

vi.mock('@/api/message', () => ({
  triggerElderSos: vi.fn()
}))

import { triggerElderSos } from '@/api/message'

describe('NlSosPanel 一键 SOS 紧急求助组件', () => {
  let originalAudioContext

  beforeEach(() => {
    vi.useFakeTimers()
    originalAudioContext = window.AudioContext
    triggerElderSos.mockReset()
    triggerElderSos.mockResolvedValue({
      notifiedCount: 1,
      notifiedFamilyCount: 2,
      orderNo: 'NL202612020001',
      triggeredAt: '2026-12-02 16:50:00'
    })
  })

  afterEach(() => {
    vi.useRealTimers()
    window.AudioContext = originalAudioContext
  })

  function mountPanel(props = {}) {
    return mount(NlSosPanel, {
      props: { elderName: '张奶奶', ...props },
      global: {
        stubs: {
          'el-dialog': {
            props: ['modelValue'],
            template: '<div v-if="modelValue" class="el-dialog-stub"><slot /></div>'
          }
        }
      }
    })
  }

  function installMockAudioContext() {
    window.AudioContext = class {
      constructor() {
        this.currentTime = 0
        this.state = 'running'
        this.destination = {}
      }

      createOscillator() {
        return {
          type: 'sine',
          frequency: { setValueAtTime: vi.fn() },
          connect: vi.fn(),
          disconnect: vi.fn(),
          start: vi.fn(),
          stop: vi.fn(),
          onended: null
        }
      }

      createGain() {
        return {
          gain: {
            setValueAtTime: vi.fn(),
            exponentialRampToValueAtTime: vi.fn()
          },
          connect: vi.fn(),
          disconnect: vi.fn()
        }
      }

      close() {
        this.state = 'closed'
        return Promise.resolve()
      }
    }
  }

  it('支持音频时点击 SOS 响铃、调用后端通知在途陪诊员与家属并可暂停/恢复/解除', async () => {
    installMockAudioContext()
    const wrapper = mountPanel()

    expect(wrapper.find('.el-dialog-stub').exists()).toBe(false)

    await wrapper.find('.sos-card__trigger').trigger('click')
    await flushPromises()

    expect(triggerElderSos).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.el-dialog-stub').exists()).toBe(true)
    expect(wrapper.text()).toContain('紧急求助铃声提醒中')
    expect(wrapper.text()).toContain('张奶奶')
    // v1.7.2 起两侧都会投递，文案要把真实人数分开说清楚
    const notifyText = wrapper.text().replace(/\s+/g, '')
    expect(notifyText).toContain('已同步通知在途陪诊员（1人）、绑定家属（2人）·订单NL202612020001')

    const metaVals = wrapper.findAll('.sos-modal__meta-val')
    expect(metaVals[0].text()).toMatch(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/)
    expect(metaVals[0].text()).not.toContain('T')

    vi.advanceTimersByTime(3000)
    await wrapper.vm.$nextTick()
    expect(wrapper.text()).toContain('00:03')

    await wrapper.find('.sos-modal__btn--mute').trigger('click')
    expect(wrapper.text()).toContain('恢复铃声提醒')

    await wrapper.find('.sos-modal__btn--mute').trigger('click')
    expect(wrapper.text()).toContain('暂停铃声')

    await wrapper.find('.sos-modal__btn--safe').trigger('click')
    expect(wrapper.find('.el-dialog-stub').exists()).toBe(false)
    expect(wrapper.text()).toContain('确认安全并解除')

    wrapper.unmount()
  })

  it('无在途陪诊订单与接口失败时诚实提示仅本设备响铃', async () => {
    installMockAudioContext()
    triggerElderSos.mockResolvedValueOnce({
      notifiedCount: 0,
      notifiedFamilyCount: 0,
      orderNo: null
    })

    const wrapper = mountPanel()
    await wrapper.find('.sos-card__trigger').trigger('click')
    await flushPromises()
    // v1.7.2 起两那么都无人可通知时才降级为「仅本设备响铃」
    expect(wrapper.text()).toContain('也没有绑定家属可通知')

    await wrapper.find('.sos-modal__btn--safe').trigger('click')

    // v1.7.1 起客户端有 60 秒冷却（与后端 `nianglin.sos.cooldown-seconds` 对齐）：
    // 「再按一次」必须先走完冷却，否则按钮是 disabled —— 这正是防重复投递要的效果
    vi.advanceTimersByTime(60000)
    await wrapper.vm.$nextTick()

    triggerElderSos.mockRejectedValueOnce(new Error('network'))
    await wrapper.find('.sos-card__trigger').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('紧急提醒发送失败')

    wrapper.unmount()
  })

  it('设备不支持 Web Audio 时隐藏静音按钮并展示视觉提醒文案', async () => {
    window.AudioContext = undefined
    window.webkitAudioContext = undefined

    const wrapper = mountPanel()
    await wrapper.find('.sos-card__trigger').trigger('click')
    await flushPromises()

    expect(wrapper.find('.sos-modal__btn--mute').exists()).toBe(false)
    expect(wrapper.text()).toContain('当前设备不支持自动发声，已开启全屏紧急提醒')
    expect(wrapper.find('.sos-modal__btn--safe').exists()).toBe(true)

    wrapper.unmount()
  })

  /* ==================== v1.7.1：防重复投递 ==================== */

  it('连点两次只发一个请求（in-flight 锁），且客户端冷却期间按钮置灰并显示剩余秒数', async () => {
    installMockAudioContext()
    const wrapper = mountPanel()

    // 第一次点击：请求尚未返回时再点一下
    await wrapper.find('.sos-card__trigger').trigger('click')
    await wrapper.find('.sos-card__trigger').trigger('click')
    await flushPromises()

    expect(triggerElderSos).toHaveBeenCalledTimes(1)

    // 冷却期间文字退化成倒计时，而不是留一个没有解释的灰按钮
    const btn = wrapper.find('.sos-card__trigger')
    expect(btn.attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('秒后可再次求助')

    // 冷却走完后恢复可点
    vi.advanceTimersByTime(60000)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.sos-card__trigger').attributes('disabled')).toBeUndefined()
    expect(wrapper.text()).toContain('一键 SOS 紧急呼叫')

    wrapper.unmount()
  })

  it('后端 7010（冷却窗口内重复请求）不当作失败：提示「刚刚已发出过一次」', async () => {
    installMockAudioContext()
    triggerElderSos.mockRejectedValueOnce(
      Object.assign(new Error('紧急求助请求过于频繁，请稍后再试'), { code: 7010 })
    )

    const wrapper = mountPanel()
    await wrapper.find('.sos-card__trigger').trigger('click')
    await flushPromises()

    // 7010 语义是「刚才已经发过了」，不是失败 —— 文案不得出现「发送失败」
    expect(wrapper.text()).toContain('刚刚已经发出过一次紧急提醒')
    expect(wrapper.text()).not.toContain('紧急提醒发送失败')
    // 铃声仍在持续，不因 7010 中断
    expect(wrapper.text()).toContain('紧急求助铃声提醒中')

    wrapper.unmount()
  })
})
