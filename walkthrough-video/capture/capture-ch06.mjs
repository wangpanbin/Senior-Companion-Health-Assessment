/**
 * 第 6 章采集：聊天（L36）/ 家属评价（L37–L38）/ 后台巡查（L39）/ 投诉（L40–L41）/ 申诉（L42）。
 *
 * ⚠️ 默认连 5142 —— 那是本仓库（含「地图过期写时长」「评价申诉入口」两处未提交修复）的 dev server。
 *    5141 上跑的是另一个 worktree（senior-companion-e2e-wt），没有这两处改动。
 *
 * 剧情口径（全部是真实数据，不是摆拍）：
 *   · 家属给 3 星并写「取药环节没有人陪同」—— 陪诊员当日确实跳过了取药节点（大夫没开药）；
 *   · 家属先提交一条带敏感词的投诉被拦下，再提交干净版本；
 *   · 管理员把这条投诉走完 待处理 → 处理中 → 已结案；
 *   · 陪诊员对这条评价发起申诉（只提交，不做裁定 —— 裁定会把主线订单的评价置为无效）。
 *
 * 跑法（仓库根）：node walkthrough-video/capture/capture-ch06.mjs
 * 产出：walkthrough-video/assets/shots/ch6-*.png
 */
import { pathToFileURL, fileURLToPath } from 'node:url'
import { resolve, dirname } from 'node:path'
import { mkdirSync, readFileSync, existsSync } from 'node:fs'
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

const REVIEW_CONTENT = '取药环节没有人陪同，老人自己在窗口排了二十分钟队。'
const APPEAL_REASON = '当日医生未开具处方，取药节点无药可取；其余五个节点均已按时打卡，可查证。'
const COMPLAINT_BAD = '陪诊员就是个骗子，取药环节根本没管，老人自己排队。'
const COMPLAINT_GOOD =
  '取药环节没有人陪同，老人自己在窗口排队约二十分钟，希望平台核实当日是否确实无药可取。'
const HANDLE_1 = '已联系家属与陪诊员核实取药环节情况，正在调取打卡记录与就诊小结。'
const HANDLE_2 = '经核实当日医生未开具处方，取药节点确无药可取；已向家属说明，订单履约无异常。'
const RULING_REASON = '家属描述与打卡记录不符，取药节点为空系当日无处方。'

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
const missing = []

