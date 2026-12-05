/**
 * 第 7 章采集：老人端（L43 只读 / L44 四类内容 / L45 写接口被拒 / L46 老人模式 / L47 桌面端关闭）。
 *
 * ⚠️ 默认连 5142（本仓库 dev server）。
 *
 * L45 的证据不是截图而是真实响应：老人账号直接调写接口，
 * 由 ElderReadOnlyInterceptor 拦成 403，响应原文存到 assets/evidence/elder-write-403.json，
 * 正片右侧注解区直接引用这段原文。
 *
 * L46 老人模式需要实测：脚本会量两种模式下的底部菜单项数、字号、按钮高度，
 * 结论写进日志（老人端 TabBar 是硬编码四项，elderly.scss 只改字号/间距/对比度）。
 * 口播第 46 句已按这个实测结论改稿，不再声称菜单减少。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch07.mjs
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const exec = promisify(execFile)
const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = resolve(__dirname, '../..')
const BASE = process.env.BASE_URL || 'http://127.0.0.1:5142'
const API = process.env.NIANGLIN_API_ORIGIN || 'http://127.0.0.1:8080'
const REDIS_CLI = process.env.REDIS_CLI || 'D:/develop/Redis-8.8.0/redis-cli.exe'
const OUT = resolve(ROOT, 'walkthrough-video/assets/shots')
const EVIDENCE = resolve(ROOT, 'walkthrough-video/assets/evidence')
const STATE = resolve(__dirname, 'state.json')

const { chromium } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/node_modules/@playwright/test/index.mjs')).href
)
const { PASSWORD } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/e2e/helpers/accounts.js')).href
)

const orderId = JSON.parse(readFileSync(STATE, 'utf8')).orderId

async function apiLogin(account) {
  const cap = await (await fetch(API + '/api/auth/captcha')).json()
  const key = cap?.data?.captchaKey
  const { stdout } = await exec(REDIS_CLI, ['GET', 'captcha:' + key], { windowsHide: true })
  const code = String(stdout || '').trim().replace(/^"|"$/g, '')
  const res = await fetch(API + '/api/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: account, password: PASSWORD, captchaKey: key, captchaCode: code })
  })
  const body = await res.json()
  if (body?.code !== 200) throw new Error('登录失败 ' + account + '：' + JSON.stringify(body))
  return { token: body.data.accessToken, userInfo: body.data.userInfo, refreshToken: body.data.refreshToken }
}

mkdirSync(OUT, { recursive: true })
mkdirSync(EVIDENCE, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome' })
const auth = await apiLogin('elder001')
const H = { Authorization: 'Bearer ' + auth.token }
console.log('老人账号 userInfo =', JSON.stringify(auth.userInfo))

/* ---------- L45 证据：老人账号直接调写接口 ---------- */
const profile = await (await fetch(API + '/api/user/profile', { headers: H })).json()
const elderId = profile?.data?.elderId ?? null
const today = await (
  await fetch(API + '/api/medication/task/today?elderId=' + elderId, { headers: H })
).json()
const taskId = today?.data?.[0]?.id ?? null
console.log('elderId =', elderId, '今日任务 taskId =', taskId)

const attempts = []
if (taskId != null) {
  const r = await fetch(API + '/api/medication/task/' + taskId + '/confirm', {
    method: 'POST',
    headers: { ...H, 'Content-Type': 'application/json' },
    body: JSON.stringify({ status: 'TAKEN' })
  })
  attempts.push({
    what: '确认服药',
    request: 'POST /api/medication/task/' + taskId + '/confirm',
    httpStatus: r.status,
    body: await r.json().catch(() => null)
  })
}
{
  const r = await fetch(API + '/api/medication/plan', {
    method: 'POST',
    headers: { ...H, 'Content-Type': 'application/json' },
    body: JSON.stringify({ elderId, medicineName: '测试药品', dosage: '1 片', planTime: '08:00' })
  })
  attempts.push({
    what: '新建用药计划',
    request: 'POST /api/medication/plan',
    httpStatus: r.status,
    body: await r.json().catch(() => null)
  })
}
writeFileSync(
  resolve(EVIDENCE, 'elder-write-403.json'),
  JSON.stringify({ account: 'elder001', userId: auth.userInfo?.id, capturedAt: new Date().toISOString(), attempts }, null, 2)
)
console.log('写接口证据 =', JSON.stringify(attempts))

