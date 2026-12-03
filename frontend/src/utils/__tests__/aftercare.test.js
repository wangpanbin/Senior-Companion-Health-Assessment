import { describe, it, expect } from 'vitest'
import {
  AFTERCARE_DISCLAIMER,
  AFTERCARE_LIMITS,
  ADVICE_TYPE_OPTIONS,
  ATTACHMENT_MIME_TYPES,
  adviceTypeText,
  checklistCounts,
  followupPeriodText,
  followupStatusText,
  isChecklistBlank,
  isFollowupFinal,
  medicationHintsFromChecklist,
  normalizeChecklist,
  parseFirstTimePoint,
  parseFrequencyCount,
  todayDateString,
  validateAdviceForm,
  validateAttachmentFile,
  validateFollowupForm,
  validateRemark,
  validateReportForm
} from '../aftercare'
import { FORBIDDEN_JUDGMENT_WORDS } from '../elderHealth'

/**
 * 诊后清单展示口径与预校验单测（ADR-0027）。
 *
 * 保护三条不变量：
 *   1. 平台自产文案不出现结论式判断词（合规红线-1）；
 *   2. 归一后三类条目恒为数组 —— 视图侧只写 `.length`，不再有可选链；
 *   3. 预校验与后端 13005 / 13007 / 13008 同口径（前端只是少发一次请求，不是第二道真源）。
 */
