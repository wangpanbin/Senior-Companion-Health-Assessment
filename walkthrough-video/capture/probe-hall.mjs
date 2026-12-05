/**
 * 探查：comp001 在接单大厅能否看到主线订单 9010196。
 * 跑法（仓库根）：node walkthrough-video/capture/probe-hall.mjs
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

for (const acc of ['comp001', 'comp025']) {
  const token = await login(acc)
  const H = { Authorization: `Bearer ${token}` }
  const get = async (p) => (await fetch(`${API}${p}`, { headers: H })).json()
  console.log('===', acc, '===')
  const app = await get('/api/user/companion/application')
  console.log('application:', JSON.stringify(app?.data ?? app).slice(0, 400))
  const hall = await get('/api/order/hall?page=1&size=20')
  const recs = hall?.data?.records ?? hall?.data ?? []
  console.log('hall count:', Array.isArray(recs) ? recs.length : JSON.stringify(hall).slice(0, 300))
  for (const o of Array.isArray(recs) ? recs : []) {
    console.log('  ', o.id ?? o.orderId, o.status, o.visitTime, o.hospitalName ?? '', o.department ?? '', o.fee ?? o.finalFee ?? '')
  }
}
