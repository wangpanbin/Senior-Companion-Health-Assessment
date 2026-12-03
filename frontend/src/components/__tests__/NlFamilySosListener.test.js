import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import NlFamilySosListener from '@/components/NlFamilySosListener.vue'
import { useUserStore } from '@/store/modules/user'

const mockPush = vi.fn()
vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mockPush })
}))

let capturedCallback = null
let capturedMessageType = null
const mockStop = vi.fn()
vi.mock('@/api/message', () => ({
  subscribeSosAlert: vi.fn((cb, messageType) => {
    capturedCallback = cb
    capturedMessageType = messageType
    return { stop: mockStop }
  }),
  markRead: vi.fn().mockResolvedValue({ affected: 1, unreadCount: 0 })
}))

import { subscribeSosAlert, markRead } from '@/api/message'

describe('NlFamilySosListener 家属端 SOS 实时监听组件', () => {
  let originalAudioContext

  beforeEach(() => {
    setActivePinia(createPinia())
    capturedCallback = null
    capturedMessageType = null
    mockPush.mockReset()
    mockStop.mockReset()
    subscribeSosAlert.mockClear()
    markRead.mockClear()
    originalAudioContext = window.AudioContext
  })

  afterEach(() => {
    window.AudioContext = originalAudioContext
    vi.restoreAllMocks()
  })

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
          frequency: { setValueAtTime: vi.fn(), linearRampToValueAtTime: vi.fn() },
          connect: vi.fn(),
          start: vi.fn(),
          stop: vi.fn(),
          disconnect: vi.fn(),
          onended: null
        }
      }

      createGain() {
        return {
          gain: { setValueAtTime: vi.fn(), linearRampToValueAtTime: vi.fn() },
          connect: vi.fn(),
          disconnect: vi.fn()
        }
      }

      close() {
        return Promise.resolve()
      }

      resume() {
        return Promise.resolve()
      }
    }
  }

  function mountListener() {
    return mount(NlFamilySosListener, {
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

  it('非家属角色不建立 SSE 订阅', () => {
    const store = useUserStore()
    store.token = 'tok'
    store.userInfo = { id: 101, role: 'COMPANION' }

    const wrapper = mountListener()
    expect(subscribeSosAlert).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('家属订阅的是 ELDER_SOS_FAMILY，不与陪诊员的 ELDER_SOS 串台', () => {
    const store = useUserStore()
    store.token = 'tok'
    store.userInfo = { id: 501, role: 'FAMILY' }

    const wrapper = mountListener()
    expect(subscribeSosAlert).toHaveBeenCalledTimes(1)
    expect(capturedMessageType).toBe('ELDER_SOS_FAMILY')
    wrapper.unmount()
  })

  it('收到推送后弹窗响铃，点击查看订单跳转并标记已读', async () => {
    installMockAudioContext()
    const store = useUserStore()
    store.token = 'tok'
    store.userInfo = { id: 501, role: 'FAMILY' }

    const wrapper = mountListener()
    expect(capturedCallback).toBeTypeOf('function')

    capturedCallback({
      messageId: 9101,
      messageType: 'ELDER_SOS_FAMILY',
      title: '老人紧急求助',
      content: '您绑定照护的老人 张*海 发起了紧急求助（订单 NL202612020002），请立即联系确认安全。',
      bizId: 1002,
      linkUrl: '/family/order/1002'
    })
    await wrapper.vm.$nextTick()

    expect(wrapper.find('.el-dialog-stub').exists()).toBe(true)
    expect(wrapper.text()).toContain('老人紧急求助')
    expect(wrapper.text()).toContain('张*海')
    expect(wrapper.text()).toContain('NL202612020002')

    await wrapper.find('.family-sos__btn--primary').trigger('click')
    expect(markRead).toHaveBeenCalledWith(9101)
    expect(mockPush).toHaveBeenCalledWith('/family/order/1002')
    expect(wrapper.find('.el-dialog-stub').exists()).toBe(false)

    wrapper.unmount()
    expect(mockStop).toHaveBeenCalled()
  })

  it('无在途订单（bizId/linkUrl 均为 null）时不给跳转按钮，仍能确认关闭', async () => {
    installMockAudioContext()
    const store = useUserStore()
    store.token = 'tok'
    store.userInfo = { id: 501, role: 'FAMILY' }

    const wrapper = mountListener()

    capturedCallback({
      messageId: 9102,
      messageType: 'ELDER_SOS_FAMILY',
      title: '老人紧急求助',
      content: '您绑定照护的老人 张*海 发起了紧急求助，请立即联系确认安全。',
      bizId: null,
      linkUrl: null
    })
    await wrapper.vm.$nextTick()

    expect(wrapper.find('.el-dialog-stub').exists()).toBe(true)
    // 没有订单可跳：按钮整体不渲染，而不是给一个会跳 404 的入口
    expect(wrapper.find('.family-sos__btn--primary').exists()).toBe(false)

    await wrapper.find('.family-sos__btn--dismiss').trigger('click')
    expect(markRead).toHaveBeenCalledWith(9102)
    expect(mockPush).not.toHaveBeenCalled()
    expect(wrapper.find('.el-dialog-stub').exists()).toBe(false)

    wrapper.unmount()
  })

  it('登出后自动断开订阅并停铃', async () => {
    installMockAudioContext()
    const store = useUserStore()
    store.token = 'tok'
    store.userInfo = { id: 501, role: 'FAMILY' }

    const wrapper = mountListener()
    expect(subscribeSosAlert).toHaveBeenCalledTimes(1)

    capturedCallback({
      messageId: 9103,
      messageType: 'ELDER_SOS_FAMILY',
      bizId: null,
      linkUrl: null
    })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.el-dialog-stub').exists()).toBe(true)

    store.token = ''
    await wrapper.vm.$nextTick()

    expect(mockStop).toHaveBeenCalled()
    expect(wrapper.find('.el-dialog-stub').exists()).toBe(false)

    wrapper.unmount()
  })
})
