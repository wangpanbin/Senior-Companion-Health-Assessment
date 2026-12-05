// engine.js — 正片渲染引擎（Canvas 2D，画面只由 t 决定）
//
// 版式与动效沿用已确认的风格帧（walkthrough-video/styleframes/），这里只把它从「四个关键帧」
// 扩成「一章一串镜头」：状态轨、章节标、窗口/手机壳、注解栏、字幕常驻，镜头之间硬切 + 弹簧入场。
//
// 约定：
//   · 所有时间都是「章内秒」。镜头表、轨道、注解、字幕全部来自 timeline.js（FILM），引擎不藏时间。
//   · 帧与帧之间不保存状态：render(t) 每次从零算，不留跨帧变量。
//   · 手机帧不推镜（屏幕只有 374 宽，zoom 会裁掉左侧文字）；窗口帧可推，焦点是截图归一化坐标。
import { seg, lerp, clamp, ease, spring, springTo, tween, stageSize, setupCanvas, loadImage } from './motion.js';

// ── 颜色：暖纸白 + 中性灰阶 + 唯一强调色 ──
export const C = {
  paper: '#F2EEE7', card: '#FFFFFF', chrome: '#FAF8F4', line: '#DCD5CA', track: '#D8D1C6',
  ink: '#1E1B18', sub: '#6B645C', dim: '#A09890', accent: '#C0562F', bezel: '#2A2623'
};

// ── 版式常量（1920×1080 设计坐标，按实际渲染尺寸整体缩放）──
export const M = 48;                                        // 左右边距
export const RAIL_Y = 70, RAIL_X0 = 64, RAIL_X1 = 1076;     // 状态轨占左侧，右侧留给章节标
export const RAIL_LABELS = ['待接单', '已接单', '服务中', '已完成', '已评价'];
export const WIN = { x: M, y: 128, w: 1400, h: 828, bar: 40 };
export const NOTE = { x: 1488, y: 128, w: 384, h: 828 };     // 注解栏
export const LEFT_CX = M + WIN.w / 2;                       // 左侧区域中线（手机壳居中用）
export const SUB_Y = 1018;                                  // 口播字幕基线
const PHONE = { sw: 374, sh: 810, bz: 9 };

const SANS = (w, s) => `${w} ${s}px "Noto Sans SC", sans-serif`;
const MONO = (w, s) => `${w} ${s}px "JetBrains Mono", "Noto Sans SC", monospace`;
const railX = i => RAIL_X0 + (RAIL_X1 - RAIL_X0) * i / 4;

