/**
 * v3 演示长片 · 真实界面采集（第一批：风格帧所需）
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-v3.mjs
 * 前置：后端 8080 + 前端 5141 已起；Redis 可读（验证码旁路）。
 * 产出：walkthrough-video/assets/shots/<name>.png（桌面 1920×1080@2x / 手机 375×812@2x）
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync } from 'node:fs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const exec = promisify(execFile)
const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = resolve(__dirname, '../..')
const BASE = process.env.BASE_URL || 'http://127.0.0.1:5141'
const API_ORIGIN = process.env.NIANGLIN_API_ORIGIN || 'http://127.0.0.1:8080'
const REDIS_CLI = process.env.REDIS_CLI || 'D:/develop/Redis-8.8.0/redis-cli.exe'
const OUT = resolve(ROOT, 'walkthrough-video/assets/shots')

const { chromium } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/node_modules/@playwright/test/index.mjs')).href
)
const { PASSWORD } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/e2e/helpers/accounts.js')).href
)

async function apiLogin(account) {
  const capRes = await fetch(`${API_ORIGIN}/api/auth/captcha`)
  const cap = await capRes.json()
  const key = cap?.data?.captchaKey
  if (!key) throw new Error(`取验证码失败：${JSON.stringify(cap)}`)
  const { stdout } = await exec(REDIS_CLI, ['GET', `captcha:${key}`], { windowsHide: true })
  const code = String(stdout || '').trim().replace(/^"|"$/g, '')
  const res = await fetch(`${API_ORIGIN}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: account, password: PASSWORD, captchaKey: key, captchaCode: code })
  })
  const body = await res.json()
  if (body?.code !== 200) throw new Error(`登录失败 ${account}：${JSON.stringify(body)}`)
  return { token: body.data.accessToken, refreshToken: body.data.refreshToken, userInfo: body.data.userInfo }
}

const DESKTOP = { viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 2 }
// 打卡页要读定位：不授权会顶一条「无法获取定位」提示条，整条画面不能用。
//
// ⚠️ 坐标不能等于医院坐标（110.294 / 20.018）：NlMapPanel 的 renderOverlays() 在只有 1 个点时走
//    centerAndZoom(p, 16)，有 2 个点时走 setViewport(points)。两点重合时 setViewport 算不出视口，
//    地图会退化到极近缩放，画面只剩一片蓝色水面 —— 家属端订单详情页就会截到一张没有道路的图。
//    这里取医院东北约 550 米处：既在 2000 米打卡范围内，又让 setViewport 得到正常缩放。
const GEO = { latitude: 20.0205, longitude: 110.2985 }
const MOBILE = {
  viewport: { width: 375, height: 812 },
  deviceScaleFactor: 2,
  isMobile: true,
  hasTouch: true,
  permissions: ['geolocation'],
  geolocation: GEO
}

const SHOTS = [
  { name: 'landing', path: '/landing/index.html', account: null, ctx: DESKTOP },
  { name: 'login', path: '/login', account: null, ctx: DESKTOP },
  // 默认选中的是列表第一位（吴*哲 20 岁）；主线要跟的是张*海（elder 401，88 岁），采集前先切过去。
  { name: 'family-home', path: '/family/home', account: 'fam001', ctx: DESKTOP, pickElder: '张' },
  // 百度地图瓦片要单独等：2.6 秒的固定等待不够，没加载完会截到一张只有蓝色底、没有道路的图。
  { name: 'order-detail', path: '/family/order/9010114', account: 'fam001', ctx: DESKTOP, mapTiles: true },
  { name: 'execute-mobile', path: '/companion/execute/9010114', account: 'comp001', ctx: MOBILE },
  { name: 'elder-home-mobile', path: '/elder/home', account: 'elder001', ctx: MOBILE }
]

mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome' })

for (const shot of SHOTS) {
  const context = await browser.newContext(shot.ctx)
  const page = await context.newPage()
  if (shot.account) {
    const { token, userInfo, refreshToken } = await apiLogin(shot.account)
    await page.addInitScript(
      ([t, u, r]) => {
        localStorage.setItem('nianglin_access_token', t)
        localStorage.setItem('nianglin_user_info', u)
        localStorage.setItem('nianglin_refresh_token', r)
      },
      [token, JSON.stringify(userInfo), refreshToken || '']
    )
  } else {
    await page.addInitScript(() => localStorage.clear())
  }
  await page.goto(BASE + shot.path, { waitUntil: 'load' })
  await page.waitForTimeout(2600)
  if (shot.pickElder) {
    await page.locator('.desktop-elders__item', { hasText: shot.pickElder }).first().click()
    await page.waitForTimeout(1800)
  }
  if (shot.mapTiles) {
    // 瓦片不是 <img>：百度把整张地图画进一个 canvas（实测 492×220），页面里只有 logo 一张 img。
    // 所以只能等 canvas 出现并有尺寸，再给瓦片留几秒上屏时间 —— 用 img 选择器会白等到超时。
    await page
      .waitForFunction(() => [...document.querySelectorAll('canvas')].some(c => c.width > 100 && c.height > 100), null, { timeout: 15000 })
      .catch(() => console.warn('  ! 地图 canvas 未出现：', shot.name))
    await page.waitForTimeout(3500)
  }
  // 全局拦截器会把 4004 这类业务答复也弹成 toast（见 suggest_task 卡片）。上报每 30 秒一次，
  // 等提示自己消失再拍，画面顶部才不会留一条红条。
  await page
    .waitForFunction(() => !document.querySelector('.el-message'), null, { timeout: 15000 })
    .catch(() => console.warn('  ! 仍有 toast 未消失：', shot.name))
  await page.waitForTimeout(400)
  await page.screenshot({ path: resolve(OUT, `${shot.name}.png`) })
  console.log('✓', shot.name)
  await context.close()
}

await browser.close()
