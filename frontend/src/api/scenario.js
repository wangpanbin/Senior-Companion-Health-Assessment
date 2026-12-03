import request from '@/utils/request'

/**
 * 场景包接口（V8）。
 * 对应文档：docs/api/17-service-scenario.md
 * 负责模块：细分人群场景模板（异地就医 / 孕产 / 术后复查）
 *
 * ⚠️ 合规红线：模板文案只讲**流程与事务**（带什么材料、几点出发、找谁对接），
 * 不含医疗建议。前端只做展示，不生成任何提示语、不根据老人情况做推荐。
 *
 * 两处约定：
 *   1. 场景名只从这里取，**不从订单 VO 取** —— 订单只存 scenarioCode，
 *      避免同一句话出现两个真源（改文案要同时改两处）。
 *   2. 准备事项是**平铺列表**，每条带 kind（PREP / REMIND），
 *      分组由前端按展示需要做。
 */

/** 场景列表（含准备事项）；只返回已启用的场景 */
export function listScenarios() {
  return request({ url: '/scenario', method: 'get' })
}

/**
 * 场景详情
 * @param {string} code 场景编码，如 LONG_DISTANCE
 */
export function getScenario(code) {
  return request({ url: `/scenario/${code}`, method: 'get' })
}
