/**
 * 第 8 章采集：管理后台（L48 履约分档 / L49 改派校验 / L50 结算核定 / L51 操作留痕 / L52 参数生效 / L53 导出上限）。
 *
 * ⚠️ 默认连 5142（本仓库 dev server）。
 *
 * 真实写操作与刻意不做的部分：
 *   · 结算核定：真核定主线订单 9010197（线下结算核对，故事收口）；
 *   · 参数修改：真改一次再改回原值，两条都进操作日志（L51 反而更实）；
 *   · 改派：只演示校验与填写，**不确认** —— 改派会换掉别单的陪诊员；
 *   · 导出：只弹确认框，**不导出** —— L53 讲的是上限，不是导出动作。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch08.mjs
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

async function goto(path, wait = 3500) {
  await page.goto(BASE + path, { waitUntil: 'load' })
  await page.waitForTimeout(wait)
  await noToast()
}

async function step(label, fn) {
  console.log('—— ' + label)
  try {
    await fn()
  } catch (err) {
    console.warn('  ! 失败：' + (err?.message || err))
  }
}

/* 订单号（结算页要按它定位行） */
const famAuth = await apiLogin('fam001')
const orderRes = await (
  await fetch(API + '/api/order/' + orderId, {
    headers: { Authorization: 'Bearer ' + famAuth.token }
  })
).json()
const orderNo = orderRes?.data?.orderNo
console.log('主线订单', orderId, orderNo)

/* ================= L48 驾驶舱 + 履约分档 ================= */
await step('L48 驾驶舱', async () => {
  await goto('/admin/dashboard')
  await shot('ch8-admin-dashboard')
})

await step('L48 履约四档', async () => {
  await goto('/admin/fulfillment')
  const counters = await page.locator('.counters__item').allInnerTexts()
  console.log('  四档计数 =', JSON.stringify(counters))
  await shot('ch8-fulfillment-counters')
})

/* ================= L49 催单次数 + 改派校验 ================= */
await step('L49 详情里的催单次数', async () => {
  const row = page.locator('.el-table__row').first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  console.log('  首行 =', (await row.innerText()).replace(/\s+/g, ' ').slice(0, 120))
  await row.locator('button:has-text("查看详情")').first().click()
  await page.waitForTimeout(1500)
  await shot('ch8-fulfillment-detail')
  await page.locator('.el-dialog button:has-text("关闭")').first().click().catch(async () => {
    await page.locator('.el-dialog__headerbtn').first().click()
  })
  await page.waitForTimeout(800)
})

await step('L49 改派理由不足 10 字被拦', async () => {
  const row = page.locator('.el-table__row').first()
  await row.locator('button:has-text("改派")').first().click()
  await page.locator('.el-dialog').waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(800)
  // 陪诊员下拉：选第一个候选
  await page.locator('.el-dialog .el-select').first().click()
  await page.locator('.el-select-dropdown__item:visible').first().click()
  await page.locator('textarea[placeholder*="10–200"]').fill('太忙')
  await page.locator('.el-dialog button:has-text("确认改派")').first().click()
  await page.waitForTimeout(1000)
  console.log('  字段错误 =', await page.locator('.el-form-item__error').allInnerTexts())
  await shot('ch8-reassign-short')
})

await step('L49 理由写够 10 字即可提交（不确认）', async () => {
  await page.locator('textarea[placeholder*="10–200"]').fill(
    '原陪诊员临时有事，已与家属电话确认，改派给同区域在岗陪诊员。'
  )
  await page.waitForTimeout(800)
  await shot('ch8-reassign-ready')
  await page.locator('.el-dialog button:has-text("取消")').first().click()
  await page.waitForTimeout(800)
})

