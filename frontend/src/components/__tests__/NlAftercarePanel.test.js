import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import NlAftercarePanel from '@/components/NlAftercarePanel.vue'
import NlSkeleton from '@/components/NlSkeleton.vue'
import { AFTERCARE_DISCLAIMER, normalizeChecklist } from '@/utils/aftercare'

/**
 * 诊后清单只读面板单测。
 *
 * 面板是纯展示组件：所有写操作都靠事件抛出去，所以这里重点验三件事 ——
 *   1. 三态（未创建 / 加载失败 / 空白）各走各的分支，不互相串；
 *   2. `editable` 为 false 时**一个写入口都不渲染**（老人端靠这条保证只读）；
 *   3. 终态复诊不再出「编辑 / 已复诊 / 取消复诊」（后端 13006，前端不该给点不到的门）。
 */
describe('NlAftercarePanel 诊后清单只读面板', () => {
  function mountPanel(props = {}) {
    return mount(NlAftercarePanel, {
      props: { checklist: null, editable: false, ...props },
      global: {
        stubs: {
          'el-button': {
            props: ['disabled'],
            emits: ['click'],
            template:
              '<button type="button" class="el-button-stub" :disabled="disabled" @click="onClick"><slot /></button>',
            methods: {
              onClick() {
                this.$emit('click')
              }
            }
          }
        }
      }
    })
  }

  const fullChecklist = () =>
    normalizeChecklist({
      id: 9001,
      remark: '老人当天精神不错',
      editable: true,
      reports: [
        {
          id: 9101,
          itemName: '血常规',
          resultText: '已出报告',
          referenceRange: '3.5-9.5',
          examDate: '2026-12-03',
          hospital: '示例医院',
          department: '内科',
          attachments: [{ fileId: 'f_8001' }, { fileId: 'f_8002' }]
        }
      ],
      advices: [
        {
          id: 9201,
          adviceType: 'MEDICATION',
          adviceTypeLabel: '用药',
          medicineName: '示例药名',
          frequency: '每日两次',
          timePoints: '08:00,20:00',
          content: '按就诊医院交代的用法服用'
        }
      ],
      followups: [
        {
          id: 9301,
          followupDate: '2026-12-17',
          period: 'AM',
          periodLabel: '上午',
          hospital: '示例医院',
          status: 'PENDING',
          statusLabel: '待复诊'
        },
        {
          id: 9302,
          followupDate: '2026-12-20',
          period: 'PM',
          status: 'DONE',
          statusLabel: '已复诊'
        }
      ]
    })

  it('加载中渲染骨架，不渲染任何空态文案', () => {
    const wrapper = mountPanel({ loading: true })
    expect(wrapper.findComponent(NlSkeleton).exists()).toBe(true)
    expect(wrapper.text()).not.toContain('还没有诊后清单')
  })

  it('加载失败给重试，点击抛 retry', async () => {
    const wrapper = mountPanel({ error: true })
    expect(wrapper.text()).toContain('诊后清单加载失败')
    const btn = wrapper.findAll('.el-button-stub').find((b) => b.text().includes('重试'))
    expect(btn).toBeDefined()
    await btn.trigger('click')
    expect(wrapper.emitted('retry')).toHaveLength(1)
  })

  it('清单未创建：可写时给「开始记录」并抛 create，只读时不给按钮', async () => {
    const writable = mountPanel({ checklist: null, editable: true })
    expect(writable.text()).toContain('还没有诊后清单')
    const btn = writable.findAll('.el-button-stub').find((b) => b.text().includes('开始记录'))
    expect(btn).toBeDefined()
    await btn.trigger('click')
    expect(writable.emitted('create')).toHaveLength(1)

    const readonly = mountPanel({ checklist: null, editable: false })
    expect(readonly.text()).toContain('还没有诊后清单')
    expect(readonly.findAll('.el-button-stub')).toHaveLength(0)
  })

  it('只读且全空：一句话交代，不摊三个空区块', () => {
    const wrapper = mountPanel({ checklist: normalizeChecklist({ id: 1 }), editable: false })
    expect(wrapper.text()).toContain('还没有记录')
    expect(wrapper.text()).not.toContain('检查报告')
    expect(wrapper.text()).not.toContain('医嘱要点')
  })

  it('渲染三类条目与免责句', () => {
    const wrapper = mountPanel({ checklist: fullChecklist(), editable: false })
    const text = wrapper.text()
    expect(text).toContain(AFTERCARE_DISCLAIMER)
    expect(text).toContain('老人当天精神不错')
    expect(text).toContain('血常规')
    expect(text).toContain('参考范围：3.5-9.5')
    expect(text).toContain('示例医院 · 内科')
    expect(text).toContain('示例药名')
    expect(text).toContain('每日两次 · 08:00,20:00')
    expect(text).toContain('2026-12-17')
    expect(text).toContain('待复诊')
  })

  it('只读时一个写入口都不渲染', () => {
    const wrapper = mountPanel({ checklist: fullChecklist(), editable: false })
    const labels = wrapper.findAll('.el-button-stub').map((b) => b.text())
    // 只允许「附件 N」这种读入口
    labels.forEach((label) => {
      expect(label).toMatch(/^附件 \d+$/)
    })
    expect(labels).toEqual(['附件 1', '附件 2'])
  })

  it('可写时三类条目各出添加入口，并抛 add(kind)', async () => {
    const wrapper = mountPanel({ checklist: fullChecklist(), editable: true })
    const addBtn = wrapper.findAll('.el-button-stub').find((b) => b.text() === '添加')
    expect(addBtn).toBeDefined()
    await addBtn.trigger('click')
    expect(wrapper.emitted('add')[0]).toEqual(['report'])
  })

  it('附件点击抛 open(report, attachment)，不直连 /uploads', async () => {
    const wrapper = mountPanel({ checklist: fullChecklist(), editable: false })
    const btn = wrapper.findAll('.el-button-stub').find((b) => b.text() === '附件 1')
    await btn.trigger('click')
    const [report, attachment] = wrapper.emitted('open')[0]
    expect(report.id).toBe(9101)
    expect(attachment.fileId).toBe('f_8001')
    // 面板里不出现任何可直连的 <img src>，附件只能走受控端点
    expect(wrapper.findAll('img')).toHaveLength(0)
  })

  it('待复诊条目出「已复诊 / 取消复诊 / 编辑」，点击抛 mark(followup, status)', async () => {
    const wrapper = mountPanel({ checklist: fullChecklist(), editable: true })
    const doneBtn = wrapper.findAll('.el-button-stub').find((b) => b.text() === '已复诊')
    expect(doneBtn).toBeDefined()
    await doneBtn.trigger('click')
    const [followup, status] = wrapper.emitted('mark')[0]
    expect(followup.id).toBe(9301)
    expect(status).toBe('DONE')

    const cancelBtn = wrapper.findAll('.el-button-stub').find((b) => b.text() === '取消复诊')
    await cancelBtn.trigger('click')
    expect(wrapper.emitted('mark')[1][1]).toBe('CANCELLED')
  })

  it('终态复诊只留删除，不再出编辑与状态按钮（后端 13006）', () => {
    const checklist = normalizeChecklist({
      id: 1,
      editable: true,
      followups: [{ id: 9302, followupDate: '2026-12-20', status: 'DONE', statusLabel: '已复诊' }]
    })
    const wrapper = mountPanel({ checklist, editable: true })
    const labels = wrapper.findAll('.el-button-stub').map((b) => b.text())
    expect(labels).toContain('删除')
    expect(labels).not.toContain('编辑')
    expect(labels).not.toContain('已复诊')
    expect(labels).not.toContain('取消复诊')
  })

  it('附件已满 3 个时上传入口被禁用', () => {
    const checklist = normalizeChecklist({
      id: 1,
      editable: true,
      reports: [
        {
          id: 9101,
          itemName: '血常规',
          attachments: [{ fileId: 'a' }, { fileId: 'b' }, { fileId: 'c' }]
        }
      ]
    })
    const wrapper = mountPanel({ checklist, editable: true })
    const uploadBtn = wrapper.findAll('.el-button-stub').find((b) => b.text() === '上传附件')
    expect(uploadBtn.attributes('disabled')).toBeDefined()
  })

  it('备注修改入口抛 edit-remark', async () => {
    const wrapper = mountPanel({ checklist: fullChecklist(), editable: true })
    const btn = wrapper.findAll('.el-button-stub').find((b) => b.text() === '修改')
    expect(btn).toBeDefined()
    await btn.trigger('click')
    expect(wrapper.emitted('edit-remark')).toHaveLength(1)
  })
})
