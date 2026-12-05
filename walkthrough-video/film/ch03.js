// 第 3 章 · 陪诊员接单（65 秒，L15–L21）
//
// 权重条是注解层（不是产品界面）：六项权重按真实配置画出来，合计正好 1.00。
// 数值来自 application.yml 的 nianglin.matching.*：区域 30 / 时间 25 / 距离 20 / 服务能力 10 / 评分 5 / 熟识度 10。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(3, { lead: 1.2, gaps: { 15: 1.4, 16: 1.4, 17: 1.8, 18: 1.6, 19: 1.4, 20: 1.6 } });
  const L = clock(lines);

  const tHall = round(L.at(16) - 0.5);
  const tBars = round(L.at(17) - 0.5);
  const tAccept = round(L.at(20) - 0.5);
  const tTail = round(L.at(21) + 1.0);

  return chapter({
    id: 'ch03', no: 'CH 03', name: '陪诊员接单', duration,
    prev: { no: 'CH 02', name: '家属下单' },
    rail: { keys: [[0, 0], [round(duration - 5.5), 2]] },
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'entry', t0: 0, t1: tHall, kind: 'phone',
        img: 'ch3-entry-rejected',
        note: {
          heading: '资质没审过，接不到单',
          rows: [['状态', '已驳回'], ['原因', '证件照片模糊'], ['下一步', '重新提交资质']],
          foot: '资质审核通过前，接单大厅里一张单也不显示。'
        }
      },
      {
        id: 'hall', t0: tHall, t1: tBars, kind: 'window', view: 'win',
        img: 'ch3-hall-list', route: 'companion/hall',
        cam: [[tHall, 1, 0.5, 0.46], [round(tBars - 0.5), 1.14, 0.42, 0.36]],
        note: {
          heading: '审过了才看得见单',
          rows: [['待接订单', '共 3 单'], ['本片这一单', '12-07 09:00'], ['服务费', '¥128.00'], ['高额线', '> 150']],
          foot: '排序可切「推荐 / 距离最近 / 时间匹配」；接单始终由陪诊员本人确认。'
        }
      },
      {
        id: 'weights', t0: tBars, t1: tAccept, kind: 'stage', stage: 'bars',
        title: '为什么它排在前头', hot: 0,
        rows: [['区域', 0.30], ['时间', 0.25], ['距离', 0.20], ['服务能力', 0.10], ['评分', 0.05], ['熟识度', 0.10]],
        note: {
          heading: '六项一起算',
          rows: [['合计', '1.00'], ['容差', '差一点点就起不来'], ['跨市', '淘汰'], ['当天不上班', '淘汰'], ['档期已占', '淘汰']],
          foot: '六个权重相加必须正好是一；服务启动时校验，不满足直接失败。'
        }
      },
      {
        id: 'accept', t0: tAccept, t1: tTail, kind: 'window', view: 'win',
        img: 'ch3-accepted', route: 'companion/execute',
        cam: [[tAccept, 1.06, 0.5, 0.42]],
        note: {
          heading: '接单，状态往前走一格',
          rows: [['订单状态', '待接单 → 已接单'], ['轨道', '第 2 格点亮'], ['执行端', '手机']],
          foot: '打卡依赖拍照与实时定位，桌面端不做适配。'
        }
      },
      {
        id: 'deadline', t0: tTail, t1: duration, kind: 'window', view: 'win',
        img: 'ch3-hall-list', route: 'companion/hall',
        cam: [[tTail, 1.06, 0.42, 0.4], [round(duration - 2), 1, 0.5, 0.46]],
        note: {
          heading: '接了单就得开工',
          rows: [['开工期限', '60 分钟'], ['超时', '自动取消'], ['催单冷却', '10 分钟'], ['催单上限', '3 次']],
          foot: '一个小时内不推进到「出发」，这一单会被系统自动取消，并通知家属。'
        }
      }
    ],
    cues: [{ t: tAccept, sfx: 'rail' }],
    holds: [],
    drops: []
  });
}
