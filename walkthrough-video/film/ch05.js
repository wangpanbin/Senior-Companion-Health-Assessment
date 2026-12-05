// 第 5 章 · 家属那一侧（55 秒，L30–L35）
//
// 画面全部是真实截图：陪诊员手机（ch4-node6-finish）+ 家属桌面（ch5-family-*）。
// 位置过期那张是产品真实可产生的状态：陪诊员手机锁屏 200 秒，页面按 180 秒阈值标注「位置已 3 分钟未更新」。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(5, { lead: 1.5, gaps: { 30: 2.2, 31: 2.4, 32: 2.6, 33: 3.4, 34: 3.0 } });
  const L = clock(lines);

  const tMap = round(L.end(31) + 0.5);      // 家属桌面：地图
  const tStale = round(L.end(32) + 0.4);    // 位置过期
  const tFee = round(L.end(33) + 0.5);      // 费用明细
  const tSum = round(L.end(34) + 0.6);      // 收束：人在哪、钱怎么算

  return chapter({
    id: 'ch05', no: 'CH 05', name: '家属那一侧', duration,
    prev: { no: 'CH 04', name: '六步打卡' },
    rail: { keys: [[0, 3]] },               // 上一章末尾已到「已完成」，本章轨道不动
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'push', t0: 0, t1: tMap, kind: 'dual', view: 'dual',
        left: { kind: 'phone', img: 'ch4-node6-finish' },
        right: { kind: 'window', img: 'ch5-family-timeline', route: 'family/order/9010197', fit: 'cover', cam: [[0, 1, 0.42, 0.5]] },
        note: {
          heading: '进度是推过来的',
          rows: [['推送通道', '/ws/progress'], ['时间线', '按打卡增长'], ['家属端', '不用刷新']],
          foot: '陪诊员每打一卡，家属这边的时间线就多一行。'
        }
      },
      {
        id: 'map', t0: tMap, t1: tStale, kind: 'window', view: 'win',
        img: 'ch5-family-map', route: 'family/order/9010197',
        cam: [[tMap, 1, 0.5, 0.5], [round(tMap + 1.4), 1.22, 0.5, 0.4], [round(tStale - 0.4), 1.22, 0.5, 0.4]],
        note: {
          heading: '地图只画直线距离',
          rows: [['直线距离', '约 546 米'], ['路线规划', '不做'], ['预计到达时间', '不做'], ['语音导航', '不做']],
          foot: '直线距离仅供参考，不代表实际到院距离；位置由陪诊员手机上报。'
        }
      },
      {
        id: 'stale', t0: tStale, t1: tFee, kind: 'window', view: 'win',
        img: 'ch5-family-map-stale', route: 'family/order/9010197',
        cam: [[tStale, 1.22, 0.5, 0.4], [round(tStale + 1.2), 1.3, 0.5, 0.42]],
        note: {
          heading: '过期就写明多久',
          rows: [['陈旧阈值', '180 s'], ['本单实测', '3 分钟'], ['未过期时', '46 秒前']],
          foot: '手机锁屏或网络中断时无法定位；页面不做假在线。'
        }
      },
      {
        id: 'fee', t0: tFee, t1: tSum, kind: 'window', view: 'win',
        img: 'ch5-family-fee', route: 'family/order/9010197',
        cam: [[tFee, 1, 0.5, 0.5], [round(tFee + 1.4), 1.18, 0.5, 0.56], [round(tSum - 0.4), 1.18, 0.5, 0.56]],
        note: {
          heading: '费用逐项对得上',
          rows: [['服务费', '128.00'], ['代垫合计', '97.50'], ['总计', '225.50'], ['结算方式', '线下']],
          foot: '线上记账，线下结算；平台不代收费用。'
        }
      },
      {
        id: 'summary', t0: tSum, t1: duration, kind: 'window', view: 'win',
        img: 'ch5-family-detail-top', route: 'family/order/9010197',
        cam: [[tSum, 1.16, 0.5, 0.42], [round(tSum + 2.6), 1, 0.5, 0.5]],
        note: {
          heading: '家属看得见两件事',
          rows: [['人在哪', '直线距离 + 更新时间'], ['钱怎么算', '逐项明细'], ['订单状态', '已完成']],
          foot: '本服务为线下结算，平台不代收费用。'
        }
      }
    ],
    cues: [],
    holds: [],
    drops: []
  });
}
