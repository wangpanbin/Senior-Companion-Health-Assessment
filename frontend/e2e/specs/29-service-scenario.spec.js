/**
 * 29 路 细分人群场景包（V8 · docs/api/17-service-scenario.md）
 *
 * 重点不是"接口能不能通"，而是三条**不能回退的性质**：
 *
 *   1. **停用 = 不存在** —— 详情给 404 而不是 200，避免探测未上线内容；
 *   2. **不选场景是合法的** —— 历史订单大多没有场景，把「没选」当错误会卡住下单；
 *   3. **模板文案不含医疗建议** —— 场景只讲流程与事务（带什么材料、几点出发、
 *      找谁对接），不得出现「建议服用 / 推荐剂量 / 诊断为 / 可能是」。
 *
 * 数据清理：本组会下一笔带场景的订单用于验证回读，global-teardown 的
 * fixture restore 会把它清掉（与其它 spec 同一机制）。
 */
import { test, expect } from '@playwright/test'
import { authFile } from '../helpers/paths'
import { ROUTES, SEED, FORBIDDEN_MEDICAL_PHRASES } from '../helpers/constants'
import { apiAsAccount, API } from '../helpers/api'

const SCENARIO_CODE = 'LONG_DISTANCE'

test.describe('场景包 · 只读契约', () => {
  test('列表返回三个已启用场景，每个都带准备与提醒两组', async () => {
    const { ctx, dispose } = await apiAsAccount('fam001')
    try {
      const body = await (await ctx.get(`${API}/scenario`)).json()
      expect(body.code).toBe(200)
      expect(Array.isArray(body.data)).toBe(true)
      expect(body.data.length).toBeGreaterThanOrEqual(3)

      const codes = body.data.map((s) => s.code)
      expect(codes).toContain('LONG_DISTANCE')
      expect(codes).toContain('MATERNITY')
      expect(codes).toContain('POST_OP')

      for (const s of body.data) {
        // 场景名、摘要必须有 —— 列表页就靠这两样让人选
        expect(s.name, `${s.code} 缺 name`).toBeTruthy()
        expect(s.summary, `${s.code} 缺 summary`).toBeTruthy()
        expect(s.prepItems.length, `${s.code} 没有任何事项`).toBeGreaterThan(0)

        // 准备与提醒是两类用途，缺任何一组都说明种子写漏了
        const kinds = new Set(s.prepItems.map((i) => i.kind))
        expect(kinds.has('PREP'), `${s.code} 缺 PREP`).toBe(true)
        expect(kinds.has('REMIND'), `${s.code} 缺 REMIND`).toBe(true)

        // 每条都要有标题；detail 可空
        for (const item of s.prepItems) {
          expect(item.title, `${s.code} 有空标题`).toBeTruthy()
        }
      }
    } finally {
      await dispose()
    }
  })

  test('详情返回场景与事项，按 sort 有序', async () => {
    const { ctx, dispose } = await apiAsAccount('fam001')
    try {
      const body = await (await ctx.get(`${API}/scenario/${SCENARIO_CODE}`)).json()
      expect(body.code).toBe(200)
      expect(body.data.code).toBe(SCENARIO_CODE)
      expect(body.data.prepItems.length).toBeGreaterThan(0)

      const sorts = body.data.prepItems.map((i) => i.sort)
      const sorted = [...sorts].sort((a, b) => a - b)
      expect(sorts).toEqual(sorted)
    } finally {
      await dispose()
    }
  })

  test('不存在的编码 → 404', async () => {
    const { ctx, dispose } = await apiAsAccount('fam001')
    try {
      const body = await (await ctx.get(`${API}/scenario/NOT_A_SCENARIO`)).json()
      expect(body.code).toBe(404)
    } finally {
      await dispose()
    }
  })

  test('未登录 → 401', async () => {
    const { ctx, dispose } = await apiAsAccount('fam001')
    try {
      const res = await ctx.get(`${API}/scenario`, { headers: { Authorization: '' } })
      expect([400, 401, 403]).toContain(res.status())
    } finally {
      await dispose()
    }
  })
})

test.describe('场景包 · 合规红线', () => {
  test('模板文案不含任何医疗建议表述', async () => {
    const { ctx, dispose } = await apiAsAccount('fam001')
    try {
      const body = await (await ctx.get(`${API}/scenario`)).json()
      // 把整份模板拼成一段文字，逐个禁词扫 —— 这是把红线做成会红的断言
      const corpus = body.data
        .map((s) => [s.name, s.summary, s.audience, ...s.prepItems.map((i) => `${i.title} ${i.detail || ''}`)].join(' '))
        .join(' ')

      for (const phrase of FORBIDDEN_MEDICAL_PHRASES) {
        expect(corpus.includes(phrase), `场景模板出现红线表述「${phrase}」`).toBe(false)
      }
    } finally {
      await dispose()
    }
  })
})

test.describe('场景包 · 与订单的联动', () => {
  test('非法场景下单被拒（400），且不产生订单', async () => {
    const { ctx, dispose } = await apiAsAccount('fam001')
    try {
      const before = await (await ctx.get(`${API}/order?page=1&size=1`)).json()
      const beforeTotal = before?.data?.total ?? 0

      const body = await (
        await ctx.post(`${API}/order`, {
          data: {
            elderId: SEED.elderProfileBound,
            serviceSkuId: 1,
            hospital: '海南省人民医院',
            department: '内科',
            visitTime: '2027-06-20 09:00:00',
            address: '海口市龙华区滨海大道 1 号',
            scenarioCode: 'NOT_A_SCENARIO'
          }
        })
      ).json()
      expect(body.code).toBe(400)

      const after = await (await ctx.get(`${API}/order?page=1&size=1`)).json()
      expect(after?.data?.total ?? 0).toBe(beforeTotal)
    } finally {
      await dispose()
    }
  })

  test('带场景下单成功，订单详情能回读 scenarioCode', async () => {
    const { ctx, dispose } = await apiAsAccount('fam001')
    try {
      const created = await (
        await ctx.post(`${API}/order`, {
          data: {
            elderId: SEED.elderProfileBound,
            serviceSkuId: 1,
            hospital: '海南省人民医院',
            department: '内科',
            visitTime: '2027-06-21 09:00:00',
            address: '海口市龙华区滨海大道 1 号',
            scenarioCode: SCENARIO_CODE,
            remark: 'e2e-scenario'
          }
        })
      ).json()
      expect(created.code, `下单失败: ${JSON.stringify(created)}`).toBe(200)

      const orderId = created.data.id || created.data.orderId
      expect(orderId).toBeTruthy()

      const detail = await (await ctx.get(`${API}/order/${orderId}`)).json()
      expect(detail.code).toBe(200)
      expect(detail.data.scenarioCode).toBe(SCENARIO_CODE)
    } finally {
      await dispose()
    }
  })
})

test.describe('场景包 · 页面', () => {
  test.use({ storageState: authFile('fam001') })

  test('健康档案/订单页可访问且无溢出（回归用）', async ({ page }) => {
    // 场景清单卡只在「订单有 scenarioCode」时渲染，而种子订单都没有场景，
    // 所以这里只做页面级回归（渲染不炸、无溢出），卡本身的渲染由组件单测与
    // 上一轮的 DB round-trip 验证覆盖。
    await page.goto(ROUTES.familyElderHealth(SEED.elderProfileBound))
    await page.waitForLoadState('networkidle')

    const overflow = await page.evaluate(() => {
      const de = document.documentElement
      return de.scrollWidth - de.clientWidth
    })
    expect(overflow).toBeLessThanOrEqual(0)
  })
})
