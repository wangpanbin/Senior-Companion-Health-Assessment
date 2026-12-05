// build-chapters.mjs — 由 film/chNN.js 生成 8 个章节目录与 chapters.json
//
// 跑法（仓库根）：
//   node walkthrough-video/build-chapters.mjs          # 全部 8 章 + chapters.json
//   node walkthrough-video/build-chapters.mjs 5        # 只重做第 5 章
//
// 每章目录里生成的文件：index.html / timeline.js / engine.js / motion.js / preview.js /
// package.json / score.mjs（音乐）/ score.sfx.mjs（音效）/ shots/*.png / fonts/*.woff2。
// 共享素材必须物理复制进每章：渲染器的静态服务器只暴露章节目录（../ 会被 404）。
import { readFileSync, writeFileSync, mkdirSync, copyFileSync, existsSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { execFileSync } from 'node:child_process';

const HERE = dirname(fileURLToPath(import.meta.url));
const SHOTS = resolve(HERE, 'assets/shots');
const FONTS = resolve(HERE, 'styleframes/fonts');
const KIT = resolve(HERE, 'kit');
const SKILL_STARTER = 'C:/Users/wang/.minimax/skills/motion-showreel/assets/starter';
const BUILD_SH = resolve(HERE, 'chapters/ch01/build.sh');
const FPS = 30, SIZE = '1920x1080', TOTAL = 500;

const only = process.argv.slice(2).filter(a => /^\d+$/.test(a)).map(Number);
const wanted = [1, 2, 3, 4, 5, 6, 7, 8].filter(n => !only.length || only.includes(n));

const FONT_FACES = [
  ['Noto Sans SC', 'noto-sans-sc-chinese-simplified-400-normal.woff2', 400, false],
  ['Noto Sans SC', 'noto-sans-sc-chinese-simplified-500-normal.woff2', 500, false],
  ['Noto Sans SC', 'noto-sans-sc-chinese-simplified-700-normal.woff2', 700, false],
  ['Noto Sans SC', 'noto-sans-sc-latin-400-normal.woff2', 400, true],
  ['Noto Sans SC', 'noto-sans-sc-latin-500-normal.woff2', 500, true],
  ['Noto Sans SC', 'noto-sans-sc-latin-700-normal.woff2', 700, true],
  ['JetBrains Mono', 'jetbrains-mono-latin-400-normal.woff2', 400, false],
  ['JetBrains Mono', 'jetbrains-mono-latin-500-normal.woff2', 500, false],
  ['JetBrains Mono', 'jetbrains-mono-latin-700-normal.woff2', 700, false]
];
const LATIN_RANGE = 'U+0000-00FF,U+0131,U+0152-0153,U+02BB-02BC,U+02C6,U+02DA,U+02DC,U+0304,U+0308,U+0329,U+2000-206F,U+20AC,U+2122,U+2191,U+2193,U+2212,U+2215,U+FEFF,U+FFFD';

const indexHtml = (spec) => `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>银龄伴诊 · 产品功能演示 · ${spec.no} ${spec.name}</title>
<style>
  /* 思源黑体：chinese-simplified 子集不带 unicode-range（覆盖全部字符），先声明；
     latin 子集带 range 后声明 —— 两者都匹配拉丁字符时取后声明的。 */
${FONT_FACES.map(([fam, file, w, latin]) =>
  `  @font-face { font-family: "${fam}"; src: url(fonts/${file}) format("woff2"); font-weight: ${w}; font-style: normal;${latin ? ` unicode-range: ${LATIN_RANGE};` : ''} }`
).join('\n')}
  html, body { margin: 0; background: #F2EEE7; overflow: hidden; }
  canvas { display: block; }
</style>
</head>
<body>
<canvas id="c"></canvas>
<script type="module" src="./preview.js"></script>
<script type="module">
import { createFilm } from './engine.js';
import { FILM } from './timeline.js';

const film = await createFilm(document.getElementById('c'), FILM);
window.DUR = FILM.DUR;
window.render = t => film.render(t);
window.render(0);
window.READY = true;
</script>
</body>
</html>
`;

const timelineJs = (spec) => `// 自动生成：node walkthrough-video/build-chapters.mjs —— 请改 film/${spec.id}.js，不要改这里。
// 本文件是本章时间的唯一真源：页面（画面）与 score.mjs / score.sfx.mjs（声音）都从它读。
export const BPM = 72;
export const BEAT = 60 / BPM;
export const DUR = ${spec.duration};

export const FILM = ${JSON.stringify({
  DUR: spec.duration,
  CHAPTER: { no: spec.no, name: spec.name },
  PREV_CHAPTER: spec.prev,
  RAIL: spec.rail,
  SHOTS: spec.shots,
  CUES: spec.cues,
  HOLDS: spec.holds,
  DROPS: spec.drops,
  NARRATION: spec.narration
}, null, 2)};

export const SHOTS = FILM.SHOTS;
export const CUES = FILM.CUES;
export const HOLDS = FILM.HOLDS;
export const DROPS = FILM.DROPS;
export const NARRATION = FILM.NARRATION;
`;

const scoreMusic = () => `// 自动生成：Ambient + 轻 Lo-fi 垫乐，人声优先（混音时在人声区间再压 16 dB）。
import { DUR, BPM } from './timeline.js';
export { DUR };

export default function score(S) {
  S.tempo(BPM);
  const music = S.bus('music', { gain: 0.5, reverb: 0.35, highpass: 160 });
  const low = S.bus('low', { gain: 0.32, duck: 0.5 });
  const air = S.bus('air', { gain: 0.16 });

  // 和弦名只认 synth.mjs 的 24 种写法（min9 不合法，九和弦的小三和弦写作 m9）
  const prog = [['A2', 'm9'], ['F2', 'maj7'], ['C3', 'maj7'], ['G2', '6']];
  const bars = Math.ceil(DUR / S.bar(1));
  for (let bar = 0; bar < bars; bar++) {
    const [root, q] = prog[bar % prog.length], t = S.bar(bar);
    if (t >= DUR) break;
    music.add(S.pad(S.chord(S.midi(root) + 12, q), S.bar(1) * 1.02, { cutoff: 1400, attack: 0.8, release: 1.6 }), t, { gain: 0.55 });
    for (const k of [0, 2.5]) {
      const bt = t + S.beat(k);
      if (bt > DUR - 1.2) continue;
      music.add(S.keys(S.chord(S.midi(root) + 24, q), S.beat(1.6), { decay: 1.2 }), bt, { gain: 0.3, pan: k ? 0.25 : -0.2 });
    }
    if (t < DUR - 2) low.add(S.sub(root, S.beat(2.4), { release: 0.5 }), t, { gain: 0.5 });
    for (let k = 0; k < 8; k++) {
      const bt = t + S.beat(k * 0.5);
      if (bar < 1 || bt > DUR - 1.5) continue;      // 第一小节不铺节奏，留给口播起句
      air.add(S.shaker({ decay: 0.05 }), bt, { gain: k % 2 ? 0.22 : 0.12, pan: 0.3 });
    }
  }
}
`;

const scoreSfx = () => `// 自动生成：只有三类音效 —— 轨道推进（低频短音）、错误态（轻短促）、落版（长尾）。
import { DUR, BPM, CUES } from './timeline.js';
export { DUR };

export default function score(S) {
  S.tempo(BPM);
  const sfx = S.bus('sfx', { gain: 0.8, reverb: 0.22 });
  for (const c of CUES) {
    if (c.sfx === 'rail') {
      sfx.add(S.sub('A1', 0.5, { release: 0.25 }), c.t, { gain: 0.8 });
      sfx.add(S.pop('A3', { decay: 0.12 }), c.t, { gain: 0.35 });
    }
    if (c.sfx === 'error') {
      sfx.add(S.blip('E5', 0.05), c.t, { gain: 0.4 });
      sfx.add(S.tick(), c.t + 0.09, { gain: 0.3 });
    }
    if (c.sfx === 'end') {
      sfx.add(S.impact({ size: 0.7 }), c.t, { gain: 0.6 });
      sfx.add(S.shimmer(2.6, { root: 'A5' }), c.t + 0.05, { gain: 0.4 });
    }
  }
}
`;

const pngWidth = (file) => Number(execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=width', '-of', 'csv=p=0', file], { encoding: 'utf8' }).trim());

function copyShot(name, dir) {
  const src = resolve(SHOTS, name + '.png');
  if (!existsSync(src)) throw new Error(`缺截图：${src}`);
  const dst = resolve(dir, 'shots', name + '.png');
  // 桌面截图按显示尺寸的 2 倍预缩（窗口内容区 1400×788 → 2800×1576），避免一次缩 2.7 倍发虚，也省内存。
  if (pngWidth(src) > 2800) {
    execFileSync('ffmpeg', ['-y', '-v', 'error', '-i', src, '-vf', 'scale=2800:-2:flags=lanczos', dst]);
  } else {
    copyFileSync(src, dst);
  }
}

const report = [];
const manifestChapters = [];

for (const n of wanted) {
  const mod = await import(pathToFileURL(resolve(HERE, 'film', `ch${String(n).padStart(2, '0')}.js`)).href);
  const spec = mod.default();
  if (spec.duration * FPS !== Math.round(spec.duration * FPS)) throw new Error(`${spec.id}: 时长不是整数帧`);

  const dir = resolve(HERE, 'chapters', spec.id);
  for (const sub of ['', 'shots', 'fonts', 'audio']) mkdirSync(resolve(dir, sub), { recursive: true });

  writeFileSync(resolve(dir, 'index.html'), indexHtml(spec), 'utf8');
  writeFileSync(resolve(dir, 'timeline.js'), timelineJs(spec), 'utf8');
  writeFileSync(resolve(dir, 'score.mjs'), scoreMusic(), 'utf8');
  writeFileSync(resolve(dir, 'score.sfx.mjs'), scoreSfx(), 'utf8');
  writeFileSync(resolve(dir, 'package.json'), JSON.stringify({ name: spec.id, private: true, type: 'module' }, null, 2) + '\n', 'utf8');
  copyFileSync(resolve(KIT, 'engine.js'), resolve(dir, 'engine.js'));
  copyFileSync(resolve(SKILL_STARTER, 'motion.js'), resolve(dir, 'motion.js'));
  copyFileSync(resolve(SKILL_STARTER, 'preview.js'), resolve(dir, 'preview.js'));
  if (existsSync(BUILD_SH)) copyFileSync(BUILD_SH, resolve(dir, 'build.sh'));
  for (const [, file] of FONT_FACES) copyFileSync(resolve(FONTS, file), resolve(dir, 'fonts', file));

  const used = [...new Set(spec.shots.flatMap(s => [s.img, s.left?.img, s.right?.img]).filter(Boolean))];
  for (const name of used) copyShot(name, dir);

  manifestChapters.push({ id: spec.id, project: `chapters/${spec.id}`, start: 0, duration: spec.duration, audio: `chapters/${spec.id}/audio/final.wav` });
  report.push(`${spec.id}  ${String(spec.duration).padStart(3)}s  镜头 ${spec.shots.length}  截图 ${used.length}  口播 ${spec.narration.segments.length} 句  音效 ${spec.cues.length}`);
}

if (!only.length) {
  const sum = manifestChapters.reduce((a, c) => a + c.duration, 0);
  if (sum !== TOTAL) throw new Error(`章节时长之和 ${sum} ≠ ${TOTAL}`);
  writeFileSync(resolve(HERE, 'chapters.json'), JSON.stringify({
    version: 1, duration: TOTAL, size: SIZE, fps: FPS,
    chapters: manifestChapters,
    render: { workers: 3 }
  }, null, 2) + '\n', 'utf8');
  report.push(`chapters.json  ${manifestChapters.length} 章  合计 ${sum}s`);
}
console.log(report.join('\n'));
