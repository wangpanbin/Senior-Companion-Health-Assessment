// film/lib.mjs — 口播排期与校验。生成器（build-chapters.mjs）与音频脚本共用。
//
// 口播时长只有一个真源：narration/manifest.json（逐句 ffprobe 实测）。这里不估时、不变速、不截断，
// 只把「句前引入 + 句间停留」排进去，并校验停留总和与章节时长对得上。
import { readFileSync } from 'node:fs';

const MANIFEST = JSON.parse(readFileSync(new URL('../narration/manifest.json', import.meta.url), 'utf8'));

export const FPS = 30;
export const TOTAL = 500;
/** 各章预算时长（秒）。总和必须等于 TOTAL，且都是 FPS 的整数帧。 */
export const CHAPTER_SECONDS = { 1: 55, 2: 75, 3: 65, 4: 80, 5: 55, 6: 60, 7: 45, 8: 65 };

export const round = v => Math.round(v * 1000) / 1000;

/**
 * 排一章的口播。
 * @param {number} chapter 章号
 * @param {{lead:number, gaps:Record<number,number>}} plan lead = 第一句前的引入秒数；gaps[句号] = 该句说完后的停留秒数
 *        （最后一句不要写 gap，尾部停留由 duration 自动算出）
 */
export function schedule(chapter, { lead, gaps }) {
  const duration = CHAPTER_SECONDS[chapter];
  const lines = MANIFEST.lines.filter(l => l.chapter === chapter);
  if (!lines.length) throw new Error(`第 ${chapter} 章没有口播`);
  const ids = new Set(lines.map(l => l.id));
  for (const k of Object.keys(gaps)) if (!ids.has(Number(k))) throw new Error(`第 ${chapter} 章没有第 ${k} 句，gaps 写错了`);
  const lastId = lines.at(-1).id;
  if (gaps[lastId] !== undefined) throw new Error(`第 ${lastId} 句是本章最后一句，不要给它写 gap（尾部停留自动算）`);

  let t = lead;
  const out = [];
  for (const l of lines) {
    const start = round(t), end = round(start + l.duration);
    out.push({ id: l.id, text: l.text, start, end });
    t = end + (gaps[l.id] ?? 0);
  }
  const tail = round(duration - out.at(-1).end);
  if (tail < 0.8) throw new Error(`第 ${chapter} 章尾部只剩 ${tail}s，放不下收尾镜头`);

  const speech = round(out.reduce((a, l) => a + (l.end - l.start), 0));
  const dwell = round(duration - speech);
  const used = round(lead + Object.values(gaps).reduce((a, v) => a + v, 0) + tail);
  if (Math.abs(used - dwell) > 0.011) throw new Error(`第 ${chapter} 章停留不匹配：排了 ${used}s，应为 ${dwell}s（差 ${round(used - dwell)}s）`);
  return { chapter, duration, lines: out, speech, dwell, tail };
}

/** 按句号取时间：L.at(30) 起点 / L.end(30) 终点 / L.mid(30) 中点 */
export function clock(lines) {
  const by = new Map(lines.map(l => [l.id, l]));
  const get = id => { const l = by.get(id); if (!l) throw new Error(`本章没有第 ${id} 句`); return l; };
  return { at: id => get(id).start, end: id => get(id).end, mid: id => round((get(id).start + get(id).end) / 2) };
}

/** 章节统一出口：补齐默认字段并做结构校验 */
export function chapter(spec) {
  const { id, no, name, duration, prev, rail, shots, cues = [], holds = [], drops = [], narration } = spec;
  if (!shots.length) throw new Error(`${id}: 没有镜头`);
  if (shots[0].t0 !== 0) throw new Error(`${id}: 第一个镜头必须从 0 开始`);
  shots.forEach((s, i) => {
    const next = shots[i + 1];
    if (next && Math.abs(s.t1 - next.t0) > 1e-6) throw new Error(`${id}: 镜头 ${s.id} 的结束 ${s.t1} 与下一个镜头 ${next.id} 的开始 ${next.t0} 不接`);
    if (!next && Math.abs(s.t1 - duration) > 1e-6) throw new Error(`${id}: 最后一个镜头必须正好结束在 ${duration}，现在是 ${s.t1}`);
    if (s.t1 <= s.t0) throw new Error(`${id}: 镜头 ${s.id} 时长非正`);
  });
  for (const c of cues) if (c.t < 0 || c.t > duration) throw new Error(`${id}: 音效 ${c.sfx} @ ${c.t} 超出本章`);
  for (const [t, v] of rail.keys) { if (t < 0 || t > duration) throw new Error(`${id}: 轨道关键帧 ${t} 超出本章`); if (v < -1 || v > 4) throw new Error(`${id}: 轨道值 ${v} 越界`); }
  for (const s of narration.segments) if (s.start < 0 || s.end > duration + 1e-6) throw new Error(`${id}: 第 ${s.id} 句超出本章`);
  return { id, no, name, duration, prev: prev || null, rail, shots, cues, holds, drops, narration };
}
