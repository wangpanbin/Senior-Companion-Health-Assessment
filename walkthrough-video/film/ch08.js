// 第 8 章 · 平台那一侧 + 落版（65 秒，L48–L54）
//
// L48 的口播说「分三档」，界面是四张计数卡（多一档「正常等待」）。已确认按注解桥接处理：
// 口播不动，注解栏把三个风险阈值与四张卡逐一对上。
// 改派只演示校验与填写、不确认；导出只弹确认框、不导出；参数改一次再改回原值（两条都进操作日志）。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(8, { lead: 1.2, gaps: { 48: 3.4, 49: 1.8, 50: 1.8, 51: 2.4, 52: 2.4, 53: 6.0 } });
  const L = clock(lines);

  const tReassign = round(L.at(49) - 0.6);
  const tSettle = round(L.at(50) - 0.6);
  const tLog = round(L.at(51) - 0.6);
  const tParam = round(L.at(52) - 0.6);
  const tExport = round(L.at(53) - 0.6);
  const tEnd = round(L.at(54) - 0.5);

  return chapter({
    id: 'ch08', no: 'CH 08', name: '平台那一侧', duration,
    prev: { no: 'CH 07', name: '老人那一侧' },
    rail: { keys: [[0, 4]] },
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'counters', t0: 0, t1: tReassign, kind: 'window', view: 'win',
        img: 'ch8-fulfillment-counters', route: 'admin/fulfillment',
        cam: [[0, 1, 0.5, 0.28], [round(tReassign - 0.6), 1.12, 0.5, 0.26]],
        note: {
          heading: '三档风险 + 一档正常',
          rows: [['等待 ≥ 120 分', '需要人工介入'], ['等待 ≥ 30 分', '履约风险较高'], ['等待 ≥ 10 分', '等待时间较长'], ['等待 < 10 分', '正常等待']],
          foot: '前三条是风险升级线；「正常等待」是第四张卡，没有风险时也照常显示。'
        }
      },
      {
        id: 'reassign', t0: tReassign, t1: tSettle, kind: 'window', view: 'win',
        img: 'ch8-reassign-short', route: 'admin/fulfillment',
        cam: [[tReassign, 1.06, 0.5, 0.5], [round(tSettle - 0.5), 1.14, 0.5, 0.56]],
        shake: [round(tReassign + 0.3)],
        note: {
          heading: '换人得写清楚为什么',
          rows: [['实测输入', '「太忙」2 字'], ['字段级报错', '改派理由至少 10 字'], ['写入', '审计 + 三方通知'], ['能催', '冷却 10 分钟 / 上限 3 次']],
          foot: '改派会同时通知家属、原陪诊员与目标陪诊员；理由不是走过场。'
        }
      },
      {
        id: 'settle', t0: tSettle, t1: tLog, kind: 'window', view: 'win',
        img: 'ch8-settlement-settled', route: 'admin/settlement',
        cam: [[tSettle, 1, 0.5, 0.42], [round(tLog - 0.5), 1.1, 0.5, 0.4]],
        note: {
          heading: '账是线下结的',
          rows: [['本单服务费', '¥128.00'], ['结算金额', '¥225.50'], ['状态', '已结算'], ['核定', '不可撤销']],
          foot: '结算金额由服务端按记账口径算：服务费 128.00 + 代垫 97.50。'
        }
      },
      {
        id: 'log', t0: tLog, t1: tParam, kind: 'window', view: 'win',
        img: 'ch8-oper-log', route: 'admin/oper-log',
        cam: [[tLog, 1, 0.5, 0.36], [round(tParam - 0.5), 1.1, 0.5, 0.4]],
        note: {
          heading: '谁改的、改了什么、几点改的',
          rows: [['结算核定', '服务费 128.00 / 结算 225.50'], ['参数变更', '60 → 61 → 60'], ['列', '时间 / 操作人 / 动作 / 对象 / 详情']],
          foot: '后台每改一样东西都落一条操作日志，改回去也算一次。'
        }
      },
      {
        id: 'param', t0: tParam, t1: tExport, kind: 'window', view: 'win',
        img: 'ch8-param-saved', route: 'admin/operation-param',
        cam: [[tParam, 1.04, 0.5, 0.5], [round(tExport - 0.5), 1.12, 0.5, 0.52]],
        note: {
          heading: '阈值改完当场生效',
          rows: [['键', 'medication.missed-threshold-minutes'], ['旧值 → 新值', '60 → 61'], ['可调范围', '1 – 1440 分钟'], ['已恢复', '61 → 60']],
          foot: '改完写入数据字典并落操作日志；演示结束后已改回原值 60。'
        }
      },
      {
        id: 'export', t0: tExport, t1: tEnd, kind: 'window', view: 'win',
        img: 'ch8-export-page', route: 'admin/export',
        cam: [[tExport, 1, 0.5, 0.46], [round(tEnd - 0.6), 1.1, 0.5, 0.5]],
        note: {
          heading: '导出也有上限',
          rows: [['单次上限', '10000 行'], ['可调范围', '100 – 50000'], ['明文', '不允许'], ['手机号 / 身份证', '后端脱敏输出']],
          foot: '密码、完整手机号、身份证号明文一律不允许导出。'
        }
      },
      {
        id: 'end', t0: tEnd, t1: duration, kind: 'stage', stage: 'end',
        brand: '银龄伴诊',
        line: '让不会用手机的老人，也有人陪着把病看好。',
        stats: [['179', '后端端点'], ['57', '前端路由'], ['2051', '后端单测实跑'], ['328', 'E2E 用例实跑']],
        source: 'python tools/repo_metrics.py',
        baseline: '基线 v3.0',
        foot: ['线上记账，线下结算 · 不做诊断，不开药方']
      }
    ],
    cues: [{ t: round(tReassign + 0.3), sfx: 'error' }, { t: tEnd, sfx: 'end' }],
    holds: [[round(tEnd + 6.5), duration]],
    drops: []
  });
}
