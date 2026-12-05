/**
 * 第 6 章补拍：评价提交后的订单详情、投诉历史（已结案 + 处理结果）、后台已结案投诉行。
 *
 * 首轮脚本这三处没拍到，但数据都已经落库（投诉 31033 已结案、申诉 31034 待处理）：
 *   · ch6-review-submitted：waitForURL 的正则多拼了一个斜杠，导航其实成功了；
 *   · ch6-complaint-history / ch6-complaint-history-resolved：等成功 toast 超时，没回到投诉页；
 *   · ch6-admin-complaint-resolved：结案后列表里那一行没等到。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch06b.mjs
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync, readFileSync } from 'node:fs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const exec = promisify(execFile)
const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = resolve(__dirname, '../..')
const BASE = process.env.BASE_URL || 'http://127.0.0.1:5142'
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
const browser = await chromium.launch({ channel: 'chrome' })

async function openSession(account) {
  const auth = await apiLogin(account)
  const ctx = await browser.newContext({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 2 })
  const page = await ctx.newPage()
  await page.addInitScript(
    ([t, u, r]) => {
      localStorage.setItem('nianglin_access_token', t)
      localStorage.setItem('nianglin_user_info', u)
      localStorage.setItem('nianglin_refresh_token', r)
    },
    [auth.token, JSON.stringify(auth.userInfo), auth.refreshToken || '']
  )
  return { ctx, page, auth }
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

const fam = await openSession('fam001')
const orderRes = await (
  await fetch(API + '/api/order/' + orderId, { headers: { Authorization: 'Bearer ' + fam.auth.token } })
).json()
const orderNo = orderRes?.data?.orderNo
console.log('订单', orderId, orderNo, orderRes?.data?.status)

/* 评价提交后的订单详情：时间线走到「已评价」 */
await fam.page.goto(BASE + '/family/order/' + orderId, { waitUntil: 'load' })
await fam.page.waitForTimeout(3200)
await noToast(fam.page)
await shot(fam.page, 'ch6-review-submitted')

/* 订单详情里的评价卡（有就拍，没有就跳过） */
const reviewCard = fam.page.locator('.nl-card', { hasText: '取药环节没有人陪同' }).first()
if (await reviewCard.count()) {
  await scrollTo(fam.page, '.nl-card:has-text("取药环节没有人陪同")')
  await shot(fam.page, 'ch6-review-detail')
} else {
  console.log('  订单详情里没有评价卡，跳过 ch6-review-detail')
}

/* 投诉历史：已结案 + 处理结果 */
await fam.page.goto(BASE + '/family/order/' + orderId + '/complaint', { waitUntil: 'load' })
await fam.page.waitForTimeout(3200)
await noToast(fam.page)
await scrollTo(fam.page, '.hist__item')
await shot(fam.page, 'ch6-complaint-history')

/* 后台：已结案投诉行（按状态筛选，避免翻页） */
const admin = await openSession('admin')
await admin.page.goto(BASE + '/admin/complaint', { waitUntil: 'load' })
await admin.page.waitForTimeout(3500)
await noToast(admin.page)
await admin.page.locator('.filters .el-select').first().click()
await admin.page.locator('.el-select-dropdown__item:visible', { hasText: '已结案' }).first().click()
await admin.page.waitForTimeout(2000)
const row = admin.page.locator('.el-table__row', { hasText: orderNo }).first()
await row.waitFor({ state: 'visible', timeout: 15000 })
await shot(admin.page, 'ch6-admin-complaint-resolved')

await fam.ctx.close()
await admin.ctx.close()
await browser.close()
console.log('第 6 章补拍完成')
