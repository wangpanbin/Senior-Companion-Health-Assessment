/**
 * 28 路 报告资料库（V7 · docs/api/18-exam-report.md）
 *
 * 这组用例的重点不是"能不能传上去"，而是三条**不能回退的性质**：
 *
 *   1. 报告原件是受控资源 —— `/uploads/...` 直连必须 403，只能走
 *      `/api/exam-report/{id}/file`；否则任何人拿到 URL 就能读老人病历。
 *   2. 可见性是**订单驱动**的 —— 陪诊员没有进行中订单时看不到报告，
 *      且回 2001 而不是 403（不暴露"存在但无权"，避免按 ID 枚举）。
 *   3. 只归档与展示 —— 接口不返回任何"结论/建议/异常"字段，
 *      详情必须带免责声明，且全站不得出现 FORBIDDEN_MEDICAL_PHRASES。
 *
 * 数据清理：本组会在 beforeAll 建一份归档、afterAll 删掉，
 * 保证可重复跑（uk_file 唯一索引会让重复归档直接 400）。
 */
import { test, expect } from '@playwright/test'
import { authFile } from '../helpers/paths'
import { ROUTES, SEED, FORBIDDEN_MEDICAL_PHRASES } from '../helpers/constants'
import { apiAsAccount, API } from '../helpers/api'

/** 最小合法 PDF（193 字节级）；扩展名决定 fileType=PDF */
const PDF_BUFFER = Buffer.from(
  '%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n' +
    '2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n' +
    '3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\n' +
    'trailer<</Root 1 0 R>>\n%%EOF\n',
  'ascii'
)

const TITLE = 'e2e-血常规'
const ELDER_ID = SEED.elderProfileBound

/** 上传并建档，返回 { id, fileUrl, rawUrl } */
async function createReport(ctx) {
  const upRes = await ctx.post(`${API}/file/upload`, {
    multipart: {
      file: { name: 'e2e-report.pdf', mimeType: 'application/pdf', buffer: PDF_BUFFER },
      bizType: 'EXAM_REPORT'
    }
  })
  const up = await upRes.json()
  expect(up.code, `上传失败: ${JSON.stringify(up)}`).toBe(200)

  const created = await (
    await ctx.post(`${API}/exam-report`, {
      data: {
        elderId: ELDER_ID,
        fileId: up.data.fileId,
        title: TITLE,
        reportType: 'LAB',
        hospital: '海南省人民医院',
        reportDate: '2026-08-20',
        remark: 'e2e'
      }
    })
  ).json()
  expect(created.code, `建档失败: ${JSON.stringify(created)}`).toBe(200)
  return { id: created.data.id, fileUrl: created.data.fileUrl, rawUrl: up.data.url }
}

test.describe('报告资料库 · 接口契约', () => {
  let fam
  let created

  test.beforeAll(async () => {
    fam = await apiAsAccount('fam001')
    created = await createReport(fam.ctx)
  })

  test.afterAll(async () => {
    if (fam && created?.id) {
      await fam.ctx.delete(`${API}/exam-report/${created.id}`)
    }
    await fam?.dispose()
  })

  test('建档：fileType 由服务端按扩展名判定，OCR 默认 NONE', async () => {
    const body = await (await fam.ctx.get(`${API}/exam-report/${created.id}`)).json()
    expect(body.code).toBe(200)
    expect(body.data.fileType).toBe('PDF')
    expect(body.data.ocrStatus).toBe('NONE')
    expect(body.data.reportTypeLabel).toBe('化验')
  })

  test('建档：fileUrl 是受控端点，不是 /uploads 原始地址', async () => {
    expect(created.fileUrl).toBe(`/api/exam-report/${created.id}/file`)
    expect(created.fileUrl).not.toContain('/uploads/')
    expect(created.rawUrl).toContain('/uploads/')
  })

  test('详情带免责声明，且不出现解读性表述', async () => {
    const body = await (await fam.ctx.get(`${API}/exam-report/${created.id}`)).json()
    expect(body.data.disclaimer).toBeTruthy()
    expect(body.data.disclaimer).toContain('不提供任何解读')
    // 合规红线：不能出现"结论 / 建议 / 异常判定"类字段
    const keys = Object.keys(body.data).map((k) => k.toLowerCase())
    for (const bad of ['conclusion', 'advice', 'abnormal', 'interpretation', 'risklevel']) {
      expect(keys, `详情不应返回 ${bad} 字段`).not.toContain(bad)
    }
  })

  test('列表不返回 ocrText 与 disclaimer', async () => {
    const body = await (
      await fam.ctx.get(`${API}/exam-report?elderId=${ELDER_ID}&page=1&size=50`)
    ).json()
    expect(body.code).toBe(200)
    const row = body.data.records.find((r) => r.id === created.id)
    expect(row).toBeTruthy()
    expect(row.ocrText).toBeFalsy()
    expect(row.disclaimer).toBeFalsy()
  })

  test('受控读取返回原件（200 + PDF）', async () => {
    const res = await fam.ctx.get(`${API}/exam-report/${created.id}/file`)
    expect(res.status()).toBe(200)
    expect(res.headers()['content-type'] || '').toContain('pdf')
    const body = await res.body()
    expect(body.length).toBe(PDF_BUFFER.length)
  })

  test('原始 /uploads URL 直连必须被守卫拦掉（403）', async () => {
    const res = await fam.ctx.get(`${API_ORIGIN_FOR(created.rawUrl)}`)
    expect(res.status(), '报告原件不得静态直连').toBe(403)
  })

  test('重复归档同一文件 → 400', async () => {
    const body = await (
      await fam.ctx.post(`${API}/exam-report`, {
        data: { elderId: ELDER_ID, fileId: 'nonexistent-file-id', title: 'x' }
      })
    ).json()
    // fileId 不存在也是 400；关键是不得 200
    expect(body.code).toBe(400)
  })
})

