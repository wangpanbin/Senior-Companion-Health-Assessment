/**
 * 第 5 章采集：家属端订单详情（时间线 / 地图 / 过期位置 / 费用明细）。
 *
 * L33「超过三分钟没更新，页面会写明多久没更新」：位置快照存在 Redis（track:latest:{orderId}），
 * TTL 只有 300 秒，而订单完成后陪诊员无法再上报（后端要求 ACCEPTED / IN_SERVICE）——
 * 缓存一过期，家属端就只剩「尚未获取到位置」，等不到过期阈值。
 * 所以脚本用最后一真实轨迹点把缓存补回去，recordTime 按「距今 N 秒」写，
 * 模拟「陪诊员手机锁屏 N 秒」这一真实状态（L32 用 45 秒，L33 用 200 秒）。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch05.mjs
 * 产出：walkthrough-video/assets/shots/ch5-*.png
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync, readFileSync } from 'node:fs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const exec = promisify(execFile)
const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = resolve(__dirname, '../..')
const BASE = process.env.BASE_URL || 'http://127.0.0.1:5141'
const API = process.env.NIANGLIN_API_ORIGIN || 'http://127.0.0.1:8080'
const REDIS_CLI = process.env.REDIS_CLI || 'D:/develop/Redis-8.8.0/redis-cli.exe'
const OUT = resolve(ROOT, 'walkthrough-video/assets/shots')
const STATE = resolve(__dirname, 'state.json')

const { chromium } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/node_modules/@playwright/test/index.mjs')).href
)
const { PASSWORD } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/e2e/helpers/accounts.js')).href
)

const orderId = JSON.parse(readFileSync(STATE, 'utf8')).orderId

async function apiLogin(account) {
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
  return { token: body.data.accessToken, refreshToken: body.data.refreshToken, userInfo: body.data.userInfo }
}

const { token, userInfo, refreshToken } = await apiLogin('fam001')
const H = { Authorization: `Bearer ${token}` }

/* ---------- 位置快照取数（补缓存，理由见文件头） ---------- */
/** 最后一真实轨迹点：海南省人民医院东北约 546 米，与 order_checkin 的打卡坐标一致 */
const LAST_POINT = { lng: '110.298500', lat: '20.020500' }

async function seedLatestPoint(ageSeconds) {
  const t = new Date(Date.now() - ageSeconds * 1000)
  const p = (n) => String(n).padStart(2, '0')
  const recordTime = `${t.getFullYear()}-${p(t.getMonth() + 1)}-${p(t.getDate())}T${p(t.getHours())}:${p(t.getMinutes())}:${p(t.getSeconds())}`
  const value = JSON.stringify({
    longitude: LAST_POINT.lng,
    latitude: LAST_POINT.lat,
    accuracy: null,
    speed: null,
    recordTime
  })
  await exec(REDIS_CLI, ['SET', `track:latest:${orderId}`, value, 'EX', '600'], { windowsHide: true })
  return recordTime
}

const seededAt = await seedLatestPoint(45)
const probe = await (await fetch(`${API}/api/execution/${orderId}/location`, { headers: H })).json()
console.log(`位置缓存已补（recordTime=${seededAt}）→`, JSON.stringify(probe?.data))
if (probe?.data?.staleSeconds == null) {
  throw new Error('位置缓存未生效：检查 track:latest 键与 recordTime 格式')
}

mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome' })
const ctx = await browser.newContext({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 2 })
const page = await ctx.newPage()
await page.addInitScript(
  ([t, u, r]) => {
    localStorage.setItem('nianglin_access_token', t)
    localStorage.setItem('nianglin_user_info', u)
    localStorage.setItem('nianglin_refresh_token', r)
  },
  [token, JSON.stringify(userInfo), refreshToken || '']
)

async function noToast() {
  await page
    .waitForFunction(() => !document.querySelector('.el-message'), null, { timeout: 15000 })
    .catch(() => console.warn('  ! toast 未消失'))
  await page.waitForTimeout(300)
}
async function shot(name) {
  await page.screenshot({ path: resolve(OUT, `${name}.png`) })
  console.log('✓', name)
}
/** 滚到某个元素顶部再拍视口 */
async function shotAt(selector, name, opts = {}) {
  const loc = page.locator(selector).first()
  await loc.waitFor({ state: 'visible', timeout: 15000 })
  // 用 locator 求位置：`:has-text()` 是 Playwright 伪类，document.querySelector 不认
  await loc.evaluate((el) => {
    window.scrollTo({ top: el.getBoundingClientRect().top + window.scrollY - 24, behavior: 'instant' })
  })
  await page.waitForTimeout(opts.wait ?? 900)
  if (opts.mapTiles) {
    await page
      .waitForFunction(
        () => [...document.querySelectorAll('canvas')].some((c) => c.width > 100 && c.height > 100),
        null,
        { timeout: 15000 }
      )
      .catch(() => console.warn('  ! 地图 canvas 未出现'))
    await page.waitForTimeout(3500)
  }
  await noToast()
  await shot(name)
}

await page.goto(BASE + `/family/order/${orderId}`, { waitUntil: 'load' })
await page.waitForTimeout(3200)
await noToast()

/* L30/L35：首屏（实时推送提示 + 订单概览 + 履约条） */
await shot('ch5-family-detail-top')

/* L31：服务进度时间线 */
await shotAt('.nl-timeline', 'ch5-family-timeline')

/* L32：地图只有直线和距离 */
await shotAt('.nl-card:has-text("实时位置")', 'ch5-family-map', { mapTiles: true })

/* L33：位置过期（页面写明多久没更新）——把缓存改成 200 秒前，刷新页面重新取数 */
await seedLatestPoint(200)
await page.reload({ waitUntil: 'load' })
await page.waitForTimeout(3200)
await noToast()
await shotAt('.nl-card:has-text("实时位置")', 'ch5-family-map-stale', { mapTiles: true })

/* L34：费用明细 */
await shotAt('.nl-card:has-text("费用明细")', 'ch5-family-fee')

/* 订单信息（结算方式那一行） */
await shotAt('.info', 'ch5-family-info')

await ctx.close()
await browser.close()
console.log('第 5 章采集完成')
