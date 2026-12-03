/**
 * 诊后清单的展示口径与前端预校验（ADR-0027 · docs/api/16-aftercare.md）
 *
 * ## 为什么单独一个模块
 *
 * 家属端订单详情、老人端健康页、凭证打印包三处都要渲染同一份清单，
 * 而「哪些词不能出现」「哪些字段多长」「复诊日期能不能早于今天」这几条规则
 * 一旦在三个视图里各写一遍，迟早分叉且没有测试会红。
 *
 * 这里只放**纯函数**：标签兜底、上限常量、入参预校验、判空。
 * 不发请求、不碰 DOM，因此可以整块单测。
 *
 * ## 合规
 *
 * 平台自产文案（下面的标签、免责句）不得出现「建议服用 / 推荐剂量 / 诊断为 /
 * 可能是 XX 病」这类表述；用户录入内容由后端过 SensitiveWordUtil，前端不重复实现词表。
 */

/** 展示面必须挂的免责句（docs/api/16-aftercare.md §四.3） */
export const AFTERCARE_DISCLAIMER = '内容由家属或陪诊员转述，不构成医疗建议，以就诊医院为准'

/* ---------------- 枚举文案（后端下发 label 时一律优先用后端的） ---------------- */

export const ADVICE_TYPE_TEXT = {
  MEDICATION: '用药',
  RECHECK: '复查',
  PRECAUTION: '注意事项',
  OTHER: '其他'
}

/** 医嘱要点类型下拉项（有顺序的列表，不是查词） */
export const ADVICE_TYPE_OPTIONS = Object.entries(ADVICE_TYPE_TEXT).map(([key, label]) => ({
  key,
  label
}))

export const FOLLOWUP_PERIOD_TEXT = {
  AM: '上午',
  PM: '下午',
  ANY: '全天'
}

export const FOLLOWUP_PERIOD_OPTIONS = Object.entries(FOLLOWUP_PERIOD_TEXT).map(([key, label]) => ({
  key,
  label
}))

export const FOLLOWUP_STATUS_TEXT = {
  PENDING: '待复诊',
  DONE: '已复诊',
  CANCELLED: '已取消'
}

/* ---------------- 上限（与后端 nianglin.aftercare.* 同口径，仅用于前端预校验） ---------------- */

/**
 * 前端预校验用的上限。
 *
 * ⚠️ 这不是真源：真源是后端 `nianglin.aftercare.*`（可配置）。前端只在超限时
 * **不发起请求**（docs/design/design.md §2.6），真正的兜底仍在后端（13007 / 13008）。
 */
export const AFTERCARE_LIMITS = {
  reportMax: 20,
  adviceMax: 20,
  followupMax: 10,
  attachmentMax: 3,
  attachmentBytes: 10 * 1024 * 1024,
  itemName: 100,
  resultText: 500,
  referenceRange: 255,
  hospital: 100,
  department: 100,
  medicineName: 100,
  frequency: 50,
  timePoints: 100,
  content: 500,
  remark: 500,
  followupRemark: 255
}

/** 附件允许的 MIME（服务端按文件头 magic bytes 判定，这里只做第一道筛） */
export const ATTACHMENT_MIME_TYPES = ['image/jpeg', 'image/png', 'image/webp', 'application/pdf']

/** <input type="file"> 的 accept 属性值 */
export const ATTACHMENT_ACCEPT = '.jpg,.jpeg,.png,.webp,.pdf'

/* ---------------- 标签兜底 ---------------- */

/**
 * 医嘱要点类型文案。
 * @param {string} [type] 枚举名
 * @param {string} [backendLabel] 后端下发的 adviceTypeLabel（优先）
 * @returns {string}
 */
export function adviceTypeText(type, backendLabel) {
  if (backendLabel) return backendLabel
  return ADVICE_TYPE_TEXT[type] || type || ''
}

/** 复诊时段文案 */
export function followupPeriodText(period, backendLabel) {
  if (backendLabel) return backendLabel
  return FOLLOWUP_PERIOD_TEXT[period] || period || ''
}

/** 复诊状态文案 */
export function followupStatusText(status, backendLabel) {
  if (backendLabel) return backendLabel
  return FOLLOWUP_STATUS_TEXT[status] || status || ''
}

/** DONE / CANCELLED 是终态：既不能改内容也不能改回 PENDING（13006） */
export function isFollowupFinal(status) {
  return status === 'DONE' || status === 'CANCELLED'
}

/* ---------------- 结构归一 ---------------- */

