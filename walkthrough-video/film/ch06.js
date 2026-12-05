// 第 6 章 · 评价与争议（60 秒，L36–L42）
//
// 全部真实数据：家属给 3 星并写「取药环节没有人陪同」，先提交带敏感词的投诉被拦，
// 再提交干净版本；管理员把投诉走完三步流转；陪诊员对该评价发起申诉（只提交不裁定）。
import { schedule, clock, chapter, round } from './lib.mjs';

export default function build() {
  const { duration, lines } = schedule(6, { lead: 1.2, gaps: { 36: 1.4, 37: 1.6, 38: 1.8, 39: 2.0, 40: 1.8, 41: 1.6 } });
  const L = clock(lines);

  const tReply = round(L.end(36) + 0.5);
  const tReview = round(L.at(37) - 0.4);
  const tOnce = round(L.at(38) - 0.6);
  const tSensitive = round(L.at(40) - 0.6);
  const tFlow = round(L.end(40) + 0.5);
  const tAppeal = round(L.at(42) - 0.6);
  const tAudit = round(L.end(42) + 0.4);

  return chapter({
    id: 'ch06', no: 'CH 06', name: '评价与争议', duration,
    prev: { no: 'CH 05', name: '家属那一侧' },
    rail: { keys: [[0, 4]] },
    narration: { duration, segments: lines },
    shots: [
      {
        id: 'chat', t0: 0, t1: tReply, kind: 'window', view: 'win',
        img: 'ch6-chat-family', route: 'chat/9010197',
        cam: [[0, 1, 0.5, 0.5], [round(tReply - 0.5), 1.1, 0.5, 0.58]],
        note: {
          heading: '聊天只按订单开',
          rows: [['家属 ↔ 陪诊员', '可对话'], ['老人', '只读'], ['管理员', '仲裁只读'], ['范围', '不给自由加好友']],
          foot: '不做诊断、不开药方，紧急情况请拨打 120。'
        }
      },
      {
        id: 'reply', t0: tReply, t1: tReview, kind: 'window', view: 'win',
        img: 'ch6-chat-family-reply', route: 'chat/9010197',
        cam: [[tReply, 1.12, 0.5, 0.6]],
        note: {
          heading: '回复也在这条订单里',
          rows: [['陪诊员', '12-05 13:43'], ['连接状态', '实时连接正常'], ['上限', '1000 字']],
          foot: '消息按订单隔离，订单之外没有私信入口。'
        }
      },
      {
        id: 'review', t0: tReview, t1: tOnce, kind: 'window', view: 'win',
        img: 'ch6-review-form', route: 'family/order/9010197/review',
        cam: [[tReview, 1, 0.5, 0.5], [round(tOnce - 0.5), 1.08, 0.5, 0.44]],
        note: {
          heading: '服务结束，家属评价',
          rows: [['综合评分', '3 星 · 一般'], ['印象标签', '准时'], ['文字', '取药环节没有人陪同'], ['长度', '500 字上限']],
          foot: '评价提交后陪诊员可见；匿名评价不展示家属昵称。'
        }
      },
      {
        id: 'once', t0: tOnce, t1: tSensitive, kind: 'window', view: 'win',
        img: 'ch6-review-once', route: 'family/order/9010197/review',
        cam: [[tOnce, 1.06, 0.5, 0.5]],
        note: {
          heading: '只有一次机会',
          rows: [['重复提交', '不再给按钮'], ['提示原文', '该订单已评价，评价提交后不可修改'], ['例外', '被裁定无效后可重评一次']],
          foot: '评价是一次性的，避免反复改口影响陪诊员的评分。'
        }
      },
      {
        id: 'sensitive', t0: tSensitive, t1: tFlow, kind: 'window', view: 'win',
        img: 'ch6-complaint-sensitive', route: 'family/order/9010197/complaint',
        cam: [[tSensitive, 1.06, 0.5, 0.3]],
        shake: [round(tSensitive + 0.2)],
        note: {
          heading: '带敏感词，拦下来',
          rows: [['提示原文', '投诉内容包含敏感词：骗子'], ['提交按钮', '同时禁用'], ['处理', '改完再提交']],
          foot: '投诉内容过敏感词表，命中即拒绝，不落库。'
        }
      },
      {
        id: 'flow', t0: tFlow, t1: tAppeal, kind: 'window', view: 'win',
        img: 'ch6-complaint-history', route: 'family/order/9010197/complaint',
        cam: [[tFlow, 1, 0.5, 0.56], [round(tAppeal - 0.5), 1.1, 0.5, 0.6]],
        note: {
          heading: '投诉走自己的三步',
          rows: [['待处理', '→ 处理中'], ['处理中', '→ 已结案 / 已驳回'], ['与订单状态', '互不影响']],
          foot: '投诉有自己的状态机，不跟订单状态混在一起。'
        }
      },
      {
        id: 'appeal', t0: tAppeal, t1: tAudit, kind: 'phone', img: 'ch6-companion-review',
        note: {
          heading: '评价不公可以申诉',
          rows: [['期限', '15 天'], ['理由长度', '10 – 1000 字'], ['入口原文', '评价不公？15 天内可申诉']],
          foot: '申诉由管理员裁定；裁定是单向的，只支持「有效 → 无效」。'
        }
      },
      {
        id: 'audit', t0: tAudit, t1: duration, kind: 'window', view: 'win',
        img: 'ch6-admin-appeal-row', route: 'admin/complaint',
        cam: [[tAudit, 1, 0.5, 0.4], [round(duration - 2), 1.1, 0.5, 0.36]],
        note: {
          heading: '后台接住这条申诉',
          rows: [['投诉编号', '31034'], ['类型', '评价申诉'], ['状态', '待处理'], ['可裁定', '无效']],
          foot: '申诉进管理员待办，与评价巡查共用同一条裁定路径。'
        }
      }
    ],
    cues: [{ t: tSensitive, sfx: 'error' }],
    holds: [],
    drops: []
  });
}
