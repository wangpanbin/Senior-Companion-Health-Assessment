/**
 * 第 3–4 章采集：陪诊员大厅 → 接单 → 六步打卡（含跳过取药）→ 完成服务。
 * 同时开一个家属端桌面 context，每打一卡拍一张，拿到「实时推送」的真实证据。
 *
 * ⚠️ 接单后 60 分钟内必须打「出发」卡，否则订单被自动取消 —— 本脚本接单后立刻打卡。
 *
 * L25「重复打卡」怎么拿：开第二个陪诊员页面，并让它连不上进度推送（WebSocket 构造失败，
 * 页面会显示真实的「实时推送未连接」降级态）。它的按钮停在「打卡 · 出发」，主页面打完
 * 出发后再点它 → 后端返回真实的 4002。界面上没有「重复提交」入口，这是唯一能拍到真实
 * 4002 的路径，brief.md 里已注明。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch03-04.mjs
 * 产出：walkthrough-video/assets/shots/ch3-*.png / ch4-*.png / ch4fam-*.png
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
if (!orderId) throw new Error('state.json 里没有 orderId，先跑 capture-ch01-02.mjs')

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

async function authed(page, account) {
  const { token, userInfo, refreshToken } = await apiLogin(account)
  await page.addInitScript(
    ([t, u, r]) => {
      localStorage.setItem('nianglin_access_token', t)
      localStorage.setItem('nianglin_user_info', u)
      localStorage.setItem('nianglin_refresh_token', r)
    },
    [token, JSON.stringify(userInfo), refreshToken || '']
  )
}

mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome' })

async function noToast(page) {
  await page
    .waitForFunction(() => !document.querySelector('.el-message'), null, { timeout: 15000 })
    .catch(() => console.warn('  ! toast 未消失'))
  await page.waitForTimeout(250)
}
async function shot(page, name) {
  await page.screenshot({ path: resolve(OUT, `${name}.png`) })
  console.log('✓', name)
}

const DESKTOP = { viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 2 }
const NEAR = { latitude: 20.0205, longitude: 110.2985 }
const FAR = { latitude: 20.0400, longitude: 110.3200 }
const MOBILE = {
  viewport: { width: 375, height: 812 },
  deviceScaleFactor: 2,
  isMobile: true,
  hasTouch: true,
  permissions: ['geolocation'],
  geolocation: NEAR
}

/* ================= 第 3 章 ================= */

/* 3-1 comp025：资质被驳回 → 大厅一张单也接不到 */
{
  const ctx = await browser.newContext(DESKTOP)
  const page = await ctx.newPage()
  await authed(page, 'comp025')
  await page.goto(BASE + '/companion/hall', { waitUntil: 'load' })
  await page.waitForTimeout(2600)
  await noToast(page)
  await shot(page, 'ch3-hall-rejected')
  await ctx.close()
}

/* 3-2 comp025：资质入驻页（手机专用） */
{
  const ctx = await browser.newContext(MOBILE)
  const page = await ctx.newPage()
  await authed(page, 'comp025')
  await page.goto(BASE + '/companion/entry', { waitUntil: 'load' })
  await page.waitForTimeout(2600)
  await noToast(page)
  await shot(page, 'ch3-entry-rejected')
  await ctx.close()
}