describe('aftercare 展示口径与预校验', () => {
  describe('合规', () => {
    it('免责句不命中任何结论式判断词', () => {
      FORBIDDEN_JUDGMENT_WORDS.forEach((word) => {
        expect(AFTERCARE_DISCLAIMER.includes(word), `免责句命中禁词「${word}」`).toBe(false)
      })
    })

    it('免责句明确「不构成医疗建议」且指回就诊医院', () => {
      expect(AFTERCARE_DISCLAIMER).toContain('不构成医疗建议')
      expect(AFTERCARE_DISCLAIMER).toContain('以就诊医院为准')
    })
  })

  describe('标签兜底', () => {
    it('后端下发 label 时一律优先用后端的', () => {
      expect(adviceTypeText('MEDICATION', '用药（后端）')).toBe('用药（后端）')
      expect(followupPeriodText('AM', '上午（后端）')).toBe('上午（后端）')
      expect(followupStatusText('PENDING', '待复诊（后端）')).toBe('待复诊（后端）')
    })

    it('后端没给 label 时兜底成中文，不露出裸枚举名', () => {
      expect(adviceTypeText('RECHECK')).toBe('复查')
      expect(followupPeriodText('PM')).toBe('下午')
      expect(followupStatusText('CANCELLED')).toBe('已取消')
    })

    it('未知枚举回落成原值而不是空串（便于排查）', () => {
      expect(adviceTypeText('NOT_A_TYPE')).toBe('NOT_A_TYPE')
      expect(adviceTypeText(undefined)).toBe('')
    })

    it('下拉项与文案表同源（不维护第二份表）', () => {
      expect(ADVICE_TYPE_OPTIONS.map((o) => o.key)).toEqual([
        'MEDICATION',
        'RECHECK',
        'PRECAUTION',
        'OTHER'
      ])
    })

    it('DONE / CANCELLED 是终态，PENDING 不是', () => {
      expect(isFollowupFinal('DONE')).toBe(true)
      expect(isFollowupFinal('CANCELLED')).toBe(true)
      expect(isFollowupFinal('PENDING')).toBe(false)
      expect(isFollowupFinal(undefined)).toBe(false)
    })
  })

  describe('normalizeChecklist', () => {
    it('未创建（null / undefined）返回 null，不返回空壳', () => {
      expect(normalizeChecklist(null)).toBeNull()
      expect(normalizeChecklist(undefined)).toBeNull()
    })

    it('三类条目缺失时补成空数组，其余字段原样保留', () => {
      const out = normalizeChecklist({ id: 9, remark: 'r', editable: true })
      expect(out.reports).toEqual([])
      expect(out.advices).toEqual([])
      expect(out.followups).toEqual([])
      expect(out.id).toBe(9)
      expect(out.remark).toBe('r')
      expect(out.editable).toBe(true)
    })

    it('非数组的条目字段也归一成空数组（防 .length 抛错）', () => {
      const out = normalizeChecklist({ reports: 'oops', advices: null, followups: 3 })
      expect(out.reports).toEqual([])
      expect(out.advices).toEqual([])
      expect(out.followups).toEqual([])
    })
  })

  describe('isChecklistBlank / checklistCounts', () => {
    it('清单为 null 时算空白', () => {
      expect(isChecklistBlank(null)).toBe(true)
    })

    it('三类条目全空且无备注算空白', () => {
      expect(isChecklistBlank(normalizeChecklist({ id: 1 }))).toBe(true)
    })

    it('只有空白备注（空格）仍算空白', () => {
      expect(isChecklistBlank(normalizeChecklist({ id: 1, remark: '   ' }))).toBe(true)
    })

    it('任一条目或备注非空就不算空白', () => {
      expect(isChecklistBlank(normalizeChecklist({ advices: [{ id: 1 }] }))).toBe(false)
      expect(isChecklistBlank(normalizeChecklist({ remark: '有备注' }))).toBe(false)
    })

    it('计数取数组长度，缺数据时为 0', () => {
      expect(checklistCounts(normalizeChecklist({ reports: [{}, {}] }))).toEqual({
        reports: 2,
        advices: 0,
        followups: 0
      })
      expect(checklistCounts(null)).toEqual({ reports: 0, advices: 0, followups: 0 })
    })
  })

  describe('medicationHintsFromChecklist', () => {
    it('只取 MEDICATION 且有药名的要点', () => {
      const hints = medicationHintsFromChecklist(
        normalizeChecklist({
          advices: [
            { id: 1, adviceType: 'MEDICATION', medicineName: '甲药', frequency: '每日两次' },
            { id: 2, adviceType: 'RECHECK', medicineName: '乙药' },
            { id: 3, adviceType: 'MEDICATION', medicineName: '   ' },
            { id: 4, adviceType: 'MEDICATION' }
          ]
        })
      )
      expect(hints).toEqual([
        { adviceId: 1, drugName: '甲药', frequency: '每日两次', timePoints: '' }
      ])
    })

    it('不带 content —— 正文可能含剂量，草稿链路契约是「响应不含 dosage」', () => {
      const hints = medicationHintsFromChecklist(
        normalizeChecklist({
          advices: [{ id: 1, adviceType: 'MEDICATION', medicineName: '甲药', content: '每次 2 片' }]
        })
      )
      expect(hints[0]).not.toHaveProperty('content')
      expect(JSON.stringify(hints)).not.toContain('2 片')
    })

    it('清单为空时返回空数组', () => {
      expect(medicationHintsFromChecklist(null)).toEqual([])
    })
  })

  describe('parseFrequencyCount', () => {
    it('认得「每日 N 次」的阿拉伯与中文数字', () => {
      expect(parseFrequencyCount('每日两次')).toBe(2)
      expect(parseFrequencyCount('每日2次')).toBe(2)
      expect(parseFrequencyCount('每天三次')).toBe(3)
      expect(parseFrequencyCount('一日四次')).toBe(4)
      expect(parseFrequencyCount('每日1次')).toBe(1)
    })

    it('认得带括注的写法', () => {
      expect(parseFrequencyCount('每日两次（饭后）')).toBe(2)
    })

    it('认不出的写法返回 null，由调用方回落 —— 不做推断', () => {
      expect(parseFrequencyCount('早晚各一次')).toBeNull()
      expect(parseFrequencyCount('遵医嘱')).toBeNull()
      expect(parseFrequencyCount('每日五次')).toBeNull()
      expect(parseFrequencyCount('')).toBeNull()
      expect(parseFrequencyCount(undefined)).toBeNull()
    })
  })

  describe('parseFirstTimePoint', () => {
    it('取第一个 HH:mm', () => {
      expect(parseFirstTimePoint('08:00,20:00')).toBe('08:00')
      expect(parseFirstTimePoint('20:00')).toBe('20:00')
      expect(parseFirstTimePoint('早上 07:30')).toBe('07:30')
    })

    it('认不出返回 null', () => {
      expect(parseFirstTimePoint('早餐后')).toBeNull()
      expect(parseFirstTimePoint('25:00')).toBeNull()
      expect(parseFirstTimePoint('')).toBeNull()
    })
  })

  describe('validateReportForm', () => {
    it('项目名必填', () => {
      expect(validateReportForm({ itemName: '' })).toBe('请填写检查项目名')
      expect(validateReportForm({ itemName: '   ' })).toBe('请填写检查项目名')
      expect(validateReportForm({})).toBe('请填写检查项目名')
    })

    it('其余字段可空', () => {
      expect(validateReportForm({ itemName: '血常规' })).toBeNull()
    })

    it('超长被拦下并给出上限', () => {
      const long = 'x'.repeat(AFTERCARE_LIMITS.itemName + 1)
      expect(validateReportForm({ itemName: long })).toBe(
        '检查项目名最多 ' + AFTERCARE_LIMITS.itemName + ' 字'
      )
    })
  })

  describe('validateAdviceForm', () => {
    it('类型非法被拦下', () => {
      expect(validateAdviceForm({ adviceType: 'NOT_A_TYPE', content: 'x' })).toBe('请选择要点类型')
      expect(validateAdviceForm({ content: 'x' })).toBe('请选择要点类型')
    })

    it('正文必填', () => {
      expect(validateAdviceForm({ adviceType: 'MEDICATION', content: '' })).toBe('请填写要点正文')
    })

    it('非用药类型不要求药名', () => {
      expect(validateAdviceForm({ adviceType: 'PRECAUTION', content: '注意休息' })).toBeNull()
    })
  })

  describe('validateFollowupForm', () => {
    const today = '2026-12-03'

    it('日期必填且必须是 yyyy-MM-dd', () => {
      expect(validateFollowupForm({}, today)).toBe('请选择复诊日期')
      expect(validateFollowupForm({ followupDate: '2026/12/03' }, today)).toBe(
        '复诊日期格式应为 yyyy-MM-dd'
      )
    })

    it('早于今天被拦下（后端 13005 的前端同口径）', () => {
      expect(validateFollowupForm({ followupDate: '2026-12-02' }, today)).toBe(
        '复诊日期不能早于今天'
      )
    })

    it('今天与未来都放行', () => {
      expect(validateFollowupForm({ followupDate: '2026-12-03' }, today)).toBeNull()
      expect(validateFollowupForm({ followupDate: '2027-01-01' }, today)).toBeNull()
    })

    it('时段给了就必须是合法枚举', () => {
      expect(validateFollowupForm({ followupDate: '2026-12-17', period: 'NOON' }, today)).toBe(
        '请选择复诊时段'
      )
      expect(validateFollowupForm({ followupDate: '2026-12-17', period: 'AM' }, today)).toBeNull()
    })

    it('日期错误优先于其它字段（只传日期也能拿到日期错误）', () => {
      expect(validateFollowupForm({ followupDate: '2026-12-01' }, today)).toBe(
        '复诊日期不能早于今天'
      )
    })
  })

  describe('validateRemark', () => {
    it('可空，超长被拦', () => {
      expect(validateRemark('')).toBeNull()
      expect(validateRemark('ok')).toBeNull()
      expect(validateRemark('x'.repeat(AFTERCARE_LIMITS.remark + 1))).toBe(
        '备注最多 ' + AFTERCARE_LIMITS.remark + ' 字'
      )
    })
  })

  describe('validateAttachmentFile', () => {
    const file = (type, size) => ({ type, size })

    it('没选文件', () => {
      expect(validateAttachmentFile(null)).toBe('请选择文件')
    })

    it('已达 3 个上限时先拦数量', () => {
      expect(validateAttachmentFile(file('image/png', 100), 3)).toBe('每条报告最多 3 个附件')
    })

    it('类型不在白名单被拦', () => {
      expect(validateAttachmentFile(file('image/gif', 100), 0)).toBe(
        '仅支持 jpg / png / webp / pdf'
      )
    })

    it('白名单里的类型全部放行', () => {
      ATTACHMENT_MIME_TYPES.forEach((type) => {
        expect(validateAttachmentFile(file(type, 100), 0), type).toBeNull()
      })
    })

    it('超过 10MB 被拦', () => {
      expect(
        validateAttachmentFile(file('application/pdf', AFTERCARE_LIMITS.attachmentBytes + 1), 0)
      ).toBe('单个附件不超过 10MB')
      expect(
        validateAttachmentFile(file('application/pdf', AFTERCARE_LIMITS.attachmentBytes), 0)
      ).toBeNull()
    })
  })

  describe('todayDateString', () => {
    it('按本地时区取日期并补零', () => {
      expect(todayDateString(new Date(2026, 0, 5))).toBe('2026-01-05')
      expect(todayDateString(new Date(2026, 11, 31))).toBe('2026-12-31')
    })

    it('非法日期回落成今天而不是 NaN', () => {
      const out = todayDateString(new Date('not-a-date'))
      expect(out).toMatch(/^\d{4}-\d{2}-\d{2}$/)
    })
  })
})
