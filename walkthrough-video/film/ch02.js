// 第 2 章 · 家属下单（75 秒，L07–L14）
//
// 两次拦截都是真实点击出来的提示；报价对比用「工作日 / 周末」两个窗口并置，
// 两张截图都停在同一位置（页面底部 CTA 报价区），金额分别是 ¥128.00 与 ¥158.00（含周末加价）。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(2, { lead: 1.5, gaps: { 7: 2.0, 8: 2.2, 9: 2.0, 10: 2.2, 11: 2.6, 12: 2.8, 13: 2.4 } });
  const L = clock(lines);

  const tGuardElder = round(L.at(8) - 0.5);
  const tGuardSku = round(L.at(9) - 0.5);
  const tSkuPick = round(L.at(10) - 0.5);
  const tHospital = round(L.at(11) - 0.5);
  const tQuote = round(L.at(12) - 0.5);
  const tQuoteMid = round((L.at(12) + L.end(12)) / 2);
  const tConfirm = round(L.at(13) - 0.5);
  const tDialog = round(L.at(14) - 0.5);
  const tDone = round(tDialog + 3.6);

  return chapter({
    id: 'ch02', no: 'CH 02', name: '家属下单', duration,
    prev: { no: 'CH 01', name: '这一单' },
    rail: { keys: [[0, -1], [round(duration - 4.5), 1]] },
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'elder', t0: 0, t1: tGuardElder, kind: 'window', view: 'win',
        img: 'ch1-elder-list', route: 'family/elder',
        cam: [[0, 1, 0.5, 0.5], [round(tGuardElder - 0.5), 1.14, 0.5, 0.56]],
        note: {
          heading: '先认人',
          rows: [['姓名', '张*海'], ['手机号', '139****0001'], ['状态', '已绑定']],
          foot: '列表口径下姓名与手机号都是脱敏的：一屏可能展示十几个老人，容易被旁边扫到。'
        }
      },
      {
        id: 'guard-elder', t0: tGuardElder, t1: tGuardSku, kind: 'window', view: 'win',
        img: 'ch2-guard-no-elder', route: 'family/order/step2',
        cam: [[tGuardElder, 1.1, 0.5, 0.3]],
        shake: [round(tGuardElder + 0.15)],
        note: {
          heading: '第一步不放你过去',
          rows: [['提示原文', '请先选择就诊人'], ['触发方式', '草稿为空直跳第 2 步'], ['结果', '退回第 1 步']],
          foot: '第 1 步载入时会默认选中第一位老人，正常流程走不到「未选」；草稿为空直接进第 2 步才会被拦。'
        }
      },
      {
        id: 'guard-sku', t0: tGuardSku, t1: tSkuPick, kind: 'window', view: 'win',
        img: 'ch2-guard-no-sku', route: 'family/order/step1',
        cam: [[tGuardSku, 1.1, 0.5, 0.28]],
        shake: [round(tGuardSku + 0.15)],
        note: {
          heading: '选完老人，还差一步',
          rows: [['提示原文', '请选择服务类型'], ['为什么必须有', '价格与必填项都由它决定'], ['下一步按钮', '灰显']],
          foot: '服务类型决定价格、参考时长与必填节点，前端不猜默认值。'
        }
      },
      {
        id: 'sku', t0: tSkuPick, t1: tHospital, kind: 'window', view: 'win',
        img: 'ch2-step1-sku-picked', route: 'family/order/step1',
        cam: [[tSkuPick, 1, 0.5, 0.5], [round(tHospital - 0.5), 1.1, 0.5, 0.44]],
        note: {
          heading: '六种服务，价格从库里读',
          rows: [['全程陪诊', '128.00'], ['半程陪同', '98.00'], ['短时陪诊', '78.00'], ['代取报告 / 代取药 / 代送资料', '68 / 88 / 58']],
          foot: '价格与规则都在 service_sku 表里，页面上不写死。'
        }
      },
      {
        id: 'hospital', t0: tHospital, t1: tQuote, kind: 'window', view: 'win',
        img: 'ch2-step2-department', route: 'family/order/step2',
        cam: [[tHospital, 1, 0.5, 0.42], [round(tQuote - 0.5), 1.08, 0.5, 0.46]],
        note: {
          heading: '医院、科室、时间',
          rows: [['医院', '海南省人民医院'], ['科室', '心血管内科'], ['时段', '09:00'], ['冲突时间窗', '180 分钟']],
          foot: '同一时段撞上另一张单，按三小时的时间窗判冲突。'
        }
      },
      // 报价在页面底部 CTA，两张图都推到底部（fy 0.9）。
      // 不并排：并排时每个窗口只有 396 宽，2800 宽的截图按 cover 缩放会把页面裁到只剩一条边。
      {
        id: 'quote-weekday', t0: tQuote, t1: tQuoteMid, kind: 'window', view: 'win',
        img: 'ch2-step2-quote-weekday', route: 'family/order/step2 · 工作日 12-07',
        cam: [[tQuote, 1.3, 0.5, 0.9], [round(tQuoteMid - 0.3), 1.36, 0.5, 0.92]],
        note: {
          heading: '工作日上午一个价',
          rows: [['日期', '12-07 周一'], ['时段', '09:00'], ['服务费', '128.00'], ['加价', '无']],
          foot: '金额由后端 GET /api/order/quote 算，前端不做任何价格计算。'
        }
      },
      {
        id: 'quote-weekend', t0: tQuoteMid, t1: tConfirm, kind: 'window', view: 'win',
        img: 'ch2-step2-quote-weekend', route: 'family/order/step2 · 周末 12-06',
        cam: [[tQuoteMid, 1.3, 0.5, 0.9], [round(tConfirm - 0.3), 1.36, 0.5, 0.92]],
        note: {
          heading: '换到周末，贵三十块',
          rows: [['日期', '12-06 周日'], ['时段', '09:00'], ['服务费', '158.00'], ['加价', '含周末加价 +30']],
          foot: '夜间的判法是 18:00–08:00；代办类不加价。'
        }
      },
      {
        id: 'confirm', t0: tConfirm, t1: tDialog, kind: 'window', view: 'win',
        img: 'ch2-step3-confirm', route: 'family/order/step3',
        cam: [[tConfirm, 1.06, 0.5, 0.5], [round(tDialog - 0.5), 1.14, 0.5, 0.62]],
        note: {
          heading: '那句话要看清',
          rows: [['费用', '仅做线上记账'], ['结算', '服务完成后线下结清'], ['平台', '不代收']],
          foot: '系统里不存在「已支付」状态；一期不做在线支付。'
        }
      },
      {
        id: 'dialog', t0: tDialog, t1: tDone, kind: 'window', view: 'win',
        img: 'ch2-step3-confirm-dialog', route: 'family/order/step3',
        cam: [[tDialog, 1.16, 0.5, 0.52]],
        note: {
          heading: '提交前再确认一次',
          rows: [['服务费', '约 ¥128.00'], ['记账方式', '线上记账'], ['最终', '线下结算']],
          foot: '确认框里的原文：服务费约 ¥128.00 为线上记账，最终由线下结算。'
        }
      },
      {
        id: 'submitted', t0: tDone, t1: duration, kind: 'window', view: 'win',
        img: 'ch2-submitted', route: 'family/order/9010197',
        cam: [[tDone, 1.08, 0.5, 0.32], [round(duration - 3), 1, 0.5, 0.4]],
        note: {
          heading: '这一单现在是待接单',
          rows: [['订单号', 'NL20261205000002'], ['状态', '待接单'], ['符合条件', '11 位'], ['履约', '正常等待']],
          foot: '提交后进入接单大厅；陪诊员接单后会推送通知。'
        }
      }
    ],
    cues: [{ t: tGuardElder, sfx: 'error' }, { t: tGuardSku, sfx: 'error' }, { t: round(duration - 4.5), sfx: 'rail' }],
    holds: [],
    drops: []
  });
}
