/**
 * 探查后台各页数据是否够拍：操作日志、运营参数、履约风险、结算、投诉、评价巡查。
 * 跑法（仓库根）：node walkthrough-video/capture/probe-admin.mjs
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const exec = promisify(execFile)
const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = resolve(__dirname, '../..')
const API = process.env.NIANGLIN_API_ORIGIN || 'http://127.0.0.1:8080'
const REDIS_CLI = process.env.REDIS_CLI || 'D:/develop/Redis-8.8.0/redis-cli.exe'
const { PASSWORD } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/e2e/helpers/accounts.js')).href
)

const cap = await (await fetch(`${API}/api/auth/captcha`)).json()
const key = cap?.data?.captchaKey
const { stdout } = await exec(REDIS_CLI, ['GET', `captcha:${key}`], { windowsHide: true })
const code = String(stdout || '').trim().replace(/^"|"$/g, '')
const res = await fetch(`${API}/api/auth/login`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ username: 'admin', password: PASSWORD, captchaKey: key, captchaCode: code })
})
const body = await res.json()
const token = body.data.accessToken
const H = { Authorization: `Bearer ${token}` }
const get = async (p) => (await fetch(`${API}${p}`, { headers: H })).json()

const show = (label, p, pick) => {
  return get(p).then((r) => {
    const d = r?.data ?? r
    console.log('===', label, '===')
    console.log(JSON.stringify(pick ? pick(d) : d, null, 1).slice(0, 1600))
  })
}

await show('oper-log', '/api/admin/oper-log?page=1&size=5', (d) => ({
  total: d?.total,
  rows: (d?.records ?? []).map((r) => [r.operTime, r.operatorName, r.operTypeLabel, r.targetDesc])
}))
await show('operation-param', '/api/admin/operation-param', (d) => d)
await show('fulfillment-summary', '/api/admin/fulfillment/summary', (d) => d)
await show('fulfillment-risk-list', '/api/admin/fulfillment/risk-list?page=1&size=5', (d) => ({
  total: d?.total,
  rows: (d?.records ?? []).map((r) => [r.orderId ?? r.id, r.orderNo, r.fulfillmentRiskLabel, r.urgeCount, r.status])
}))
await show('settlement', '/api/admin/settlement?page=1&size=8', (d) => ({
  total: d?.total,
  rows: (d?.records ?? []).map((r) => [r.orderId ?? r.id, r.orderNo, r.paymentStatus, r.settleAmount ?? r.amount, r.orderStatus])
}))
await show('complaint', '/api/admin/complaint?page=1&size=5', (d) => ({
  total: d?.total,
  rows: (d?.records ?? []).map((r) => [r.id, r.orderNo, r.typeLabel ?? r.type, r.status])
}))
await show('review-audit', '/api/admin/review?page=1&size=5', (d) => ({
  total: d?.total,
  rows: (d?.records ?? []).map((r) => [r.id, r.orderNo, r.score, r.isValid])
}))
await show('companion-audit PENDING', '/api/admin/companion/audit?page=1&size=5&auditStatus=PENDING', (d) => ({
  total: d?.total,
  rows: (d?.records ?? []).map((r) => [r.id, r.username, r.realName, r.auditStatus])
}))
await show('admin chat orders', '/api/admin/chat/orders?page=1&size=5', (d) => ({
  total: d?.total,
  rows: (d?.records ?? []).map((r) => [r.orderId, r.orderNo, r.messageCount])
}))
