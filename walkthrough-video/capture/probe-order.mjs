/**
 * 下单前置探查：SKU 列表、就诊人、日期星期表、fam001 现有订单。
 * 跑法（仓库根）：node walkthrough-video/capture/probe-order.mjs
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

async function login(account) {
  const cap = await (await fetch(`${API}/api/auth/captcha`)).json()
  const key = cap?.data?.captchaKey
  const { stdout } = await exec(REDIS_CLI, ['GET', `captcha:${key}`], { windowsHide: true })
  const code = String(stdout || '').trim().replace(/^"|"$/g, '')
  const res = await fetch(`${API}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: account, password: PASSWORD, captchaKey: key, captchaCode: code })
  })
  const body = await res.json()
  if (body?.code !== 200) throw new Error(`登录失败 ${account}：${JSON.stringify(body)}`)
  return body.data.accessToken
}

const token = await login('fam001')
const H = { Authorization: `Bearer ${token}` }
const get = async (p) => (await fetch(`${API}${p}`, { headers: H })).json()

console.log('--- SKU ---')
const skus = await get('/api/order/skus?onlyEnabled=true')
console.log(JSON.stringify(skus?.data ?? skus, null, 1))

console.log('--- ELDER ---')
const elders = await get('/api/user/elder?page=1&size=100')
console.log(JSON.stringify(elders?.data ?? elders, null, 1))

console.log('--- DATES ---')
const now = new Date()
console.log('now', now.toString())
for (let i = 0; i < 7; i++) {
  const d = new Date(now.getTime() + i * 86400000)
  const iso = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
  console.log(i, iso, '周' + '日一二三四五六'[d.getDay()])
}

console.log('--- FAMILY ORDERS ---')
const orders = await get('/api/order?page=1&size=20')
const recs = orders?.data?.records ?? orders?.data ?? []
for (const o of recs) {
  console.log(o.id ?? o.orderNo, o.status, o.visitTime, o.serviceName ?? o.skuName ?? '', o.elderName ?? '')
}
