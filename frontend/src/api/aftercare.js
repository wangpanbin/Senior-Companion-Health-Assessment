import request from '@/utils/request'

/**
 * 诊后清单接口
 * 对应文档：docs/api/16-aftercare.md
 * 负责模块：诊后清单结构化留存（检查报告 / 医嘱要点 / 复诊时间）
 *
 * ⚠️ 合规红线（AGENTS.md §0.1）：清单内容全部由家属 / 陪诊员人工录入，
 *    平台不产生任何诊断或用药建议；展示面必须带免责标注。
 *
 * ⚠️ 权限：ADMIN 一律 403（含读）；ELDER 只读（写请求由 ElderReadOnlyInterceptor 兜底 403）；
 *    无关方返回业务码 13004（HTTP 200）。订单状态门禁：PENDING / ACCEPTED 不可写（13002）。
 */

/* ---------------- 清单容器 ---------------- */

/**
 * 读取清单。
 *
 * 清单尚未创建时后端返回 data 为空（non_null 省略该字段），此时得到 undefined。
 * 判空统一用 `res == null`，不要写 `!res.id` —— 那会把「存在但字段缺失」误判成未创建。
 *
 * @param {number|string} orderId
 * @returns {Promise<object|undefined>}
 */
export function getAftercare(orderId) {
  return request({ url: '/aftercare/order/' + orderId, method: 'get' })
}

/** 创建清单（幂等：已存在则返回现有清单，不产生第二行） */
export function createAftercare(orderId) {
  return request({ url: '/aftercare/order/' + orderId, method: 'post' })
}

/** 更新清单备注，请求体 { remark } */
export function updateAftercareRemark(orderId, data) {
  return request({ url: '/aftercare/order/' + orderId, method: 'put', data })
}

/* ---------------- 检查报告 ---------------- */

/** 新增检查报告条目；附件不在本接口上传，走 uploadReportAttachment */
export function createReport(orderId, data) {
  return request({ url: '/aftercare/order/' + orderId + '/report', method: 'post', data })
}

export function updateReport(id, data) {
  return request({ url: '/aftercare/report/' + id, method: 'put', data })
}

export function deleteReport(id) {
  return request({ url: '/aftercare/report/' + id, method: 'delete' })
}

/**
 * 上传报告附件（专属端点，**不走** /file/upload）。
 *
 * 与 uploadFile / uploadExecutionPhoto 保持完全一致的 multipart 构造方式：
 * 自己 new FormData 并 append 'file'，显式声明 multipart 头。
 *
 * @param {number|string} id 报告条目 ID
 * @param {File} file
 * @returns {Promise<{fileId: string, url: string, size: number}>}
 */
export function uploadReportAttachment(id, file) {
  const formData = new FormData()
  formData.append('file', file)
  return request({
    url: '/aftercare/report/' + id + '/attachment',
    method: 'post',
    data: formData,
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/**
 * 受控读取报告附件。
 *
 * `/uploads/**` 直连对 AFTERCARE_REPORT 已被 UploadAccessGuardFilter 拦成 403，
 * 必须经本端点取字节再转 blob URL —— 否则「ADMIN 不可见」形同虚设。
 *
 * @param {number|string} id 报告条目 ID
 * @param {string} fileId
 * @returns {Promise<string>} blob URL（调用方负责在适当时机 URL.revokeObjectURL）
 */
export function fetchReportAttachmentUrl(id, fileId) {
  return request({
    url: '/aftercare/report/' + id + '/attachment/' + fileId,
    method: 'get',
    responseType: 'blob'
  }).then((blob) => URL.createObjectURL(blob))
}

/* ---------------- 医嘱要点 ---------------- */

export function createAdvice(orderId, data) {
  return request({ url: '/aftercare/order/' + orderId + '/advice', method: 'post', data })
}

export function updateAdvice(id, data) {
  return request({ url: '/aftercare/advice/' + id, method: 'put', data })
}

export function deleteAdvice(id) {
  return request({ url: '/aftercare/advice/' + id, method: 'delete' })
}

/* ---------------- 复诊 ---------------- */

export function createFollowup(orderId, data) {
  return request({ url: '/aftercare/order/' + orderId + '/followup', method: 'post', data })
}

export function updateFollowup(id, data) {
  return request({ url: '/aftercare/followup/' + id, method: 'put', data })
}

export function deleteFollowup(id) {
  return request({ url: '/aftercare/followup/' + id, method: 'delete' })
}

/**
 * 标记复诊状态：{ status: 'DONE' | 'CANCELLED' }。
 * DONE / CANCELLED 是终态，终态条目既不能改内容也不能改回 PENDING（13006）。
 */
export function updateFollowupStatus(id, data) {
  return request({ url: '/aftercare/followup/' + id + '/status', method: 'put', data })
}
