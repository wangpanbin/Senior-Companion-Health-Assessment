/** 一次性诊断：百度地图瓦片第几秒上屏。只截地图区域，不改任何文件。 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync } from 'node:fs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const exec = promisify(execFile)
const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = resolve(__dirname, '../..')
const BASE = 'http://127.0.0.1:5141'
const API = 'http://127.0.0.1:8080'
const OUT = resolve(ROOT, 'walkthrough-video/capture/diag')
mkdirSync(OUT, { recursive: true })

const { chromium } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/node_modules/@playwright/test/index.mjs')).href
)
const { PASSWORD } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/e2e/helpers/accounts.js')).href
)

const cap = await (await fetch(`${API}/api/auth/captcha`)).json()
const key = cap.data.captchaKey
const { stdout } = await exec('D:/develop/Redis-8.8.0/redis-cli.exe', ['GET', `captcha:${key}`], { windowsHide: true })
const code = String(stdout).trim().replace(/^"|"$/g, '')
const res = await (await fetch(`${API}/api/auth/login`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ username: 'fam001', password: PASSWORD, captchaKey: key, captchaCode: code })
})).json()

const browser = await chromium.launch({ channel: 'chrome' })
const ctx = await browser.newContext({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 1 })
const page = await ctx.newPage()
const tiles = []
page.on('response', r => {
  const u = r.url()
  if (/baidu|bdimg|bdstatic/.test(u) && r.request().resourceType() === 'image') {
    tiles.push({ t: Date.now(), status: r.status(), host: new URL(u).host, path: new URL(u).pathname.slice(0, 40) })
  }
})
await page.addInitScript(([t, u, r]) => {
  localStorage.setItem('nianglin_access_token', t)
  localStorage.setItem('nianglin_user_info', u)
  localStorage.setItem('nianglin_refresh_token', r)
}, [res.data.accessToken, JSON.stringify(res.data.userInfo), res.data.refreshToken || ''])

const t0 = Date.now()
await page.goto(BASE + '/family/order/9010114', { waitUntil: 'load' })
const marks = [4000, 8000, 12000, 18000]
for (const m of marks) {
  const wait = m - (Date.now() - t0)
  if (wait > 0) await page.waitForTimeout(wait)
  await page.screenshot({ path: resolve(OUT, `map-${m}.png`), clip: { x: 1020, y: 420, width: 540, height: 240 } })
  const n = await page.evaluate(() => [...document.querySelectorAll('canvas')].map(c => `${c.width}x${c.height}`).join(','))
  console.log(`t=${m}ms canvases=${n} tileResponses=${tiles.length}`)
}
console.log('tile hosts:', JSON.stringify([...new Set(tiles.map(t => t.host))]))
console.log('sample:', JSON.stringify(tiles.slice(0, 3)))
await browser.close()