/** 开一个已登录的上下文；kind 决定视口形态 */
async function openSession(account, kind) {
  const auth = await apiLogin(account)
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

/** 滚到某个元素顶部（用 locator 求位置：Playwright 伪类不能进 document.querySelector） */
async function scrollTo(page, selector) {
  const loc = page.locator(selector).first()
  await loc.waitFor({ state: 'visible', timeout: 15000 })
  await loc.evaluate((el) => {
    window.scrollTo({ top: el.getBoundingClientRect().top + window.scrollY - 24, behavior: 'instant' })
  })
  await page.waitForTimeout(600)
}

/** 每一步单独兜底：一步失败不影响后面继续拍，最后统一报缺图 */
async function step(label, expected, fn) {
  console.log('—— ' + label)
  try {
    await fn()
  } catch (err) {
    console.warn('  ! 失败：' + (err?.message || err))
    for (const name of expected) if (!existsSync(resolve(OUT, name + '.png'))) missing.push(name)
  }
}

/* 订单号：后台列表按订单号定位行 */
const fam = await openSession('fam001', 'desktop')
const orderRes = await (
  await fetch(API + '/api/order/' + orderId, { headers: { Authorization: 'Bearer ' + fam.auth.token } })
).json()
const orderNo = orderRes?.data?.orderNo
console.log('订单', orderId, orderNo, orderRes?.data?.status)
if (!orderNo) throw new Error('取不到订单号')

/* ================= L36 聊天 ================= */
await step('L36 家属发消息', ['ch6-chat-family'], async () => {
  const page = fam.page
  await page.goto(BASE + '/chat/' + orderId, { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  await page.locator('.chat-panel__composer textarea').fill(
    '您好，明天上午九点的号已经约好，麻烦您提前十分钟到门诊楼门口。'
  )
  await page.locator('.chat-panel__actions button[type=submit]').click()
  await page.getByText('提前十分钟到门诊楼门口').first().waitFor({ timeout: 15000 })
  await page.waitForTimeout(800)
  await shot(page, 'ch6-chat-family')
})

await step('L36 陪诊员回复', ['ch6-chat-companion'], async () => {
  const comp = await openSession('comp001', 'mobile')
  const page = comp.page
  await page.goto(BASE + '/chat/' + orderId, { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  await page.getByText('提前十分钟到门诊楼门口').first().waitFor({ timeout: 15000 })
  await page.locator('.chat-panel__composer textarea').fill('收到，我会提前到，并带好轮椅。')
  await page.locator('.chat-panel__actions button[type=submit]').click()
  await page.getByText('带好轮椅').first().waitFor({ timeout: 15000 })
  await page.waitForTimeout(800)
  await shot(page, 'ch6-chat-companion')
  await comp.ctx.close()
})

await step('L36 家属看到回复', ['ch6-chat-family-reply'], async () => {
  const page = fam.page
  await page.reload({ waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  await page.getByText('带好轮椅').first().waitFor({ timeout: 15000 })
  await shot(page, 'ch6-chat-family-reply')
})

await step('L36 老人只读', ['ch6-chat-elder-readonly'], async () => {
  const elder = await openSession('elder001', 'mobile')
  const page = elder.page
  await page.goto(BASE + '/chat/' + orderId, { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  console.log('  老人端 composer 存在 =', await page.locator('.chat-panel__composer').count())
  console.log('  老人端只读提示存在 =', await page.locator('.chat-panel__readonly').count())
  await shot(page, 'ch6-chat-elder-readonly')
  await elder.ctx.close()
})

/* ================= L37–L38 家属评价 ================= */
await step('L37 提交评价', ['ch6-review-form', 'ch6-review-submitted'], async () => {
  const page = fam.page
  await page.goto(BASE + '/family/order/' + orderId + '/review', { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  const stars = page.locator('ul.stars li[role="button"]')
  console.log('  星级数 =', await stars.count())
  await stars.nth(2).click() // 3 星
  const tagTexts = await page.locator('.tags__item').allInnerTexts()
  console.log('  可选标签 =', JSON.stringify(tagTexts))
  const wanted = tagTexts.find((t) => /沟通|准时/.test(t))
  if (wanted) await page.locator('.tags__item', { hasText: wanted }).first().click()
  await page.locator('textarea[placeholder^="请如实描述本次陪诊体验"]').fill(REVIEW_CONTENT)
  await page.waitForTimeout(500)
  await shot(page, 'ch6-review-form')
  await page.locator('.submit-bar__btn').click()
  await page.waitForURL(/\/family\/order\// + orderId + '$/', { timeout: 20000 })
  await page.waitForTimeout(2500)
  await noToast(page)
  await shot(page, 'ch6-review-submitted')
})

await step('L38 只有一次机会', ['ch6-review-once'], async () => {
  const page = fam.page
  await page.goto(BASE + '/family/order/' + orderId + '/review', { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  console.log('  提交按钮数 =', await page.locator('.submit-bar__btn').count())
  await shot(page, 'ch6-review-once')
})

/* ================= L39 后台评价巡查 ================= */
const admin = await openSession('admin', 'desktop')
await step('L39 巡查列表 + 裁定弹窗', ['ch6-admin-audit-list', 'ch6-admin-ruling-dialog'], async () => {
  const page = admin.page
  await page.goto(BASE + '/admin/review-audit', { waitUntil: 'load' })
  await page.waitForTimeout(3500)
  await noToast(page)
  await page.locator('input[placeholder="评价内容 / 订单号"]').fill(orderNo)
  await page.locator('button:has-text("查询")').first().click()
  await page.waitForTimeout(2000)
  const row = page.locator('.el-table__row', { hasText: orderNo }).first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  await shot(page, 'ch6-admin-audit-list')
  await row.locator('button:has-text("裁定无效")').click()
  await page.locator('#review-ruling-reason').waitFor({ state: 'visible', timeout: 15000 })
  await page.locator('#review-ruling-reason').fill(RULING_REASON)
  await page.waitForTimeout(500)
  await shot(page, 'ch6-admin-ruling-dialog')
  // 只展示入口，不确认 —— 裁定会把主线订单的评价置为无效
  await page.locator('.el-dialog button:has-text("取消")').first().click()
  await page.waitForTimeout(600)
})

/* ================= L40–L41 投诉 ================= */
await step('L40 敏感词拦截', ['ch6-complaint-sensitive'], async () => {
  const page = fam.page
  await page.goto(BASE + '/family/order/' + orderId + '/complaint', { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  await page.locator('.types__item', { hasText: '服务未完成' }).first().click()
  await page.locator('textarea[placeholder^="请详细描述事件经过"]').fill(COMPLAINT_BAD)
  await page.locator('.submit-bar__btn').click()
  await page.locator('.el-message--error').first().waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(600)
  await shot(page, 'ch6-complaint-sensitive')
  console.log('  拦截提示 =', await page.locator('.el-message--error').first().innerText())
})

await step('L40 提交干净投诉', ['ch6-complaint-history'], async () => {
  const page = fam.page
  await noToast(page)
  await page.locator('textarea[placeholder^="请详细描述事件经过"]').fill(COMPLAINT_GOOD)
  await page.locator('.submit-bar__btn').click()
  await page.locator('.el-message--success').first().waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(1200)
  await page.goto(BASE + '/family/order/' + orderId + '/complaint', { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  await scrollTo(page, '.hist__item')
  await shot(page, 'ch6-complaint-history')
})

await step('L41 投诉三步流转', ['ch6-admin-complaint-list', 'ch6-admin-complaint-dialog', 'ch6-admin-complaint-processing', 'ch6-admin-complaint-resolved'], async () => {
  const page = admin.page
  await page.goto(BASE + '/admin/complaint', { waitUntil: 'load' })
  await page.waitForTimeout(3500)
  await noToast(page)
  let row = page.locator('.el-table__row', { hasText: orderNo }).first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  await shot(page, 'ch6-admin-complaint-list')

  // 待处理 → 处理中
  await row.locator('button:has-text("处理")').first().click()
  await page.locator('.complaint-handle').waitFor({ state: 'visible', timeout: 15000 })
  await page.locator('.complaint-handle .el-radio-button', { hasText: '处理中' }).first().click()
  await page.locator('textarea[placeholder^="处理结果说明"]').fill(HANDLE_1)
  await page.waitForTimeout(500)
  await shot(page, 'ch6-admin-complaint-dialog')
  await page.locator('.el-dialog button:has-text("确认处理")').first().click()
  await page.locator('.el-message-box__btns .el-button--primary').first().click()
  await page.locator('.el-message--success').first().waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(2500)
  await noToast(page)
  row = page.locator('.el-table__row', { hasText: orderNo }).first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  await shot(page, 'ch6-admin-complaint-processing')

  // 处理中 → 已结案
  await row.locator('button:has-text("处理")').first().click()
  await page.locator('.complaint-handle').waitFor({ state: 'visible', timeout: 15000 })
  await page.locator('.complaint-handle .el-radio-button', { hasText: '已结案' }).first().click()
  await page.locator('textarea[placeholder^="处理结果说明"]').fill(HANDLE_2)
  await page.locator('.el-dialog button:has-text("确认处理")').first().click()
  await page.locator('.el-message-box__btns .el-button--primary').first().click()
  await page.locator('.el-message--success').first().waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(2500)
  await noToast(page)
  row = page.locator('.el-table__row', { hasText: orderNo }).first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  await shot(page, 'ch6-admin-complaint-resolved')
})

await step('L41 家属看到处理结果', ['ch6-complaint-history-resolved'], async () => {
  const page = fam.page
  await page.reload({ waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  await scrollTo(page, '.hist__item')
  await shot(page, 'ch6-complaint-history-resolved')
})

/* ================= L42 陪诊员申诉 ================= */
await step('L42 申诉入口与提交', ['ch6-companion-review', 'ch6-appeal-dialog', 'ch6-appeal-submitted'], async () => {
  const comp = await openSession('comp001', 'mobile')
  const page = comp.page
  await page.goto(BASE + '/companion/reviews', { waitUntil: 'load' })
  await page.waitForTimeout(3000)
  await noToast(page)
  const card = page.locator('.rev-card', { hasText: '取药环节没有人陪同' }).first()
  await card.waitFor({ state: 'visible', timeout: 15000 })
  await scrollTo(page, '.rev-card')
  await shot(page, 'ch6-companion-review')
  await card.locator('.rev-card__appeal-btn').click()
  await page.locator('textarea[placeholder^="请说明评价与事实不符之处"]').waitFor({
    state: 'visible',
    timeout: 15000
  })
  await page.locator('textarea[placeholder^="请说明评价与事实不符之处"]').fill(APPEAL_REASON)
  await page.waitForTimeout(500)
  await shot(page, 'ch6-appeal-dialog')
  await page.locator('.el-dialog button:has-text("提交申诉")').first().click()
  await page.locator('.el-message--success').first().waitFor({ state: 'visible', timeout: 15000 })
  await page.waitForTimeout(1500)
  await noToast(page)
  await scrollTo(page, '.rev-card')
  await shot(page, 'ch6-appeal-submitted')
  await comp.ctx.close()
})

await step('L42 后台看到申诉', ['ch6-admin-appeal-row'], async () => {
  const page = admin.page
  await page.goto(BASE + '/admin/complaint', { waitUntil: 'load' })
  await page.waitForTimeout(3500)
  await noToast(page)
  const row = page.locator('.el-table__row', { hasText: '评价申诉' }).first()
  await row.waitFor({ state: 'visible', timeout: 15000 })
  await shot(page, 'ch6-admin-appeal-row')
})

await step('L36 管理员只读聊天', ['ch6-admin-chat-readonly'], async () => {
  const page = admin.page
  await page.goto(BASE + '/admin/chat?orderId=' + orderId, { waitUntil: 'load' })
  await page.waitForTimeout(3500)
  await noToast(page)
  console.log('  后台 composer 存在 =', await page.locator('.chat-panel__composer').count())
  await shot(page, 'ch6-admin-chat-readonly')
})

await fam.ctx.close()
await admin.ctx.close()
await browser.close()

if (missing.length) {
  console.log('缺图：' + missing.join(', '))
} else {
  console.log('第 6 章采集完成，无缺图')
}
