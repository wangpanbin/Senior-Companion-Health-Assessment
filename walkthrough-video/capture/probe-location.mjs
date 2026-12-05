/**
 * 探针：打印主线订单的位置快照（staleSeconds / distanceMeters / sharingEnabled）。
 * 跑法（仓库根）：node walkthrough-video/capture/probe-location.mjs [account]
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { readFileSync } from 'node:fs'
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

const orderId = JSON.parse(readFileSync(resolve(__dirname, 'state.json'), 'utf8')).orderId
const account = process.argv[2] || 'fam001'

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
if (body?.code !== 200) throw new Error('登录失败：' + JSON.stringify(body))

const loc = await (
  await fetch(`${API}/api/execution/${orderId}/location`, {
    headers: { Authorization: `Bearer ${body.data.accessToken}` }
  })
).json()
console.log(account, 'location =', JSON.stringify(loc))