/* 3-3 comp001：大厅里有我们这一单 */
const compCtx = await browser.newContext(MOBILE)
const comp = await compCtx.newPage()
await authed(comp, 'comp001')
{
  const deskCtx = await browser.newContext(DESKTOP)
  const desk = await deskCtx.newPage()
  await authed(desk, 'comp001')
  await desk.goto(BASE + '/companion/hall', { waitUntil: 'load' })
  await desk.waitForTimeout(2600)
  await noToast(desk)
  await shot(desk, 'ch3-hall-list')

  await desk.locator('.sort__btn', { hasText: '距离最近' }).first().click()
  await desk.waitForTimeout(1800)
  await noToast(desk)
  await shot(desk, 'ch3-hall-sort-distance')
  await desk.locator('.sort__btn', { hasText: '推荐' }).first().click()
  await desk.waitForTimeout(1500)

  // 3-4 接单：桌面端抢单按钮在 .desktop-orders__ops 里，按行定位
  const row = desk.locator('.desktop-orders__row', { hasText: '心血管内科' }).first()
  await row.locator('.desktop-orders__ops button', { hasText: '抢单' }).click()
  await desk.waitForTimeout(800)
  await shot(desk, 'ch3-accepted')
  await desk.waitForURL(/\/companion\/execute\//, { timeout: 15000 }).catch(() => {})
  await deskCtx.close()
}

/* ================= 第 4 章：手机打卡 ================= */
await comp.goto(BASE + `/companion/execute/${orderId}`, { waitUntil: 'load' })
await comp.waitForTimeout(3000)
await noToast(comp)
await shot(comp, 'ch4-execute-accepted')

/* 家属端桌面 context：每打一卡拍一张 */
const famCtx = await browser.newContext(DESKTOP)
const fam = await famCtx.newPage()
await authed(fam, 'fam001')
await fam.goto(BASE + `/family/order/${orderId}`, { waitUntil: 'load' })
await fam.waitForTimeout(3000)
await noToast(fam)
await shot(fam, 'ch4fam-0-accepted')

async function famShot(name) {
  await fam.waitForTimeout(2200)
  await noToast(fam)
  await shot(fam, name)
}

/* 开始服务 */
await comp.locator('.act-btn', { hasText: '开始服务' }).click()
await comp.waitForTimeout(900)
await shot(comp, 'ch4-started')
await noToast(comp)

/* L26：离服务地点超过两公里 → 打卡无效 */
await compCtx.setGeolocation(FAR)
await comp.locator('button', { hasText: '刷新定位' }).first().click()
await comp.waitForTimeout(1800)
await comp.locator('.check-btn').first().click()
await comp.waitForTimeout(800)
await shot(comp, 'ch4-guard-distance')
await compCtx.setGeolocation(NEAR)
await comp.locator('button', { hasText: '刷新定位' }).first().click()
await comp.waitForTimeout(1800)
await noToast(comp)

/* 过期页面：连不上进度推送，按钮会一直停在「打卡 · 出发」 */
const staleCtx = await browser.newContext(MOBILE)
const stale = await staleCtx.newPage()
await authed(stale, 'comp001')
await stale.addInitScript(() => {
  window.WebSocket = class {
    constructor() {
      throw new Error('push channel unavailable')
    }
  }
})
await stale.goto(BASE + `/companion/execute/${orderId}`, { waitUntil: 'load' })
await stale.waitForTimeout(3000)
await noToast(stale)
console.log('  过期页面按钮：', (await stale.locator('.check-btn').first().innerText()).replace(/\s+/g, ' '))

async function checkin(label) {
  const btn = comp.locator('.check-btn').first()
  const text = (await btn.innerText()).replace(/\s+/g, ' ').trim()
  const hasSkip = (await comp.locator('.skip-btn').count()) > 0
  await btn.click()
  await comp.waitForTimeout(1200)
  console.log(`  打卡 ${label}：按钮「${text}」 跳过入口=${hasSkip ? '有' : '无'}`)
  await noToast(comp)
  await shot(comp, label)
  await famShot(`ch4fam-${label}`)
}

/* L24 顺序不能倒也不能跳：先拍「当前节点」提示 */
await shot(comp, 'ch4-node-hint')

await checkin('ch4-node1-depart')

/* L25：过期页面再打一次「出发」→ 后端 4002 */
await stale.locator('.check-btn').first().click()
await stale.waitForTimeout(900)
await shot(stale, 'ch4-guard-duplicate')
await staleCtx.close()

await checkin('ch4-node2-arrive')
await checkin('ch4-node3-consult')

/* L27：必填节点没打齐就点完成服务 → 3012 */
await comp.locator('.act-btn', { hasText: '完成服务' }).click()
await comp.waitForTimeout(900)
await shot(comp, 'ch4-guard-required')
await noToast(comp)

/* L28：取药不是必填节点，界面上给「跳过」入口 */
await comp.waitForTimeout(600)
await shot(comp, 'ch4-node4-optional')
await famShot('ch4fam-ch4-node4-optional')
console.log('  跳过按钮文案：', (await comp.locator('.skip-btn').first().innerText()).replace(/\s+/g, ' '))

await comp.locator('.skip-btn').first().click()
await comp.waitForTimeout(1300)
await noToast(comp)
await shot(comp, 'ch4-node5-leave-skipped')
await famShot('ch4fam-ch4-node5-leave-skipped')

await checkin('ch4-node6-finish')

/* L29：完成服务 */
await comp.locator('.act-btn', { hasText: '完成服务' }).click()
await comp.waitForTimeout(1000)
await shot(comp, 'ch4-completed')
await famShot('ch4fam-completed')

await famCtx.close()
await compCtx.close()
await browser.close()
console.log('第 3–4 章采集完成')
