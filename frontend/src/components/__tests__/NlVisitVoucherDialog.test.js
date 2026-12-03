import { describe, it, expect, vi, afterEach } from 'vitest'
import { mount } from '@vue/test-utils'
import NlVisitVoucherDialog from '@/components/NlVisitVoucherDialog.vue'
import * as voucherUtils from '@/utils/visitVoucher'

describe('NlVisitVoucherDialog 一次就医过程存证凭证弹窗', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  function mountDialog(props = {}) {
    return mount(NlVisitVoucherDialog, {
      props: {
        modelValue: true,
        order: {
          id: 2001,
          orderNo: 'NL202612010099',
          status: 'REVIEWED',
          statusLabel: '已评价',
          elderName: '周爷爷',
          elderAge: 79,
          companionName: '陈陪诊',
          serviceTypeLabel: '全天陪诊',
          hospital: '海口市人民医院',
          department: '呼吸内科',
          visitTime: '2026-12-01 09:30:00',
          address: '海口市人民大道43号',
          fee: '198.00',
          actualFee: '208.00',
          acceptTime: '2026-12-01 08:05:00',
          finishTime: '2026-12-01 16:30:00',
          serviceSummary: '陪诊完成，已协助取药并告知复查时间。',
          servicePhotos: ['/uploads/demo1.jpg']
        },
        checkins: [
          {
            node: 'DEPART',
            nodeLabel: '陪诊员已出发',
            checkinTime: '2026-12-01 08:30:00',
            longitude: '110.331200',
            latitude: '20.031500',
            address: '出发点',
            operatorName: '陈*',
            photos: ['/uploads/checkin1.jpg']
          }
        ],
        statusLogs: [
          {
            operateTime: '2026-12-01 08:00:00',
            statusLabel: '已接单',
            operatorName: '陈陪诊',
            remark: '确认接单'
          }
        ],
        review: {
          score: 5,
          content: '陪诊很贴心',
          createTime: '2026-12-01 17:00:00',
          isValid: true
        },
        ...props
      },
      global: {
        stubs: {
          'el-dialog': {
            props: ['modelValue'],
            template:
              '<div v-if="modelValue" class="el-dialog-stub"><slot /><div class="el-dialog-footer"><slot name="footer" /></div></div>'
          },
          'el-button': {
            emits: ['click'],
            template: '<button type="button" @click="$emit(\'click\')"><slot /></button>'
          },
          'el-image': {
            props: ['src'],
            template: '<img class="el-image-stub" :src="src" />'
          }
        }
      }
    })
  }

  it('渲染凭证编号、时间轴、实际结算、评价、照片及免责声明，且生成时间不含 T/Z', () => {
    const wrapper = mountDialog()
    const text = wrapper.text()
    expect(text).toContain('EV-NL202612010099')
    expect(text).toContain('1 / 6')
    expect(text).toContain('2 张')
    expect(text).toContain('1 处正常')
    expect(text).toContain('实际结算 ¥208.00')
    expect(text).toContain('陪诊员已出发')
    expect(text).toContain('110.331200, 20.031500')
    expect(text).toContain('陪诊完成，已协助取药并告知复查时间。')
    expect(text).toContain('服务评价记录')
    expect(text).toContain('陪诊很贴心')
    expect(text).toContain('不构成医疗诊断')
    expect(wrapper.find('.voucher__sub').text()).not.toContain('T')
    expect(wrapper.findAll('.el-image-stub')).toHaveLength(2)
  })

  it('传入诊后清单时渲染该段与免责句，且不嵌任何附件图片', () => {
    const wrapper = mountDialog({
      aftercare: {
        id: 9001,
        remark: '老人当天精神不错',
        reports: [
          {
            itemName: '血常规',
            examDate: '2026-12-01',
            hospital: '海口市人民医院',
            department: '呼吸内科',
            resultText: '已出报告',
            attachments: [{ fileId: 'f_1', url: '/uploads/202612/a.pdf' }]
          }
        ],
        advices: [
          {
            adviceType: 'MEDICATION',
            adviceTypeLabel: '用药',
            medicineName: '示例药名',
            frequency: '每日两次',
            timePoints: '08:00,20:00',
            content: '按就诊医院交代的用法服用'
          }
        ],
        followups: [
          { followupDate: '2026-12-17', period: 'AM', periodLabel: '上午', status: 'PENDING' }
        ]
      }
    })
    const text = wrapper.text()
    expect(text).toContain('诊后清单（家属 / 陪诊员转述）')
    expect(text).toContain('四、诊后清单')
    expect(text).toContain('老人当天精神不错')
    expect(text).toContain('血常规')
    expect(text).toContain('海口市人民医院 · 呼吸内科')
    expect(text).toContain('附件 1 个（需在订单详情内查看）')
    expect(text).toContain('示例药名')
    expect(text).toContain('每日两次 · 08:00,20:00')
    expect(text).toContain('2026-12-17')
    expect(text).toContain('待复诊')
    expect(text).toContain('不构成医疗建议')
    // 附件只给个数：整份 DOM 里不能出现 /uploads 直链
    expect(wrapper.html()).not.toContain('/uploads/202612/a.pdf')
  })

  it('不传诊后清单时不渲染该段，其余段落编号保持不变', () => {
    const wrapper = mountDialog()
    expect(wrapper.text()).not.toContain('诊后清单（家属 / 陪诊员转述）')
    // 默认夹具带 1 张服务照片：不传清单时照片是第一个可选段（「四」），评价顺延到「五」
    expect(wrapper.text()).toContain('四、服务现场与取药凭证照片')
    expect(wrapper.text()).toContain('五、服务评价记录')
  })

  it('点击打印按钮调用 printVisitVoucher', async () => {
    const spy = vi.spyOn(voucherUtils, 'printVisitVoucher').mockReturnValue(true)
    const wrapper = mountDialog()
    const buttons = wrapper.findAll('.el-dialog-footer button')
    const printBtn = buttons.find((b) => b.text().includes('打印'))
    expect(printBtn).toBeDefined()
    await printBtn.trigger('click')
    expect(spy).toHaveBeenCalledTimes(1)
  })
})
