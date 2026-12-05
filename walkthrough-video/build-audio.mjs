// build-audio.mjs — 每章一条口播轨 + 音乐 + 音效 + 混音 + 验收
//
// 跑法（仓库根）：
//   node walkthrough-video/build-audio.mjs        # 全部 8 章
//   node walkthrough-video/build-audio.mjs 1 2    # 只做第 1、2 章
//
// 为什么每章一条：build-long 要求 chapters[].audio 指向本章 final.wav，且
// 只要项目里有 audio/narration.json，它渲染前会先跑 narration.mjs check（时长、哈希、避让区间）。
// 只做一条全片音轨过不了这一关。
//
// 单章步骤：
//   1. 按 timeline.js 的 NARRATION.segments 把 54 句里的本章句子用 adelay 摆好，amix(normalize=0) 拼成 voice.wav
//   2. narration.mjs import → audio/narration.wav（48k 立体声）+ audio/narration.json（真实句段与哈希）
//   3. audio.mjs build score.mjs → audio/music.wav；score.sfx.mjs → audio/sfx.wav
//   4. narration.mjs mix → audio/final.wav + audio/mix.json（人声区间 BGM/音效降 16 dB）
//   5. narration.mjs check：时长 / 来源 / 句段 / 哈希 / 混音一致
import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { execFileSync } from 'node:child_process';

const HERE = dirname(fileURLToPath(import.meta.url));
const SKILL = 'C:/Users/wang/.minimax/skills/motion-showreel/scripts';
const NARRATION_AUDIO = resolve(HERE, 'narration/audio');
const FPS = 30;

const only = process.argv.slice(2).filter(a => /^\d+$/.test(a)).map(Number);
const wanted = [1, 2, 3, 4, 5, 6, 7, 8].filter(n => !only.length || only.includes(n));

const run = (cmd, args, cwd) => {
  const out = execFileSync(cmd, args, { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] });
  return String(out || '').trim();
};

for (const n of wanted) {
  const id = `ch${String(n).padStart(2, '0')}`;
  const dir = resolve(HERE, 'chapters', id);
  const audioDir = resolve(dir, 'audio');
  mkdirSync(audioDir, { recursive: true });

  const { NARRATION, DUR } = await import(pathToFileURL(resolve(dir, 'timeline.js')).href + `?v=${Date.now()}`);
  const segments = NARRATION.segments;
  if (!segments.length) throw new Error(`${id}: 没有口播句段`);

  /* 1. 拼口播轨：每句用自己的真实起点，句间停顿就是排期里留的空 */
  const inputs = [], filters = [];
  segments.forEach((s, i) => {
    const wav = resolve(NARRATION_AUDIO, `line-${String(s.id).padStart(2, '0')}.wav`);
    if (!existsSync(wav)) throw new Error(`${id}: 缺第 ${s.id} 句音频 ${wav}`);
    inputs.push('-i', wav);
    const ms = Math.round(s.start * 1000);
    filters.push(`[${i}:a]aresample=48000,aformat=sample_fmts=fltp:channel_layouts=stereo,adelay=${ms}|${ms}[a${i}]`);
  });
  const mixed = segments.map((_, i) => `[a${i}]`).join('');
  const tail = segments[segments.length - 1].end;
  filters.push(`${mixed}amix=inputs=${segments.length}:normalize=0,atrim=end=${tail},asetpts=N/SR/TB[out]`);

  const voice = resolve(audioDir, 'voice.wav');
  run('ffmpeg', ['-y', '-v', 'error', ...inputs, '-filter_complex', filters.join(';'), '-map', '[out]',
    '-ac', '2', '-ar', '48000', '-c:a', 'pcm_s16le', voice], dir);

  /* 2. import：句段与哈希写进 narration.json */
  const segFile = resolve(audioDir, 'segments.json');
  writeFileSync(segFile, JSON.stringify(segments.map((s) => ({ id: `L${s.id}`, text: s.text, start: s.start, end: s.end })), null, 2) + '\n', 'utf8');
  run('node', [`${SKILL}/narration.mjs`, 'import', dir, '--audio', voice, '--timestamps', segFile], HERE);

  // 记下声音出处（check 忽略未知字段）：TTS 朗读用户确认过的稿件
  const metaFile = resolve(audioDir, 'narration.json');
  const meta = JSON.parse(readFileSync(metaFile, 'utf8'));
  meta.source.tts = {
    provider: 'minimax', model: 'speech-2.8-hd', voice: 'Chinese (Mandarin)_Wise_Women',
    speed: 1, sampleRate: 44100, script: 'plans/product-walkthrough-video-v3.md',
    manifest: 'walkthrough-video/narration/manifest.json'
  };
  writeFileSync(metaFile, JSON.stringify(meta, null, 2) + '\n', 'utf8');

  /* 3. 音乐与音效分两条构建（audio.mjs 一次只出一条轨） */
  run('node', [`${SKILL}/audio.mjs`, 'build', resolve(dir, 'score.mjs'), '--out', resolve(audioDir, 'music.wav')], HERE);
  run('node', [`${SKILL}/audio.mjs`, 'build', resolve(dir, 'score.sfx.mjs'), '--out', resolve(audioDir, 'sfx.wav')], HERE);

  /* 4. 混音：人声区间 BGM/音效各降 16 dB */
  run('node', [`${SKILL}/narration.mjs`, 'mix', dir,
    '--bgm', resolve(audioDir, 'music.wav'), '--bgm-source', 'ai',
    '--sfx', resolve(audioDir, 'sfx.wav'), '--sfx-source', 'ai',
    '--duration', String(DUR)], HERE);

  /* 5. 验收 */
  const check = run('node', [`${SKILL}/narration.mjs`, 'check', dir, '--duration', String(DUR), '--audio', resolve(audioDir, 'final.wav')], HERE);
  const qa = JSON.parse(readFileSync(resolve(audioDir, 'narration-qa.json'), 'utf8'));
  const failed = qa.checks.filter(c => !c.pass).map(c => c.name);
  if (failed.length) throw new Error(`${id}: narration check 未过 → ${failed.join(', ')}`);

  const probe = run('ffprobe', ['-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', resolve(audioDir, 'final.wav')], HERE);
  console.log(`${id}  ${DUR}s  口播 ${tail.toFixed(2)}s / ${segments.length} 句  final ${Number(probe).toFixed(3)}s  check ${qa.checks.length} 项全过`);
  void check;
}
