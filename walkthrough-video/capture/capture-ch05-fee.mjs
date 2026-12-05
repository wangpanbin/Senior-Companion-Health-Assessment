/**
 * 第 5 章补录：陪诊员在「我的收入」页给主线订单补记费用明细（真实 UI 录入）。
 *
 * 为什么需要这一步：家属端费用明细卡在没有任何明细行时只显示合计，
 * 口播第 34 句「费用明细一行一行列出来，每一项都能对上」就没有画面可拍。
 *
 * 口径（OrderFeeItemServiceImpl#totalsOf）：没有 SERVICE 明细时服务费回落订单申报值，
 * 所以必须补一条 SERVICE 明细，表格里才看得到服务费这一行，合计也才对得上。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch05-fee.mjs
 * 产出：walkthrough-video/assets/shots/ch5-companion-*.png
 * 跑完再跑 node walkthrough-video/capture/capture-ch05.mjs 重拍家属端。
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

/** 要补的三笔：服务费一行 + 两笔代垫，合计 225.50 */
const ITEMS = [
  { type: '服务费', name: '全程陪诊服务费', amount: '128.00' },
  { type: '代垫', name: '挂号费', amount: '35.50' },
  { type: '代垫', name: '检查费', amount: '62.00' }
]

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
  return { token: body.data.accessToken, userInfo: body.data.userInfo, refreshToken: body.data.refreshToken }
}

const { token, userInfo, refreshToken } = await apiLogin('comp001')
const H = { Authorization: `Bearer ${token}` }

mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome' })
const ctx = await browser.newContext({
  viewport: { width: 375, height: 812 },
  deviceScaleFactor: 2,
  isMobile: true,
  hasTouch: true
})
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
/** 滚到某个元素顶部再拍视口（用 locator 求位置：Playwright 伪类不能进 document.querySelector） */
async function scrollTo(selector) {
  const loc = page.locator(selector).first()
  await loc.waitFor({ state: 'visible', timeout: 15000 })
  await loc.evaluate((el) => {
    window.scrollTo({ top: el.getBoundingClientRect().top + window.scrollY - 24, behavior: 'instant' })
  })
  await page.waitForTimeout(600)
}

await page.goto(BASE + '/companion/income', { waitUntil: 'load' })
await page.waitForTimeout(3000)
await noToast()

/* 收入页首屏：区间 KPI + 账单明细 */
await shot('ch5-companion-income')

/*
 * 找到主线订单那一条账单：账单行本身不带订单号，
 * 展开记账面板会发 GET /api/order/{id}/fee-items，从响应 URL 反查订单号，
 * 不是主线订单就收起再试下一条。
 */
const rows = page.locator('.bill:not(.bill--expanded)')
const rowCount = await rows.count()
console.log('账单行数 =', rowCount)
let found = false
for (let i = 0; i < rowCount; i++) {
  const toggle = rows.nth(i).locator('.bill__toggle')
  const [resp] = await Promise.all([
    page.waitForResponse((r) => /\/api\/order\/\d+\/fee-items/.test(r.url()), { timeout: 15000 }),
    toggle.click()
  ])
  const id = Number(resp.url().match(/\/order\/(\d+)\/fee-items/)[1])
  console.log(`  第 ${i + 1} 行 → orderId=${id}`)
  if (id === orderId) {
    found = true
    break
  }
  await toggle.click() // 收起
  await page.waitForTimeout(400)
}
if (!found) throw new Error(`账单里没有主线订单 ${orderId}`)

/* 记账面板：空表 + 表单（此时合计仍是回落值 128.00） */
await scrollTo('.bill--expanded')
await noToast()
await shot('ch5-companion-fee-form')

async function addItem({ type, name, amount }) {
  const before = await page.locator('.fee-items .el-table__body-wrapper tbody tr').count()
  // 类型下拉：Element Plus 的下拉项 teleport 到 body
  await page.locator('.fee-items__form .el-select').click()
  await page.locator('.el-select-dropdown__item:visible', { hasText: type }).first().click()
  await page.locator('.fee-items__form input[placeholder="如：心内科挂号费"]').fill(name)
  await page.locator('.fee-items__form input[placeholder="35.50"]').fill(amount)
  await page.locator('.fee-items__form button:has-text("记一笔")').click()
  await page.waitForFunction(
    (n) => document.querySelectorAll('.fee-items .el-table__body-wrapper tbody tr').length > n,
    before,
    { timeout: 15000 }
  )
  await noToast()
  console.log(`  已记：${type} ${name} ${amount}`)
}

for (const item of ITEMS) await addItem(item)

/* 三笔都进去之后：明细表 + 合计 */
await scrollTo('.bill--expanded')
await noToast()
await shot('ch5-companion-fee-items')

/* 核对：明细确实落在主线订单上，合计与表格一致 */
const summary = await (await fetch(`${API}/api/order/${orderId}/fee-items`, { headers: H })).json()
console.log('服务端汇总 =', JSON.stringify(summary?.data))

await ctx.close()
await browser.close()
console.log('第 5 章费用补录完成')
