// 第 7 章 · 老人那一侧（45 秒，L43–L47）
//
// L45 的证据不是截图，是真实响应：老人账号直接调写接口，被 ElderReadOnlyInterceptor
// 拦成 403「老人账号为只读模式，该操作请由家属代为完成」（原文见 assets/evidence/elder-write-403.json）。
// L46 已按实测改稿：只讲字号、按钮、对比度，不再声称菜单减少（底部菜单两种模式都是 4 项）。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(7, { lead: 1.2, gaps: { 43: 1.6, 44: 1.8, 45: 2.0, 46: 2.0 } });
  const L = clock(lines);

  const tFour = round(L.at(44) - 0.5);
  const tEvidence = round(L.at(45) - 0.5);
  const tMode = round(L.at(46) - 0.5);
  const tDesktop = round(L.at(47) - 0.5);

  return chapter({
    id: 'ch07', no: 'CH 07', name: '老人那一侧', duration,
    prev: { no: 'CH 06', name: '评价与争议' },
    rail: { keys: [[0, 4]] },
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'home', t0: 0, t1: tFour, kind: 'phone', img: 'ch7-elder-home',
        note: {
          heading: '这一单他看得见',
          rows: [['订单状态', '已评价'], ['服务费', '¥128.00'], ['写操作', '一个都点不动'], ['一键 SOS', '可点']],
          foot: '老人账号默认只读：本页只展示信息，服药确认与预约陪诊请由家属操作。'
        }
      },
      {
        id: 'medication', t0: tFour, t1: tEvidence, kind: 'phone', img: 'ch7-elder-medication',
        note: {
          heading: '老人能看的就四样',
          rows: [['就诊进度', '已完成 100%'], ['用药计划', '今日 / 月历 / 计划'], ['消息', '4 条'], ['健康档案', '血压 118/72']],
          foot: '本页仅提供药品通用信息，不构成任何用药建议，请遵医嘱。'
        }
      },
      {
        id: 'evidence', t0: tEvidence, t1: tMode, kind: 'stage', stage: 'card',
        heading: '不是把按钮藏起来',
        lines: [
          ['POST /api/medication/task/22672/confirm', true],
          ['HTTP 403 · code 403', true],
          ['老人账号为只读模式，该操作请由家属代为完成', false],
          ['POST /api/medication/plan → HTTP 403（同一句话）', true]
        ],
        note: {
          heading: '服务端直接拒绝',
          rows: [['拦截器', 'ElderReadOnlyInterceptor'], ['范围', '非 GET/HEAD 一律 403'], ['例外', 'SOS / 登出 / 改密码 / 站内信']],
          foot: '两次真实请求都被拒：确认服药、新建用药计划。前端藏按钮只是顺手，不是防线。'
        }
      },
      {
        id: 'mode', t0: tMode, t1: tDesktop, kind: 'dual', view: 'phones',
        left: { kind: 'phone', img: 'ch7-elder-home' },
        right: { kind: 'phone', img: 'ch7-elder-mode-on' },
        note: {
          heading: '老人模式是一整套',
          rows: [['正文字号', '16 → 20 px'], ['按钮高度', '48 → 56 px'], ['对比度', '拉高'], ['菜单', '都是 4 项']],
          foot: '一次切换整页生效；底部菜单本来就是四项，不靠删入口做「简化」。'
        }
      },
      {
        id: 'desktop', t0: tDesktop, t1: duration, kind: 'window', view: 'win',
        img: 'ch7-elder-desktop', route: 'elder/home',
        cam: [[tDesktop, 1, 0.5, 0.42], [round(duration - 1.5), 1.1, 0.5, 0.38]],
        note: {
          heading: '只在手机上生效',
          rows: [['桌面端', '关闭'], ['老人模式按钮', '0 个'], ['只读提示', '留在页面上']],
          foot: '桌面端不提供老人模式开关；只读约束与手机端一致。'
        }
      }
    ],
    cues: [{ t: tMode, sfx: 'pop' }],
    holds: [],
    drops: []
  });
}
