/**
 * 判断本次 Playwright 运行时是否配置了百度地图 AK（ADR-0022）。
 *
 * 为什么要这个 helper：
 *   `VITE_BAIDU_MAP_AK` 是 **Vite 构建期**变量，浏览器代码里只能通过
 *   `import.meta.env` 读到。Playwright 的 runner 是普通 Node 进程，
 *   它读得到 `process.env`，所以这里先用环境变量（**与 Vite 一致：环境变量优先于 `.env*` 文件**），
 *   没有时才回退到 `.env*` 文件。
 *
 * 用途：真实地图渲染断言在**没有 AK** 的环境必须 `test.skip` 而不是失败。
 * 否则任何没配 AK 的机器（CI、新同学、评委）跑全量 e2e 都会红，
 * 而那与代码对不对毫无关系。
 *
 * 文件读取顺序与 Vite 一致：`.local` 覆盖基础文件。
 */
import fs from 'node:fs'
import path from 'node:path'
import { FRONTEND_DIR } from './paths'

/** 从一组 .env 文件里解析出 AK（后读的优先） */
export function resolveMapAk() {
  const fromEnv = (process.env.VITE_BAIDU_MAP_AK || '').trim()
  if (fromEnv) return fromEnv

  const files = ['.env', '.env.local', '.env.development', '.env.development.local']
  let ak = ''
  for (const name of files) {
    const full = path.join(FRONTEND_DIR, name)
    if (!fs.existsSync(full)) continue
    for (const line of fs.readFileSync(full, 'utf8').split(/\r?\n/)) {
      const m = /^\s*VITE_BAIDU_MAP_AK\s*=\s*(.*)$/.exec(line)
      if (m) {
        ak = m[1].replace(/^["']|["']$/g, '').trim()
      }
    }
  }
  return ak
}

/** 是否配置了 AK（空值 / 只有占位注释都算「没配」） */
export function hasMapAk() {
  return resolveMapAk().length > 0
}