/* ---------- 页面采集 ---------- */
async function openSession(kind) {
  const opts =
    kind === 'mobile'
      ? { viewport: { width: 375, height: 812 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true }
      : { viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 2 }
  const ctx = await browser.newContext(opts)
  const page = await ctx.newPage()
  await page.addInitScript(
    ([t, u, r]) => {
      localStorage.setItem('nianglin_access_token', t)
      localStorage.setItem('nianglin_user_info', u)
      localStorage.setItem('nianglin_refresh_token', r)
    },
    [auth.token, JSON.stringify(auth.userInfo), auth.refreshToken || '']
  )
  return { ctx, page }
}

async function noToast(page) {
  await page
    .waitForFunction(() => !document.querySelector('.el-message'), null, { timeout: 15000 })
    .catch(() => console.warn('  ! toast 未消失'))
  await page.waitForTimeout(300)
}

async function shot(page, name) {
  await page.screenshot({ path: resolve(OUT, name + '.png') })
  console.log('✓', name)
}

async function scrollTo(page, selector) {
  const loc = page.locator(selector).first()
  await loc.waitFor({ state: 'visible', timeout: 15000 })
  await loc.evaluate((el) => {
    window.scrollTo({ top: el.getBoundingClientRect().top + window.scrollY - 24, behavior: 'instant' })
  })
  await page.waitForTimeout(600)
}

/** 量真实渲染几何（不读 CSS 源码推断） */
async function measure(page, label) {
  const m = await page.evaluate(() => {
    const tab = document.querySelector('.nl-tabbar__item')
    const label = tab?.querySelector('.nl-tabbar__label')
    const btn = document.querySelector('.elder-home__health-btn')
    return {
      htmlClass: document.documentElement.className,
      bodyFontSize: getComputedStyle(document.body).fontSize,
      tabCount: document.querySelectorAll('.nl-tabbar__item').length,
      tabLabels: [...document.querySelectorAll('.nl-tabbar__label')].map((el) => el.textContent.trim()),
      tabLabelFontSize: label ? getComputedStyle(label).fontSize : null,
      tabHeight: tab ? Math.round(tab.getBoundingClientRect().height) : null,
      healthBtnHeight: btn ? Math.round(btn.getBoundingClientRect().height) : null,
      navBtnCount: document.querySelectorAll('.elder-home__navbtn').length
    }
  })
  console.log('  [' + label + '] ' + JSON.stringify(m))
  return m
}

const mob = await openSession('mobile')
const page = mob.page

/* L43 / L44 首页：问候 + SOS + 我的健康 + 今日服药（只读提示）+ 最近陪诊 */
await page.goto(BASE + '/elder/home', { waitUntil: 'load' })
await page.waitForTimeout(3200)
await noToast(page)
const normal = await measure(page, '普通模式')
await shot(page, 'ch7-elder-home')
await scrollTo(page, '.order-list')
await shot(page, 'ch7-elder-order')

/* L44 用药计划 */
await page.goto(BASE + '/elder/medication', { waitUntil: 'load' })
await page.waitForTimeout(3200)
await noToast(page)
await shot(page, 'ch7-elder-medication')
const tabs = page.locator('.med-tabs__btn')
console.log('  用药页签 =', JSON.stringify(await tabs.allInnerTexts()))
if ((await tabs.count()) > 1) {
  await tabs.nth(1).click()
  await page.waitForTimeout(1800)
  await noToast(page)
  await shot(page, 'ch7-elder-medication-calendar')
}
if ((await tabs.count()) > 2) {
  await tabs.nth(2).click()
  await page.waitForTimeout(1800)
  await noToast(page)
  await shot(page, 'ch7-elder-medication-plan')
}

/* L44 消息 */
await page.goto(BASE + '/elder/message', { waitUntil: 'load' })
await page.waitForTimeout(3200)
await noToast(page)
await shot(page, 'ch7-elder-message')

/* L44 健康档案 */
await page.goto(BASE + '/elder/health', { waitUntil: 'load' })
await page.waitForTimeout(3200)
await noToast(page)
await shot(page, 'ch7-elder-health')

/* L46 老人模式：回首页点「开启老人模式」 */
await page.goto(BASE + '/elder/home', { waitUntil: 'load' })
await page.waitForTimeout(3200)
await noToast(page)
await page.locator('button.elder-home__navbtn').first().click()
await page.waitForTimeout(1500)
const elderly = await measure(page, '老人模式')
await shot(page, 'ch7-elder-mode-on')
await scrollTo(page, '.order-list')
await shot(page, 'ch7-elder-mode-on-order')

await page.goto(BASE + '/elder/medication', { waitUntil: 'load' })
await page.waitForTimeout(3000)
await noToast(page)
await shot(page, 'ch7-elder-mode-on-medication')

/* 关回普通模式，别把老人模式留给后面的章节 */
await page.goto(BASE + '/elder/home', { waitUntil: 'load' })
await page.waitForTimeout(2500)
await page.locator('button.elder-home__navbtn').first().click()
await page.waitForTimeout(1200)
console.log('  关回普通模式后 htmlClass =', await page.evaluate(() => document.documentElement.className))
await mob.ctx.close()

/* L47 桌面端：老人模式开关不出现，只读视图提示在 */
const desk = await openSession('desktop')
await desk.page.goto(BASE + '/elder/home', { waitUntil: 'load' })
await desk.page.waitForTimeout(3200)
await noToast(desk.page)
console.log('  桌面端老人模式按钮数 =', await desk.page.locator('button.elder-home__navbtn').count())
console.log('  桌面端只读提示 =', await desk.page.locator('text=只读视图').count())
await shot(desk.page, 'ch7-elder-desktop')
await desk.ctx.close()

await browser.close()
console.log('第 7 章采集完成')
console.log('菜单项数：普通 ' + normal.tabCount + ' / 老人模式 ' + elderly.tabCount)
console.log('正文字号：普通 ' + normal.bodyFontSize + ' / 老人模式 ' + elderly.bodyFontSize)
console.log('按钮高度：普通 ' + normal.healthBtnHeight + ' / 老人模式 ' + elderly.healthBtnHeight)