/**
 * 把后端清单归一成稳定结构：三类条目恒为数组。
 *
 * 为什么需要：模板里到处 `checklist.reports?.length`，一旦某个字段缺失就是
 * 「Cannot read properties of undefined」整块白屏。归一后视图侧只写 `.length`。
 *
 * @param {object|null|undefined} raw
 * @returns {object|null} 未创建时返回 null
 */
export function normalizeChecklist(raw) {
  if (raw == null) return null
  return {
    ...raw,
    reports: Array.isArray(raw.reports) ? raw.reports : [],
    advices: Array.isArray(raw.advices) ? raw.advices : [],
    followups: Array.isArray(raw.followups) ? raw.followups : []
  }
}

/**
 * 清单是否「什么都没记」。
 *
 * 注意与「清单未创建」区分：未创建是 `null`，这里是清单在但三类条目与备注全空，
 * 界面要给出「去记录」的引导而不是「暂无数据」。
 *
 * @param {object|null} checklist 已 normalizeChecklist 的结果
 * @returns {boolean}
 */
export function isChecklistBlank(checklist) {
  if (!checklist) return true
  return (
    checklist.reports.length === 0 &&
    checklist.advices.length === 0 &&
    checklist.followups.length === 0 &&
    !String(checklist.remark || '').trim()
  )
}

/**
 * 三类条目计数（列表与时间线展示用，数字全部来自后端下发的数组长度，
 * 前端不自己统计别的口径）。
 *
 * @param {object|null} checklist
 * @returns {{reports: number, advices: number, followups: number}}
 */
export function checklistCounts(checklist) {
  return {
    reports: checklist?.reports?.length || 0,
    advices: checklist?.advices?.length || 0,
    followups: checklist?.followups?.length || 0
  }
}

/**
 * 清单里的用药要点 → 转入用药计划弹窗的预填行。
 *
 * 与后端 `loadChecklistHints` 同口径：只取 adviceType = MEDICATION 且有药名的条目，
 * 无药名的用药要点不进线索（没有可预填的东西）。
 *
 * ⚠️ 只带药名 / 频次 / 时间点，**不带 content** —— 正文可能含剂量，
 * 而草稿链路的既有契约是「响应不含 dosage」。
 *
 * @param {object|null} checklist
 * @returns {Array<{adviceId: number|null, drugName: string, frequency: string, timePoints: string}>}
 */
export function medicationHintsFromChecklist(checklist) {
  const advices = checklist?.advices || []
  return advices
    .filter((a) => a.adviceType === 'MEDICATION' && String(a.medicineName || '').trim())
    .map((a) => ({
      adviceId: a.id ?? null,
      drugName: String(a.medicineName || '').trim(),
      frequency: String(a.frequency || '').trim(),
      timePoints: String(a.timePoints || '').trim()
    }))
}

/* ---------------- 入参预校验（返回错误文案或 null） ---------------- */

/**
 * 通用：必填 + 长度。
 * @param {string} value
 * @param {string} label 字段中文名
 * @param {number} max
 * @param {boolean} required
 * @returns {string|null}
 */
function checkText(value, label, max, required) {
  const text = String(value ?? '').trim()
  if (required && !text) return '请填写' + label
  if (text.length > max) return label + '最多 ' + max + ' 字'
  return null
}

/**
 * 检查报告表单预校验。
 * @param {{itemName?: string, resultText?: string, referenceRange?: string,
 *   hospital?: string, department?: string}} form
 * @returns {string|null} 错误文案；通过返回 null
 */
export function validateReportForm(form) {
  const L = AFTERCARE_LIMITS
  return (
    checkText(form?.itemName, '检查项目名', L.itemName, true) ||
    checkText(form?.resultText, '结果摘要', L.resultText, false) ||
    checkText(form?.referenceRange, '参考范围', L.referenceRange, false) ||
    checkText(form?.hospital, '医院', L.hospital, false) ||
    checkText(form?.department, '科室', L.department, false) ||
    null
  )
}

/**
 * 医嘱要点表单预校验。
 * @param {{adviceType?: string, medicineName?: string, frequency?: string,
 *   timePoints?: string, content?: string}} form
 * @returns {string|null}
 */
export function validateAdviceForm(form) {
  const L = AFTERCARE_LIMITS
  if (!ADVICE_TYPE_TEXT[form?.adviceType]) return '请选择要点类型'
  return (
    checkText(form?.medicineName, '药品名', L.medicineName, false) ||
    checkText(form?.frequency, '频次', L.frequency, false) ||
    checkText(form?.timePoints, '时间点', L.timePoints, false) ||
    checkText(form?.content, '要点正文', L.content, true) ||
    null
  )
}

