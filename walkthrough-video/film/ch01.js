// 第 1 章 · 这一单（55 秒，L01–L06）
//
// 开场只做一件事：把「五格轨道」立起来，再把这一单交给观众。
// 章末轨道走一遍强调色环预演（不点亮任何格），第 2 章才真正点亮第 1 格。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(1, { lead: 1.2, gaps: { 1: 1.4, 2: 1.6, 3: 1.8, 4: 1.5, 5: 1.8 } });
  const L = clock(lines);

  const tLanding = L.end(2) + 0.6;    // L03 起：平台只做一件事
  const tLogin = round(L.at(4) - 0.4); // L04 起：屏幕顶上这条轨道
  const tHome = round(L.at(6) - 0.5);  // L06 起：只跟一单走

  return chapter({
    id: 'ch01', no: 'CH 01', name: '这一单', duration,
    rail: { draw: [[0.4, 0], [3.0, 1]], keys: [[0, -1]], pulse: [[round(duration - 6.5), round(duration - 1.5)]] },
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'hook', t0: 0, t1: tLanding, kind: 'stage', stage: 'hook',
        title: '跟一单，走完全程', sub: '银龄伴诊 · 产品功能演示'
      },
      {
        id: 'landing', t0: tLanding, t1: tLogin, kind: 'window', view: 'win',
        img: 'landing', route: 'index.html',
        // 窗口高度 788，截图是整页 16:9（2160×3840 预缩后 1575×2800）：用 width 贴合，焦点在上半屏标题与右侧订单卡
        cam: [[tLanding, 1, 0.5, 0.16], [round(tLogin - 0.6), 1.06, 0.52, 0.2]],
        note: {
          heading: '平台只做一件事',
          rows: [['把一单陪诊', '从下单到评价'], ['管起来', '全程'], ['合规脚注', '不构成医疗建议']],
          foot: '本平台仅提供就医陪诊与用药协同管理，不构成任何医疗诊断或用药建议。'
        }
      },
      {
        id: 'login', t0: tLogin, t1: tHome, kind: 'window', view: 'win',
        img: 'login', route: 'login',
        // 登录页左半是整块宣传区、右侧才是表单：zoom 会把它裁成半截字（「用药协同」只剩右半）。
        // 这里整页贴合，靠注解栏讲四个角色，不推镜。
        cam: [[tLogin, 1, 0.5, 0.5]],
        note: {
          heading: '四个角色围着一单转',
          rows: [['家属', '下单 · 看进度'], ['陪诊员', '接单 · 打卡'], ['老人', '只读视图'], ['管理员', '留痕 · 调纠纷']],
          foot: '登录先过一道图形验证码；开发环境点角色卡自动填好账号与口令。'
        }
      },
      {
        id: 'home', t0: tHome, t1: duration, kind: 'window', view: 'win',
        img: 'family-home', route: 'family/home',
        cam: [[tHome, 1.06, 0.5, 0.4], [round(tHome + 2.4), 1, 0.5, 0.5]],
        note: {
          heading: '从这里开始跟一单',
          rows: [['轨道五格', '待接单 → 已评价'], ['本片起点', '待接单'], ['章末', '预演一次推进']],
          foot: '全片只跟一张单：NL20261205000002。'
        }
      }
    ],
    cues: [{ t: round(duration - 6.5), sfx: 'rail' }],
    holds: [[round(duration - 1.5), duration]],
    drops: []
  });
}
