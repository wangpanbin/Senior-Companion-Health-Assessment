/**
 * 第 1–2 章采集：老人列表 + 下单三步 + 提交。
 *
 * 会产生一张真实订单（fam001 → 张*海 / 全程陪诊 / 海南省人民医院 / 心血管内科 / 2026-12-07 09:00）。
 * 订单号写进 walkthrough-video/capture/state.json，后续脚本从这里读。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch01-02.mjs
 * 前置：后端 8080 + 前端 5141 已起；Redis 可读（验证码旁路）。
 * 产出：walkthrough-video/assets/shots/ch1-*.png / ch2-*.png（桌面 1920×1080@2x）
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync, writeFileSync, readFileSync, existsSync } from 'node:fs'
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

/** 等 toast 自己消失，避免画面顶部留一条提示 */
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

/* ---------- 第 1 章：认人（手机号打码） ---------- */
await page.goto(BASE + '/family/elder', { waitUntil: 'load' })
await page.waitForTimeout(2600)
await noToast()
await shot('ch1-elder-list')

/* ---------- 第 2 章 L08：没选就诊人不放行 ----------
   step1 默认会选中列表第一位，所以「没选就诊人」在正常流程里走不到。
   真实可复现的形态是：直接跳到 step2（草稿为空）→ 提示「请先选择就诊人」→ 退回 step1。 */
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

/* ---------- L12：工作日价 vs 周末价（同一服务、同一时段） ----------
   今天 2026-12-05 是周六；idx 1 = 12-06 周日，idx 2 = 12-07 周一。 */
await page.locator('.date-item').nth(2).click()
await page.waitForTimeout(400)
await page.locator('.slot-item', { hasText: '09:00' }).first().click()
await page.waitForTimeout(1500)
await shot('ch2-step2-quote-weekday')

await page.locator('.date-item').nth(1).click()
await page.waitForTimeout(1500)
await shot('ch2-step2-quote-weekend')

await page.locator('.date-item').nth(2).click()
await page.waitForTimeout(1500)
await noToast()
await shot('ch2-step2-ready')

/* ---------- 进 step3 ---------- */
await page.locator('.cta__btn').click()
await page.waitForURL('**/family/order/step3**', { timeout: 15000 })
await page.waitForTimeout(1800)
await noToast()
await shot('ch2-step3-confirm')

/* ---------- 提交：先弹确认框（L13「线上记账，线下结算」那句话就在这个框里） ---------- */
await page.locator('.cta__primary').click()
await page.waitForSelector('.el-message-box', { timeout: 10000 })
await page.waitForTimeout(600)
await shot('ch2-step3-confirm-dialog')

await page.locator('.el-message-box__btns button', { hasText: '提交订单' }).click()
await page.waitForTimeout(700)
await shot('ch2-submitted')
await page.waitForURL(/\/family\/order\/\d+/, { timeout: 15000 })
const orderId = Number(page.url().match(/\/family\/order\/(\d+)/)[1])
await page.waitForTimeout(2600)
await noToast()
await shot('ch2-order-detail-pending')

const state = existsSync(STATE) ? JSON.parse(readFileSync(STATE, 'utf8')) : {}
state.orderId = orderId
state.orderUrl = `${BASE}/family/order/${orderId}`
state.createdAt = new Date().toISOString()
writeFileSync(STATE, JSON.stringify(state, null, 2) + '\n', 'utf8')
console.log('订单已创建：', orderId)

await context.close()
await browser.close()
