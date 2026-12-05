/**
 * 第 2 章重拍：补三件事，全程不创建订单。
 *
 * 1. 第 2 步报价在页面底部 CTA 区（.cta__fee）。旧截图停在折叠线以上，
 *    L12「工作日上午一个价，换到周末贵三十块」当时没有任何画面证据。
 * 2. 旧截图里第 3 步横幅是「本服务为线下下结算」（多一个「下」），当前源码
 *    frontend/src/views/family/order-step3.vue:212 已是「本服务为线下结算」。
 *    L13 口播正指着这句话，错字不能留在成片里。
 * 3. 旧 ch2-step2-quote-weekday 与 ch2-step2-ready 逐像素相同（MD5 一致），等于同一张图存了两份。
 *
 * ⚠️ 不点确认框里的「提交订单」：主线订单 9010197 的 ch2-submitted / ch2-order-detail-pending 保持不动。
 *
 * 「没选就诊人」这一帧只能这么拍：step1 载入时会默认选中第一位老人（order-step1.vue:74-79），
 * 正常流程走不到「未选」；真实可达的形态是草稿为空时直跳第 2 步 → 提示「请先选择就诊人」→ 退回 step1。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch02-quote.mjs
 * 前置：后端 8080 + 本仓库前端 5142 已起；Redis 可读（验证码旁路）。
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync } from 'node:fs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const exec = promisify(execFile)
const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = resolve(__dirname, '../..')
const BASE = process.env.BASE_URL || 'http://127.0.0.1:5142'
const API = process.env.NIANGLIN_API_ORIGIN || 'http://127.0.0.1:8080'
const REDIS_CLI = process.env.REDIS_CLI || 'D:/develop/Redis-8.8.0/redis-cli.exe'
const OUT = resolve(ROOT, 'walkthrough-video/assets/shots')

const { chromium } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/node_modules/@playwright/test/index.mjs')).href
)
const { PASSWORD } = await import(
  pathToFileURL(resolve(ROOT, 'frontend/e2e/helpers/accounts.js')).href
)

async function apiLogin(account) {
  const cap = await (await fetch(`${API}/api/auth/captcha`)).json()
  const key = cap?.data?.captchaKey
  if (!key) throw new Error(`取验证码失败：${JSON.stringify(cap)}`)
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

mkdirSync(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome' })
const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 2 })
const page = await context.newPage()

const { token, userInfo, refreshToken } = await apiLogin('fam001')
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

/** 把元素滚到视口中部（CTA 在页面底部，不滚就拍不到报价） */
async function center(selector) {
  const loc = page.locator(selector).first()
  await loc.waitFor({ state: 'visible', timeout: 15000 })
  await loc.evaluate((el) => el.scrollIntoView({ block: 'center', behavior: 'instant' }))
  await page.waitForTimeout(400)
}

async function feeText() {
  const loc = page.locator('.cta__fee').first()
  await loc.waitFor({ state: 'visible', timeout: 15000 })
  return (await loc.innerText()).replace(/\s+/g, ' ').trim()
}

/* ---------- L08：草稿为空时直跳第 2 步 → 提示「请先选择就诊人」 ---------- */
await page.goto(BASE + '/family/order/step2', { waitUntil: 'load' })
await page.waitForTimeout(1100)
await shot('ch2-guard-no-elder')

/* ---------- 选就诊人 ---------- */
await page.waitForSelector('.elderpick__item', { timeout: 15000 })
await noToast()
await page.locator('.elderpick__item', { hasText: '张' }).first().click()
await page.waitForTimeout(600)
await shot('ch2-step1-elder-picked')

/* ---------- L09：没选服务类型不放行 ---------- */
await page.locator('.step__cta').click()
await page.waitForTimeout(700)
await shot('ch2-guard-no-sku')

/* ---------- 选服务类型 ---------- */
await noToast()
await page.locator('.skupick__item', { hasText: '全程陪诊' }).first().click()
await page.waitForTimeout(600)
await shot('ch2-step1-sku-picked')

/* ---------- 进 step2 ---------- */
await page.locator('.step__cta').click()
await page.waitForURL('**/family/order/step2**', { timeout: 15000 })
await page.waitForTimeout(1800)
await noToast()

await page.locator('.hospital-item', { hasText: '海南省人民医院' }).first().click()
await page.waitForTimeout(600)
await shot('ch2-step2-hospital')

await page.locator('.chips__item', { hasText: '心血管内科' }).first().click()
await page.waitForTimeout(600)
await shot('ch2-step2-department')

/* ---------- L12：同一服务同一时段，工作日价 vs 周末价（报价在底部 CTA） ----------
   今天 2026-12-05 是周六；nth(1) = 12-06 周日，nth(2) = 12-07 周一。 */
await page.locator('.date-item').nth(2).click()
await page.waitForTimeout(400)
await page.locator('.slot-item', { hasText: '09:00' }).first().click()
await page.waitForTimeout(1500)
await center('.cta')
console.log('  工作日报价：', await feeText())
await shot('ch2-step2-quote-weekday')

await page.locator('.date-item').nth(1).click()
await page.waitForTimeout(1500)
await center('.cta')
console.log('  周末报价：', await feeText())
await shot('ch2-step2-quote-weekend')

await page.locator('.date-item').nth(2).click()
await page.waitForTimeout(1500)
await noToast()
await center('.cta')
console.log('  改回工作日报价：', await feeText())
await shot('ch2-step2-ready')

/* ---------- 进 step3：横幅文案必须与源码一致 ---------- */
await page.locator('.cta__btn').click()
await page.waitForURL('**/family/order/step3**', { timeout: 15000 })
await page.waitForTimeout(1800)
await noToast()
const banner = (await page.locator('.notice').first().innerText()).replace(/\s+/g, ' ').trim()
console.log('  第 3 步横幅：', banner)
if (banner.includes('线下下结算')) throw new Error('横幅仍是错字「线下下结算」，dev server 不是本仓库当前代码')
await shot('ch2-step3-confirm')

/* ---------- L13：提交前二次确认框（不点「提交订单」） ---------- */
await page.locator('.cta__primary').click()
await page.waitForSelector('.el-message-box', { timeout: 10000 })
await page.waitForTimeout(600)
const dialog = (await page.locator('.el-message-box').first().innerText()).replace(/\s+/g, ' ').trim()
console.log('  确认框：', dialog)
await shot('ch2-step3-confirm-dialog')

await context.close()
await browser.close()
console.log('第 2 章重拍完成（未创建订单）')
