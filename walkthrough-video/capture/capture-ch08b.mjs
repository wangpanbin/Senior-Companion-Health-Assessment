/**
 * 第 8 章补拍：改派弹窗的两张（理由不足 10 字被拦 / 理由写够可提交）。
 *
 * 首轮失败原因：详情弹窗没关掉，页面上同时有两个 .el-dialog，
 * 严格模式定位报错。这里先关详情弹窗，再用带标题的定位器只认改派弹窗。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch08b.mjs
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
const auth = await apiLogin('admin')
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

async function noToast() {
  await page
    .waitForFunction(() => !document.querySelector('.el-message'), null, { timeout: 15000 })
    .catch(() => console.warn('  ! toast 未消失'))
  await page.waitForTimeout(300)
}

async function shot(name) {
  await page.screenshot({ path: resolve(OUT, name + '.png') })
  console.log('✓', name)
}

await page.goto(BASE + '/admin/fulfillment', { waitUntil: 'load' })
await page.waitForTimeout(3500)
await noToast()

const row = page.locator('.el-table__row').first()
await row.waitFor({ state: 'visible', timeout: 15000 })
console.log('首行 =', (await row.innerText()).replace(/\s+/g, ' ').slice(0, 120))

/* 改派弹窗：用标题定位，避开页面上别的 .el-dialog */
const dialog = page.locator('.el-dialog', { hasText: '改派陪诊员' })
await row.locator('button:has-text("改派")').first().click()
await dialog.waitFor({ state: 'visible', timeout: 15000 })
await page.waitForTimeout(800)
console.log('页面上 .el-dialog 数量 =', await page.locator('.el-dialog').count())

/* 陪诊员下拉选第一个候选 */
await dialog.locator('.el-select').first().click()
await page.locator('.el-select-dropdown__item:visible').first().click()
await page.waitForTimeout(500)

/* 少于 10 字 → 字段级报错 */
await dialog.locator('textarea').first().fill('太忙')
await dialog.locator('button:has-text("确认改派")').first().click()
await page.waitForTimeout(1200)
console.log('字段错误 =', JSON.stringify(await page.locator('.el-form-item__error').allInnerTexts()))
await shot('ch8-reassign-short')

/* 写够 10 字 → 可提交（不确认） */
await dialog.locator('textarea').first().fill('原陪诊员临时有事，已与家属电话确认，改派给同区域在岗陪诊员。')
await page.waitForTimeout(800)
await shot('ch8-reassign-ready')

await dialog.locator('button:has-text("取消")').first().click()
await page.waitForTimeout(800)
console.log('关闭后 .el-dialog 数量 =', await page.locator('.el-dialog').count())

await ctx.close()
await browser.close()
console.log('第 8 章补拍完成')
