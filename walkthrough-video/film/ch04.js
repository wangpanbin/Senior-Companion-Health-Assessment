// 第 4 章 · 六步打卡（80 秒，L22–L29）—— 全片签名时刻
//
// 手机帧不推镜（屏幕只有 374 宽，zoom 会裁掉左侧文字）：靠节点逐格点亮与注解栏讲细节。
// 三次拦截都是真实点击出来的：重复打卡、超出 2000 米、必填节点不齐。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(4, { lead: 1.5, gaps: { 22: 1.8, 23: 2.4, 24: 2.4, 25: 3.4, 26: 3.6, 27: 3.0, 28: 4.0 } });
  const L = clock(lines);

  const tDup = round(L.at(25) - 0.6);      // 重复打卡
  const tDist = round(L.at(26) - 0.6);     // 距离超限
  const tRequired = round(L.at(27) - 0.6); // 必填不齐
  const tSkip = round(L.at(28) - 0.6);     // 取药可空
  const tLeave = round(L.end(28) + 0.4);   // 跳过取药后
  const tFinish = round(L.at(29) - 0.6);   // 最后一格
  const tDone = round(L.end(29) + 0.4);    // 已完成

  return chapter({
    id: 'ch04', no: 'CH 04', name: '六步打卡', duration,
    prev: { no: 'CH 03', name: '陪诊员接单' },
    rail: { keys: [[0, 2], [round(tFinish + 1.2), 3], [round(duration - 3), 4]] },
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'nodes', t0: 0, t1: tDup, kind: 'phone', img: 'ch4-execute-accepted',
        note: {
          heading: '六个节点，只能往前走',
          rows: [['① 出发', '② 到达医院'], ['③ 就诊中', '④ 取药'], ['⑤ 离开医院', '⑥ 完成服务']],
          foot: '节点顺序不可回退；同一节点只可打卡一次；当前节点脉冲高亮。'
        }
      },
      {
        id: 'duplicate', t0: tDup, t1: tDist, kind: 'phone', img: 'ch4-guard-duplicate',
        shake: [round(tDup + 0.2)],
        note: {
          heading: '打过的那一格，再打没用',
          rows: [['提示原文', '「出发」已经打过了'], ['当前状态', '服务中'], ['进度', '20%']],
          foot: '同节点幂等：重复提交不会产生第二条打卡记录，也不会把时间改掉。'
        }
      },
      {
        id: 'distance', t0: tDist, t1: tRequired, kind: 'phone', img: 'ch4-guard-distance',
        shake: [round(tDist + 0.2)],
        note: {
          heading: '打卡要带位置',
          rows: [['实测距离', '3655 米'], ['陪诊类上限', '2000 米'], ['代办类上限', '5000 米'], ['结果', '这一卡无效']],
          foot: '位置由陪诊员手机上报；锁屏或切到后台时会暂停，不影响打卡本身。'
        }
      },
      {
        id: 'required', t0: tRequired, t1: tSkip, kind: 'phone', img: 'ch4-guard-required',
        shake: [round(tRequired + 0.2)],
        note: {
          heading: '急着点完成？不行',
          rows: [['提示原文', '请先完成「离院、完成」打卡'], ['全程陪诊必填', '5 / 6'], ['取药', '不在必填集']],
          foot: '少一个必填节点都不让完结。'
        }
      },
      {
        id: 'optional', t0: tSkip, t1: tLeave, kind: 'phone', img: 'ch4-node3-consult',
        note: {
          heading: '取药可以空着',
          rows: [['界面原文', '这一格不是必填，可以跳过'], ['跳过入口', '直接打卡「离开医院」'], ['为什么', '大夫没开药时无药可取']],
          foot: '取药不在必填集：跳过后流程照样走得通，打卡记录里这一格留空。'
        }
      },
      {
        id: 'skipped', t0: tLeave, t1: tFinish, kind: 'phone', img: 'ch4-node5-leave-skipped',
        note: {
          heading: '跳过之后照常往下走',
          rows: [['已打卡', '出发 / 到达 / 就诊中'], ['留空', '取药'], ['已打卡', '离开医院']],
          foot: '「离开医院」这一格跳过取药后直接点亮，节点条不会卡住。'
        }
      },
      {
        id: 'finish', t0: tFinish, t1: tDone, kind: 'phone', img: 'ch4-node6-finish',
        note: {
          heading: '最后一格打上',
          rows: [['进度', '6 / 6'], ['取药', '留空'], ['完成时间', '13:17']],
          foot: '每一步都有时间和位置，事后查得到。'
        }
      },
      {
        id: 'done', t0: tDone, t1: duration, kind: 'phone', img: 'ch4-completed',
        note: {
          heading: '这一单变成已完成',
          rows: [['订单状态', '已完成'], ['家属侧', '时间线同步增长'], ['轨道', '第 4 格点亮']],
          foot: '服务已完成，等待家属评价。'
        }
      }
    ],
    cues: [
      { t: tDup, sfx: 'error' }, { t: tDist, sfx: 'error' }, { t: tRequired, sfx: 'error' },
      { t: round(tFinish + 1.2), sfx: 'rail' }, { t: round(duration - 3), sfx: 'rail' }
    ],
    holds: [],
    drops: []
  });
}