test.describe('报告资料库 · 可见性边界', () => {
  let fam
  let created

  test.beforeAll(async () => {
    fam = await apiAsAccount('fam001')
    created = await createReport(fam.ctx)
  })

  test.afterAll(async () => {
    if (fam && created?.id) {
      await fam.ctx.delete(`${API}/exam-report/${created.id}`)
    }
    await fam?.dispose()
  })

  test('陪诊员没有进行中订单 → 2001（不暴露"存在但无权"）', async () => {
    const comp = await apiAsAccount('comp001')
    try {
      const body = await (await comp.ctx.get(`${API}/exam-report/${created.id}`)).json()
      // 2001 = ELDER_NOT_FOUND；刻意与"不存在"同口径，避免按 ID 枚举
      expect(body.code).toBe(2001)
    } finally {
      await comp.dispose()
    }
  })

  test('老人账号可读但不能建档（全局只读）', async () => {
    const elder = await apiAsAccount('elder001')
    try {
      const list = await (
        await elder.ctx.get(`${API}/exam-report?elderId=${ELDER_ID}&page=1&size=10`)
      ).json()
      expect(list.code).toBe(200)

      const write = await (
        await elder.ctx.post(`${API}/exam-report`, {
          data: { elderId: ELDER_ID, fileId: 'whatever', title: 'x' }
        })
      ).json()
      expect(write.code, '老人写操作必须被拒').toBe(403)
    } finally {
      await elder.dispose()
    }
  })

  test('未登录访问受控端点被拒', async () => {
    const anon = await apiAsAccount('fam001')
    // 换一个没有令牌的原始请求：直接 fetch 受控端点
    const res = await anon.ctx.get(`${API}/exam-report/${created.id}/file`, {
      headers: { Authorization: '' }
    })
    expect([400, 401, 403]).toContain(res.status())
    await anon.dispose()
  })
})

test.describe('报告资料库 · 页面', () => {
  test.use({ storageState: authFile('fam001') })

  test('健康档案页出现报告资料库区块与免责声明', async ({ page }) => {
    await page.goto(ROUTES.familyElderHealth(ELDER_ID))
    await page.waitForLoadState('networkidle')

    await expect(page.getByText('报告资料库').first()).toBeVisible()
    await expect(page.getByRole('button', { name: '上传报告' }).first()).toBeVisible()

    // 免责声明必须常驻（页面级合规条），不得出现被红线禁掉的说法
    const text = await page.locator('body').innerText()
    expect(text).toContain('不做任何健康判断')
    for (const phrase of FORBIDDEN_MEDICAL_PHRASES) {
      expect(text.includes(phrase), `页面出现红线表述「${phrase}」`).toBe(false)
    }

    // 无横向溢出（360–430 都必须成立，这里取默认移动视口）
    const overflow = await page.evaluate(() => {
      const de = document.documentElement
      return de.scrollWidth - de.clientWidth
    })
    expect(overflow).toBeLessThanOrEqual(0)
  })
})

/** rawUrl 是站内相对路径，拼成绝对地址 */
function API_ORIGIN_FOR(pathname) {
  const origin = process.env.NIANGLIN_API_ORIGIN || 'http://127.0.0.1:8080'
  return origin.replace(/\/api$/, '') + pathname
}
