import request from '@/utils/request'

/**
 * 报告资料库接口（V7）。
 * 对应文档：docs/api/18-exam-report.md
 * 负责模块：报告资料库（既往检查报告 / 化验单的归档与出示）
 *
 * ⚠️ 合规红线：本模块**只归档与展示，不做解读**。
 * 接口不返回任何「结论 / 建议 / 异常判定」字段；ocrText 只存原样文字。
 * 页面必须常驻免责声明（详情接口会带回 disclaimer，列表页由 NlComplianceBar 承担）。
 *
 * 与其他模块的两处差异：
 *   1. 上传不在本文件 —— 复用 `api/file.js` 的 uploadFile(file, 'EXAM_REPORT')；
 *   2. 原件读取必须走受控端点 `/exam-report/{id}/file`，
 *      **不能**用 `/uploads/...` 原始地址（后端 UploadAccessGuardFilter 会 403）。
 */

/* ---------------- 归档记录 ---------------- */

/**
 * 建归档记录
 * @param {{elderId:number, fileId:string, title:string, reportType?:string,
 *          hospital?:string, reportDate?:string, remark?:string}} data
 */
export function createExamReport(data) {
  return request({ url: '/exam-report', method: 'post', data })
}

/**
 * 报告列表（不含 ocrText 与 disclaimer）
 * @param {{elderId:number, keyword?:string, reportType?:string, page?:number, size?:number}} params
 */
export function listExamReports(params) {
  return request({ url: '/exam-report', method: 'get', params })
}

/**
 * 报告详情（含 ocrText 与免责声明）
 * @param {number|string} id 归档 ID
 */
export function getExamReport(id) {
  return request({ url: `/exam-report/${id}`, method: 'get' })
}

/**
 * 删除归档记录（逻辑删除，不删物理文件）
 * @param {number|string} id 归档 ID
 */
export function deleteExamReport(id) {
  return request({ url: `/exam-report/${id}`, method: 'delete' })
}

/* ---------------- 受控读取原件 ---------------- */

/**
 * 受控读取报告原件，返回 blob URL。
 *
 * 为什么必须这样取：
 *   后端把报告列为受控类型，`/uploads/...` 直连一律 403；
 *   `/api/exam-report/{id}/file` 要求 Bearer 令牌，而 `<img src>` / `<iframe src>`
 *   带不上自定义请求头 —— 只能先用 axios 取回二进制，再转 objectURL 交给标签渲染。
 *   这与既有 `fetchCertObjectUrl`（资质证件）完全同款。
 *
 * ⚠️ 调用方必须在关闭预览时 `URL.revokeObjectURL(url)`，否则每看一份报告就常驻一份内存。
 *
 * @param {number|string} id 归档 ID
 * @returns {Promise<{url:string, blob:Blob}>} objectURL（负责释放）与原始 blob（用于判断可否内联预览）
 */
export function fetchExamReportObjectUrl(id) {
  return request({
    url: `/exam-report/${id}/file`,
    method: 'get',
    responseType: 'blob'
  }).then((blob) => ({ url: URL.createObjectURL(blob), blob }))
}