export async function createFilm(canvas, FILM) {
  const { W, H } = stageSize();
  const ctx = setupCanvas(canvas, W, H);
  const S = W / 1920;

  // ── 文本工具 ──
  function txt(s, x, y, font, color, align = 'left') {
    ctx.font = font; ctx.fillStyle = color; ctx.textAlign = align; ctx.textBaseline = 'alphabetic';
    ctx.fillText(s, x, y);   // 文字检查由 render.mjs 注入的 fillText 钩子收集，引擎不自己记账
  }
  /** 混排：parts = [[text, font, color], ...]，按顺序横排；align 以整段宽度对齐 */
  function runs(parts, x, y, align = 'left') {
    let w = 0;
    for (const [s, f] of parts) { ctx.font = f; w += ctx.measureText(s).width; }
    let cx = align === 'right' ? x - w : align === 'center' ? x - w / 2 : x;
    for (const [s, f, c] of parts) { txt(s, cx, y, f, c); ctx.font = f; cx += ctx.measureText(s).width; }
  }
  /** 中文折行：按字断，行首不落收尾标点，行尾不留起始标点 */
  const NO_START = '，。、；：？！）」』】》';
  const NO_END = '（「『【《';
  function wrap(str, font, maxW) {
    ctx.font = font;
    const out = []; let cur = '';
    for (const ch of str) {
      if (ch === '\n') { out.push(cur); cur = ''; continue; }
      const over = ctx.measureText(cur + ch).width > maxW;
      if (over && cur && !NO_START.includes(ch) && !NO_END.includes(cur[cur.length - 1])) { out.push(cur); cur = ch; }
      else cur += ch;
    }
    if (cur) out.push(cur);
    return out;
  }
  const rr = (x, y, w, h, r) => { ctx.beginPath(); ctx.roundRect(x, y, w, h, r); };

  // ── 镜头预处理：相机关键帧补全（同 view 的后续镜头继承上一镜头的落点，保证只推不跳）──
  const shots = FILM.SHOTS.map(s => ({ ...s }));
  shots.forEach((s, i) => {
    const prev = shots[i - 1];
    if (s.cam) s.camKeys = s.cam;
    else if (prev && prev.view && prev.view === s.view && prev.camKeys) s.camKeys = [[s.t0, ...prev.camKeys[prev.camKeys.length - 1].slice(1)]];
    // 窗口镜头没写 cam 时补一条极缓常态推镜（1.0 → 1.025）：整镜不动会读成 PPT。
    // 手机帧不推 —— 屏幕只有 374 宽，任何推近都会裁掉左侧文字（brief 的既定偏差）。
    else if (s.kind === 'window') s.camKeys = [[s.t0, 1, 0.5, 0.5], [s.t1, 1.025, 0.5, 0.5]];
    else s.camKeys = [[s.t0, 1, 0.5, 0.5]];
    for (const side of ['left', 'right']) {
      const part = s[side];
      if (!part) continue;
      if (part.cam) part.camKeys = part.cam;
      else if (part.kind === 'window') part.camKeys = [[s.t0, 1, 0.5, 0.5], [s.t1, 1.03, 0.5, 0.5]];
      else part.camKeys = [[s.t0, 1, 0.5, 0.5]];
    }
    if (!s.enter) s.enter = (prev && prev.view && prev.view === s.view) ? 'cut' : 'spring';
  });
  /**
   * 相机关键帧：keys = [[t, zoom, fx, fy], ...]，逐帧线性插值后过 ease。
   * 不用 tween()：它的键是 [t, value, ease]，value 必须是数组字面量，与这里的三元组形状对不上。
   */
  function camAt(keys, t) {
    if (!keys || !keys.length) return [1, 0.5, 0.5];
    if (t <= keys[0][0]) return keys[0].slice(1);
    for (let i = 1; i < keys.length; i++) {
      const [t1, ...v1] = keys[i];
      if (t <= t1) {
        const [t0, ...v0] = keys[i - 1];
        const k = ease.inOutCubic(seg(t, t0, t1));
        return v0.map((a, j) => lerp(a, v1[j], k));
      }
    }
    return keys[keys.length - 1].slice(1);
  }

  // ── 常驻元素：订单状态轨 ──
  function drawRail(t) {
    const drawn = FILM.RAIL?.draw ? tween(t, FILM.RAIL.draw, ease.inOutCubic) : 1;
    const curF = clamp(springTo(t, FILM.RAIL?.keys || [[0, -1]], { freq: 2.2, damp: 0.9 }), -1, 4);
    const curI = Math.round(curF);

    ctx.lineCap = 'round'; ctx.lineWidth = 2;
    ctx.strokeStyle = C.track;
    ctx.beginPath(); ctx.moveTo(RAIL_X0, RAIL_Y); ctx.lineTo(lerp(RAIL_X0, RAIL_X1, drawn), RAIL_Y); ctx.stroke();
    if (curF > 0) {
      ctx.strokeStyle = C.ink;
      ctx.beginPath(); ctx.moveTo(RAIL_X0, RAIL_Y); ctx.lineTo(railX(Math.min(curF, 4)), RAIL_Y); ctx.stroke();
    }

    RAIL_LABELS.forEach((label, i) => {
      const pop = FILM.RAIL?.draw ? spring(t - (0.5 + i * 0.4), { freq: 3.0, damp: 0.7 }) : 1;
      if (pop <= 0) return;
      const x = railX(i), isCur = curI === i && curF > -0.5, reached = i < curF - 0.5;
      if (isCur) {
        ctx.fillStyle = C.accent; ctx.beginPath(); ctx.arc(x, RAIL_Y, 9 * pop, 0, Math.PI * 2); ctx.fill();
      } else if (reached) {
        ctx.fillStyle = C.ink; ctx.beginPath(); ctx.arc(x, RAIL_Y, 7 * pop, 0, Math.PI * 2); ctx.fill();
      } else {
        ctx.fillStyle = C.paper; ctx.beginPath(); ctx.arc(x, RAIL_Y, 6 * pop, 0, Math.PI * 2); ctx.fill();
        ctx.strokeStyle = C.track; ctx.beginPath(); ctx.arc(x, RAIL_Y, 6 * pop, 0, Math.PI * 2); ctx.stroke();
      }
      // 未达格用 dim 而不是 track 色：#D8D1C6 压在 #F2EEE7 上对比度约 1.3:1，21px 的字读不出来。
      const font = isCur ? SANS(700, 21) : SANS(500, 21);
      txt(label, x - 8, RAIL_Y + 36, font, isCur ? C.ink : reached ? C.sub : C.dim);
      if (isCur) {
        ctx.font = font;
        ctx.fillStyle = C.accent; ctx.fillRect(x - 8, RAIL_Y + 43, ctx.measureText(label).width, 2);
      }
    });

    // 预演：一枚强调色环沿五格走一遍，不点亮任何格（章节 1 用）
    for (const [p0, p1] of FILM.RAIL?.pulse || []) {
      if (t < p0 || t > p1) continue;
      const k = ease.inOutCubic(seg(t, p0, p1));
      const a = Math.min(seg(t, p0, p0 + 0.35), 1 - seg(t, p1 - 0.45, p1));
      const x = railX(k * 4);
      ctx.save(); ctx.globalAlpha = clamp(a);
      ctx.strokeStyle = C.accent; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.arc(x, RAIL_Y, 13, 0, Math.PI * 2); ctx.stroke();
      ctx.restore();
    }
  }

  const markParts = m => [[m.no, MONO(500, 17), C.sub], ['  ' + m.name, SANS(500, 17), C.sub]];
  function drawChapterMark(t) {
    const k = ease.inOutCubic(seg(t, 0, 0.5));
    if (FILM.PREV_CHAPTER && k < 1) {
      ctx.save(); ctx.globalAlpha = 1 - k; runs(markParts(FILM.PREV_CHAPTER), 1920 - M, RAIL_Y + 6, 'right'); ctx.restore();
    }
    if (FILM.CHAPTER) {
      ctx.save(); ctx.globalAlpha = FILM.PREV_CHAPTER ? k : 1; runs(markParts(FILM.CHAPTER), 1920 - M, RAIL_Y + 6, 'right'); ctx.restore();
    }
  }

  // ── 注解栏：这一步的规则、阈值、错误码 ──
  function drawNote(t, spec) {
    if (!spec) return;
    const x = NOTE.x, w = NOTE.w, t0 = spec.t0;
    const k = spring(t - t0, { freq: 2.4, damp: 0.85 });
    if (k <= 0) return;
    ctx.save();
    ctx.globalAlpha = clamp(k * 1.2);
    ctx.fillStyle = C.accent; ctx.fillRect(x, NOTE.y + 2, 44 * k, 3);

    const hl = wrap(spec.heading, SANS(700, 30), w);
    hl.forEach((ln, i) => txt(ln, x, NOTE.y + 62 + i * 40, SANS(700, 30), C.ink));
    let y = NOTE.y + 62 + hl.length * 40 + 18;

    (spec.rows || []).forEach(([label, value, hot], i) => {
      const rk = spring(t - (t0 + 0.3 + i * 0.09), { freq: 3.2, damp: 0.8 });
      if (rk <= 0) { y += 43; return; }
      const dy = (1 - rk) * 14;
      ctx.globalAlpha = clamp(rk * 1.2);
      txt(label, x, y + 26 + dy, SANS(400, 20), C.sub);
      txt(value, x + w, y + 26 + dy, MONO(500, 20), hot ? C.accent : C.ink, 'right');
      ctx.globalAlpha = clamp(k * 1.2);
      ctx.fillStyle = C.line; ctx.fillRect(x, y + 42, w, 1);
      y += 43;
    });

    if (spec.foot) {
      const fl = wrap(spec.foot, SANS(400, 18), w);
      const fy = NOTE.y + NOTE.h - (fl.length - 1) * 28;
      ctx.globalAlpha = clamp(k * 1.2);
      fl.forEach((ln, i) => txt(ln, x, fy + i * 28, SANS(400, 18), C.sub));
    }
    ctx.restore();
  }

  // ── 窗口内的镜头：只推不摇，焦点 (fx, fy) 是截图归一化坐标 ──
  function viewportMap(img, rect, zoom, fx, fy, fit = 'width') {
    const base = fit === 'cover' ? Math.max(rect.w / img.width, rect.h / img.height) : rect.w / img.width;
    const s = base * zoom, dw = img.width * s, dh = img.height * s;
    let ox = rect.x + rect.w / 2 - fx * dw;
    let oy = rect.y + rect.h / 2 - fy * dh;
    ox = Math.min(rect.x, Math.max(rect.x + rect.w - dw, ox));
    oy = Math.min(rect.y, Math.max(rect.y + rect.h - dh, oy));
    return { ox, oy, dw, dh };
  }
  function drawViewport(img, rect, zoom, fx, fy, fit, marks, t) {
    const m = viewportMap(img, rect, zoom, fx, fy, fit);
    ctx.save();
    ctx.beginPath(); ctx.rect(rect.x, rect.y, rect.w, rect.h); ctx.clip();
    ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(img, m.ox, m.oy, m.dw, m.dh);
    for (const mk of marks || []) {
      const k = spring(t - mk.t, { freq: 3.0, damp: 0.85 });
      if (k <= 0) continue;
      const x = m.ox + mk.x * m.dw, y = m.oy + mk.y * m.dh, w = mk.w * m.dw, h = mk.h * m.dh;
      ctx.save(); ctx.globalAlpha = clamp(k * 1.2);
      ctx.strokeStyle = C.accent; ctx.lineWidth = 2;
      rr(x, y, w, h, 6); ctx.stroke();
      if (mk.label) {
        ctx.font = SANS(500, 17);
        const tw = ctx.measureText(mk.label).width + 20;
        ctx.fillStyle = C.accent; rr(x, y - 30, tw, 24, 4); ctx.fill();
        txt(mk.label, x + 10, y - 12, SANS(500, 17), '#FFFFFF');
      }
      ctx.restore();
    }
    ctx.restore();
  }

  function drawWindow(lt, part, t, rect = WIN) {
    const img = images[part.img];
    if (!img) return;
    const k = part.enter === 'cut' ? 1 : spring(lt - (part.enterAt || 0), { freq: 2.2, damp: 0.85 });
    if (k <= 0) return;
    const bar = part.bar ?? rect.bar ?? WIN.bar;
    const [zoom, fx, fy] = camAt(part.camKeys, t);
    const sc = lerp(0.955, 1, k), cx = rect.x + rect.w / 2, cy = rect.y + rect.h / 2;
    ctx.save();
    ctx.translate(cx, cy); ctx.scale(sc, sc); ctx.translate(-cx, -cy);
    ctx.globalAlpha = clamp(k * 1.4);
    ctx.save();
    ctx.shadowColor = 'rgba(30,27,24,0.10)'; ctx.shadowBlur = 46; ctx.shadowOffsetY = 16;
    ctx.fillStyle = C.card; rr(rect.x, rect.y, rect.w, rect.h, 14); ctx.fill();
    ctx.restore();

    ctx.save(); rr(rect.x, rect.y, rect.w, rect.h, 14); ctx.clip();
    ctx.fillStyle = C.chrome; ctx.fillRect(rect.x, rect.y, rect.w, bar);
    ctx.fillStyle = C.line; ctx.fillRect(rect.x, rect.y + bar - 1, rect.w, 1);
    for (let i = 0; i < 3; i++) { ctx.fillStyle = C.track; ctx.beginPath(); ctx.arc(rect.x + 22 + i * 18, rect.y + bar / 2, 5, 0, Math.PI * 2); ctx.fill(); }
    if (part.route) txt(part.route, rect.x + 84, rect.y + bar / 2 + 5, MONO(400, 15), C.sub);
    drawViewport(img, { x: rect.x, y: rect.y + bar, w: rect.w, h: rect.h - bar }, zoom, fx, fy, part.fit, part.marks, t);
    ctx.restore();

    ctx.strokeStyle = C.line; ctx.lineWidth = 1;
    rr(rect.x + 0.5, rect.y + 0.5, rect.w - 1, rect.h - 1, 14); ctx.stroke();
    ctx.restore();
  }

  function drawPhone(lt, part, t, cx = LEFT_CX) {
    const img = images[part.img];
    if (!img) return;
    const k = part.enter === 'cut' ? 1 : spring(lt - (part.enterAt || 0), { freq: 2.2, damp: 0.85 });
    if (k <= 0) return;
    const shellW = PHONE.sw + PHONE.bz * 2, shellH = PHONE.sh + PHONE.bz * 2;
    const sx = cx - shellW / 2, sy = WIN.y + (WIN.h - shellH) / 2;
    const sc = lerp(0.955, 1, k), ccx = sx + shellW / 2, ccy = sy + shellH / 2;
    ctx.save();
    ctx.translate(ccx, ccy); ctx.scale(sc, sc); ctx.translate(-ccx, -ccy);
    ctx.globalAlpha = clamp(k * 1.4);
    ctx.save();
    ctx.shadowColor = 'rgba(30,27,24,0.14)'; ctx.shadowBlur = 46; ctx.shadowOffsetY = 16;
    ctx.fillStyle = C.bezel; rr(sx, sy, shellW, shellH, 46); ctx.fill();
    ctx.restore();
    const screen = { x: sx + PHONE.bz, y: sy + PHONE.bz, w: PHONE.sw, h: PHONE.sh };
    ctx.save(); rr(screen.x, screen.y, screen.w, screen.h, 38); ctx.clip();
    ctx.fillStyle = '#FFFFFF'; ctx.fillRect(screen.x, screen.y, screen.w, screen.h);
    // 手机帧不推镜：屏幕只有 374 宽，zoom 会裁掉左侧文字。
    drawViewport(img, screen, 1, 0.5, 0.5, 'width', part.marks, t);
    ctx.restore();
    ctx.restore();
  }

  // ── 舞台类镜头（纯图形，不放截图）──
  function drawHook(lt, p) {
    const k = spring(lt - (p.at ?? 0.9), { freq: 2.0, damp: 0.9 });
    if (k > 0) {
      ctx.save(); ctx.globalAlpha = clamp(k * 1.3);
      ctx.fillStyle = C.accent; ctx.fillRect(M, 486, 56 * k, 4);
      txt(p.title, M, 580 + (1 - k) * 16, SANS(700, 60), C.ink);
      ctx.restore();
    }
    const k2 = spring(lt - (p.at ?? 0.9) - 0.6, { freq: 2.4, damp: 0.9 });
    if (k2 > 0) { ctx.save(); ctx.globalAlpha = clamp(k2 * 1.3); txt(p.sub, M + 2, 632, SANS(500, 19), C.sub); ctx.restore(); }
  }

  function drawEnd(lt, p) {
    const t0 = p.at ?? 0.3;
    const k = spring(lt - t0, { freq: 1.8, damp: 0.95 });
    if (k > 0) {
      ctx.save(); ctx.globalAlpha = clamp(k * 1.3);
      ctx.fillStyle = C.accent; ctx.fillRect(M, 356, 56 * k, 4);
      txt(p.brand, M, 460 + (1 - k) * 16, SANS(700, 72), C.ink);
      ctx.restore();
    }
    const k2 = spring(lt - (t0 + 0.35), { freq: 2.2, damp: 0.9 });
    if (k2 > 0) { ctx.save(); ctx.globalAlpha = clamp(k2 * 1.3); txt(p.line, M + 2, 528 + (1 - k2) * 12, SANS(400, 34), C.ink); ctx.restore(); }

    p.stats.forEach(([v, label], i) => {
      const sk = spring(lt - (t0 + 0.8 + i * 0.12), { freq: 2.8, damp: 0.85 });
      if (sk <= 0) return;
      const x = M + i * 300;
      ctx.save(); ctx.globalAlpha = clamp(sk * 1.3);
      txt(v, x, 680 + (1 - sk) * 14, MONO(700, 44), C.ink);
      txt(label, x + 2, 716, SANS(400, 18), C.sub);
      ctx.restore();
    });

    const fk = spring(lt - (t0 + 1.5), { freq: 2.4, damp: 0.9 });
    if (fk > 0) {
      ctx.save(); ctx.globalAlpha = clamp(fk * 1.3);
      runs([[p.source, MONO(400, 16), C.dim], ['  ·  ' + p.baseline, SANS(400, 16), C.dim]], M + 2, 800);
      p.foot.forEach((ln, i) => txt(ln, M + 2, 840 + i * 28, SANS(400, 18), C.sub));
      ctx.restore();
    }
  }

  /** 权重条：六项一起算，合计必须为 1.00（注解层，不是产品界面） */
  function drawBars(lt, p) {
    const x0 = WIN.x + 8, y0 = WIN.y + 30, rowH = 74, barX = x0 + 190, barMax = 620;
    const k0 = spring(lt - (p.at ?? 0.2), { freq: 2.2, damp: 0.85 });
    if (k0 <= 0) return;
    ctx.save(); ctx.globalAlpha = clamp(k0 * 1.2);
    txt(p.title, x0, y0 + 24, SANS(700, 30), C.ink);
    ctx.fillStyle = C.accent; ctx.fillRect(x0, y0 + 44, 44 * k0, 3);
    ctx.restore();

    const maxV = Math.max(...p.rows.map(r => r[1]));
    let sum = 0;
    p.rows.forEach(([label, value], i) => {
      const k = spring(lt - ((p.at ?? 0.2) + 0.45 + i * 0.28), { freq: 2.6, damp: 0.8 });
      sum += value;
      if (k <= 0) return;
      const y = y0 + 100 + i * rowH, w = barMax * (value / maxV) * k;
      ctx.save(); ctx.globalAlpha = clamp(k * 1.2);
      txt(label, x0, y + 30, SANS(500, 24), C.ink);
      ctx.fillStyle = C.track; rr(barX, y + 10, barMax, 26, 6); ctx.fill();
      ctx.fillStyle = i === p.hot ? C.accent : C.ink; rr(barX, y + 10, Math.max(w, 2), 26, 6); ctx.fill();
      txt((value * 100).toFixed(0) + '%', barX + barMax + 24, y + 30, MONO(500, 24), C.ink);
      ctx.restore();
    });

    const kt = spring(lt - ((p.at ?? 0.2) + 0.45 + p.rows.length * 0.28 + 0.3), { freq: 2.4, damp: 0.85 });
    if (kt > 0) {
      const y = y0 + 100 + p.rows.length * rowH + 26;
      ctx.save(); ctx.globalAlpha = clamp(kt * 1.2);
      ctx.fillStyle = C.line; ctx.fillRect(x0, y - 26, barMax + 240, 1);
      txt('合计', x0, y + 16, SANS(700, 26), C.ink);
      txt(sum.toFixed(2), barX + barMax + 24, y + 16, MONO(700, 26), C.accent);
      ctx.restore();
    }
  }

  /** 证据卡：把真实响应原文摆出来（不是产品界面，是注解层） */
  function drawCard(lt, p) {
    const k = spring(lt - (p.at ?? 0.3), { freq: 2.2, damp: 0.85 });
    if (k <= 0) return;
    const w = 1120, h = 380, x = WIN.x + (WIN.w - w) / 2, y = WIN.y + (WIN.h - h) / 2;
    const sc = lerp(0.955, 1, k), cx = x + w / 2, cy = y + h / 2;
    ctx.save();
    ctx.translate(cx, cy); ctx.scale(sc, sc); ctx.translate(-cx, -cy);
    ctx.globalAlpha = clamp(k * 1.3);
    ctx.save();
    ctx.shadowColor = 'rgba(30,27,24,0.10)'; ctx.shadowBlur = 46; ctx.shadowOffsetY = 16;
    ctx.fillStyle = C.card; rr(x, y, w, h, 14); ctx.fill();
    ctx.restore();
    ctx.strokeStyle = C.line; ctx.lineWidth = 1; rr(x + 0.5, y + 0.5, w - 1, h - 1, 14); ctx.stroke();
    ctx.fillStyle = C.accent; ctx.fillRect(x + 40, y + 44, 44 * k, 3);
    txt(p.heading, x + 40, y + 96, SANS(700, 30), C.ink);
    p.lines.forEach(([s, mono], i) => {
      const lk = spring(lt - ((p.at ?? 0.3) + 0.35 + i * 0.12), { freq: 3.0, damp: 0.85 });
      if (lk <= 0) return;
      ctx.globalAlpha = clamp(lk * 1.2);
      txt(s, x + 40, y + 158 + i * 46, mono ? MONO(500, 22) : SANS(400, 22), mono ? C.ink : C.sub);
    });
    ctx.restore();
  }

  function drawShot(s, t) {
    const lt = t - s.t0;
    if (s.kind === 'stage') {
      if (s.stage === 'hook') drawHook(lt, s);
      else if (s.stage === 'end') drawEnd(lt, s);
      else if (s.stage === 'bars') drawBars(lt, s);
      else if (s.stage === 'card') drawCard(lt, s);
      return;
    }
    // 错误态：窗口横向抖一次（衰减振荡，只在水平方向）
    const dx = (s.shake || []).reduce((v, h) => { const d = t - h; return d >= 0 && d < 0.5 ? v + Math.sin(d * 38) * Math.exp(-d / 0.12) * 5 : v; }, 0);
    ctx.save(); ctx.translate(dx, 0);
    if (s.kind === 'window') drawWindow(lt, s, t);
    else if (s.kind === 'phone') drawPhone(lt, s, t);
    else if (s.kind === 'dual') {
      if (s.left?.kind === 'phone') drawPhone(lt, { ...s.left, enterAt: 0 }, t, WIN.x + 200);
      else drawWindow(lt, { ...s.left, enterAt: 0 }, t, { x: WIN.x, y: WIN.y, w: 396, h: WIN.h, bar: 40 });
      if (s.right?.kind === 'phone') drawPhone(lt, { ...s.right, enterAt: 0.12 }, t, WIN.x + WIN.w - 200);
      else drawWindow(lt, { ...s.right, enterAt: 0.12 }, t, { x: WIN.x + 428, y: WIN.y, w: WIN.w - 428, h: WIN.h, bar: 40 });
    }
    ctx.restore();
  }

  function drawSub(t, shot) {
    if (shot?.kind === 'stage' && shot.stage === 'end') return;   // 落版不挂字幕：品牌行与最后一句口播同文
    const segs = FILM.NARRATION?.segments || [];
    let cur = null;
    for (const s of segs) if (t >= s.start - 0.12 && t <= s.end + 0.35) cur = s;
    if (!cur) return;
    const k = spring(t - (cur.start - 0.12), { freq: 3.0, damp: 0.85 });
    const out = 1 - seg(t, cur.end + 0.15, cur.end + 0.35);
    ctx.save(); ctx.globalAlpha = clamp(k * 1.3) * out;
    txt(cur.text, 960, SUB_Y + (1 - k) * 10, SANS(400, 30), C.ink, 'center');
    ctx.restore();
  }

  // ── 图片与字体：READY 前全部解码完成 ──
  const names = [...new Set(shots.flatMap(s => [s.img, s.left?.img, s.right?.img]).filter(Boolean))];
  const images = {};
  await Promise.all(names.map(async n => { images[n] = await loadImage(`shots/${n}.png`); }));
  const SAMPLE = '银龄伴诊跟一单走完全程下单接单打卡评价节点顺序不可回退直线距离0123456789';
  await Promise.all([
    document.fonts.load('400 20px "Noto Sans SC"', SAMPLE),
    document.fonts.load('500 20px "Noto Sans SC"', SAMPLE),
    document.fonts.load('700 20px "Noto Sans SC"', SAMPLE),
    document.fonts.load('400 20px "JetBrains Mono"', 'CH 05 0123456789 > /'),
    document.fonts.load('500 20px "JetBrains Mono"', 'CH 05 0123456789 > /'),
    document.fonts.load('700 20px "JetBrains Mono"', 'CH 05 0123456789 > /')
  ]);
  await document.fonts.ready;

  function render(t) {
    ctx.save();
    ctx.fillStyle = C.paper; ctx.fillRect(0, 0, W, H);
    ctx.scale(S, S);
    drawRail(t);
    drawChapterMark(t);
    const shot = shots.find(s => t >= s.t0 && t < s.t1) || shots[shots.length - 1];
    drawShot(shot, t);
    drawNote(t, shot.note ? { ...shot.note, t0: shot.note.t ?? shot.t0 + 0.45 } : null);
    drawSub(t, shot);
    ctx.restore();
  }

  return { render, DUR: FILM.DUR };
}