/**
 * 复诊表单预校验。
 *
 * 日期不得早于今天（后端 13005）。前端用同一个「今天」口径先拦一道，
 * 避免家属选完点保存才被拒。
 *
 * @param {{followupDate?: string, period?: string, hospital?: string,
 *   department?: string, remark?: string}} form
 * @param {string} [today] yyyy-MM-dd，默认取本机今天
 * @returns {string|null}
 */
export function validateFollowupForm(form, today = todayDateString()) {
  const L = AFTERCARE_LIMITS
  const date = String(form?.followupDate || '').trim()
  if (!date) return '请选择复诊日期'
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) return '复诊日期格式应为 yyyy-MM-dd'
  if (date < today) return '复诊日期不能早于今天'
  if (form?.period && !FOLLOWUP_PERIOD_TEXT[form.period]) return '请选择复诊时段'
  return (
    checkText(form?.hospital, '医院', L.hospital, false) ||
    checkText(form?.department, '科室', L.department, false) ||
    checkText(form?.remark, '备注', L.followupRemark, false) ||
    null
  )
}

/**
 * 清单备注预校验。
 * @param {string} remark
 * @returns {string|null}
 */
export function validateRemark(remark) {
  return checkText(remark, '备注', AFTERCARE_LIMITS.remark, false)
}

/**
 * 附件预校验（超限不发起请求，docs/design/design.md §2.6）。
 *
 * 只校验 MIME 与大小 —— 真实类型由服务端按文件头判定，前端不做第二套判断。
 *
 * @param {File} file
 * @param {number} [existingCount] 该条目已有附件数
 * @returns {string|null}
 */
export function validateAttachmentFile(file, existingCount = 0) {
  if (!file) return '请选择文件'
  if (existingCount >= AFTERCARE_LIMITS.attachmentMax) {
    return '每条报告最多 ' + AFTERCARE_LIMITS.attachmentMax + ' 个附件'
  }
  if (!ATTACHMENT_MIME_TYPES.includes(file.type)) {
    return '仅支持 jpg / png / webp / pdf'
  }
  if (file.size > AFTERCARE_LIMITS.attachmentBytes) {
    return '单个附件不超过 10MB'
  }
  return null
}

/* ---------------- 日期 ---------------- */

/**
 * 本机今天，yyyy-MM-dd。
 *
 * 刻意不走 toISOString：那会按 UTC 取日期，东八区凌晨 0–8 点会退回昨天，
 * 导致「复诊日期不能早于今天」把今天误判成过去。
 *
 * @param {Date} [now]
 * @returns {string}
 */
export function todayDateString(now = new Date()) {
  const d = now instanceof Date && !Number.isNaN(now.getTime()) ? now : new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate())
}

/* ---------------- 医嘱要点 → 用药草稿预填的解析 ---------------- */

/** 中文数字 → 1–4（只覆盖每日次数可能用到的四个） */
const CN_COUNT = { 一: 1, 二: 2, 两: 2, 三: 3, 四: 4 }

/**
 * 把医嘱要点里的频次文本解析成 1–4 的每日次数。
 *
 * ⚠️ 只认「每日 N 次 / 每天 N 次 / 一日 N 次」这类**明确写法**；
 * 「早晚各一次」「遵医嘱」这类认不出的一律返回 null，由调用方回落到 1 次，
 * 由家属自己改 —— 这里是在解析家属自己录的文字，不是在推断用药方案。
 *
 * @param {string} [text]
 * @returns {number|null}
 */
export function parseFrequencyCount(text) {
  const value = String(text ?? '').trim()
  if (!value) return null
  const matched = value.match(
    /^(?:每(?:日|天)|一(?:日|天))[^\d一二两三四]*([1-4一二两三四])[^\d]*次/
  )
  if (!matched) return null
  const count = CN_COUNT[matched[1]] ?? Number(matched[1])
  return Number.isInteger(count) && count >= 1 && count <= 4 ? count : null
}

/**
 * 取医嘱要点时间点里的第一个 HH:mm；认不出返回 null。
 *
 * @param {string} [text] 形如 "08:00,20:00"
 * @returns {string|null}
 */
export function parseFirstTimePoint(text) {
  const value = String(text ?? '').trim()
  if (!value) return null
  // matched[0] 是整段 HH:mm；matched[1] 只是小时那一组 —— 用 [1] 会把 '08:00' 截成 '08'
  const matched = value.match(/([01]\d|2[0-3]):[0-5]\d/)
  return matched ? matched[0] : null
}