/* ================= L50 结算核定 ================= */
await step('L50 结算核对 + 核定主线订单', async () => {
  await goto('/admin/settlement')
  let row = page.locator('.el-table__row', { hasText: orderNo }).first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  console.log('  结算行 =', (await row.innerText()).replace(/\s+/g, ' ').slice(0, 160))
  await shot('ch8-settlement-list')
  await row.locator('button:has-text("核定")').first().click()
  await page.locator('.el-message-box').waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(600)
  await shot('ch8-settlement-confirm')
  await page.locator('.el-message-box__btns button:has-text("确认核定")').first().click()
  await page.locator('.el-message--success').first().waitFor({ state: 'visible', timeout: 15000 })
  console.log('  核定提示 =', await page.locator('.el-message--success').first().innerText())
  await page.waitForTimeout(2500)
  await noToast()
  row = page.locator('.el-table__row', { hasText: orderNo }).first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  await shot('ch8-settlement-settled')
})

/* ================= L52 / L53 运营参数 ================= */
let paramRow = null
let originalValue = null
await step('L52 参数列表', async () => {
  await goto('/admin/operation-param')
  const rows = page.locator('.el-table__row')
  const n = await rows.count()
  console.log('  参数行数 =', n)
  for (let i = 0; i < n; i++) {
    const text = (await rows.nth(i).innerText()).replace(/\s+/g, ' ')
    console.log('   [' + i + '] ' + text.slice(0, 140))
    // 不动口播里出现过的阈值：导出上限 / 申诉时限 / 自动取消 / 冲突窗
    if (!paramRow && !/export|appeal|auto-cancel|conflict|deadline/i.test(text)) {
      paramRow = rows.nth(i)
      originalValue = text
    }
  }
  await shot('ch8-param-list')
})

await step('L52 改一次再改回（两条都进操作日志）', async () => {
  if (!paramRow) throw new Error('没有可改的参数行')
  const openEdit = async () => {
    await paramRow.locator('button:has-text("编辑")').first().click()
    await page.locator('.el-dialog').waitFor({ state: 'visible', timeout: 15000 })
    await page.waitForTimeout(600)
  }
  const readValue = async () => {
    const input = page.locator('.el-dialog .el-input-number input').first()
    return Number(await input.inputValue())
  }
  const writeValue = async (v) => {
    const input = page.locator('.el-dialog .el-input-number input').first()
    await input.fill(String(v))
    await page.waitForTimeout(300)
  }
  const save = async (remark) => {
    await page.locator('.el-dialog textarea').first().fill(remark)
    await page.locator('.el-dialog button:has-text("保存")').first().click()
    await page.waitForTimeout(2200)
    await noToast()
  }

  await openEdit()
  const current = await readValue()
  console.log('  选中参数当前值 =', current, '| 行文本 =', originalValue)
  const next = Number.isFinite(current) ? current + 1 : current
  await writeValue(next)
  await page.waitForTimeout(400)
  await shot('ch8-param-edit')
  await save('演示：验证改完当场生效（随后改回原值）')
  await shot('ch8-param-saved')

  // 改回原值：不能留着改过的阈值进正片
  await openEdit()
  await writeValue(current)
  await save('演示：改回原值')
  console.log('  已改回原值 =', current)
  await shot('ch8-param-restored')
})

/* ================= L53 导出上限 ================= */
await step('L53 导出页与确认框', async () => {
  await goto('/admin/export')
  await shot('ch8-export-page')
  await page.locator('button.export-bar__btn').first().click()
  await page.locator('.el-message-box').waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(600)
  await shot('ch8-export-confirm')
  await page.locator('.el-message-box__btns button:has-text("取消")').first().click()
  await page.waitForTimeout(600)
})

/* ================= L51 操作留痕 ================= */
await step('L51 操作日志', async () => {
  await goto('/admin/oper-log')
  const rows = page.locator('.el-table__row')
  const n = Math.min(await rows.count(), 6)
  for (let i = 0; i < n; i++) {
    console.log('   日志[' + i + '] ' + (await rows.nth(i).innerText()).replace(/\s+/g, ' ').slice(0, 140))
  }
  await shot('ch8-oper-log')
})

await ctx.close()
await browser.close()
console.log('第 8 章采集完成')
