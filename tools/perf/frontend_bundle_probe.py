# -*- coding: utf-8 -*-
"""前端首屏产物探针（零依赖，可在 CI 里跑）

只回答一个问题：**用户打开首页，浏览器必须下载多少 JS？**

口径
----
`首屏 JS` = `dist/index.html` 里 `<script type="module">` 指向的入口 chunk
           + 所有 `<link rel="modulepreload">` 指向的 chunk。
这不是猜测：Vite 在构建时就把「入口的静态 import 闭包」写进了这两个位置 ——
静态 import 的模块进 modulepreload，`() => import()` 的模块不进。
所以这个数字**恰好等于「首屏必须拿到的 JS」**，且与网络无关、可重复、可做门禁。

两项都记：raw（磁盘体积）与 gzip（真实传输量）。手机上更重要的是 gzip。

用法
----
    python tools/perf/frontend_bundle_probe.py                       # 读现有 dist
    python tools/perf/frontend_bundle_probe.py --build               # 先 pnpm build 再量
    python tools/perf/frontend_bundle_probe.py --baseline tools/perf/frontend-baseline.json
    python tools/perf/frontend_bundle_probe.py --check tools/perf/frontend-baseline.json
        ↑ 与基线比：首屏 JS（gzip）回退超过 --tolerance 就退出码 1，供 gate_check 调用

不做浏览器实测（FCP / TTI）的理由：本机没装 Playwright 浏览器，且这两项受机器
负载影响大、不适合作门禁。产物体积是确定性的，适合做门禁；浏览器实测留给人工。
"""

from __future__ import annotations

import argparse
import gzip
import io
import json
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
DIST = os.path.join(ROOT, "frontend", "dist")
INDEX_HTML = os.path.join(DIST, "index.html")

_SCRIPT_RE = re.compile(r'<script[^>]+src="([^"]+\.js)"', re.IGNORECASE)
_PRELOAD_RE = re.compile(r'<link[^>]+rel="modulepreload"[^>]+href="([^"]+\.js)"', re.IGNORECASE)
_CSS_RE = re.compile(r'<link[^>]+rel="stylesheet"[^>]+href="([^"]+\.css)"', re.IGNORECASE)


def gz_size(path: str) -> int:
    with open(path, "rb") as fh:
        raw = fh.read()
    buf = io.BytesIO()
    # mtime=0：让同一份内容每次得到同一体积，门禁才不会随机抖
    with gzip.GzipFile(fileobj=buf, mode="wb", compresslevel=9, mtime=0) as gz:
        gz.write(raw)
    return len(buf.getvalue())


def measure() -> dict:
    if not os.path.exists(INDEX_HTML):
        raise SystemExit("[FATAL] 没有 %s —— 先跑 `pnpm run build`（或用 --build）" % INDEX_HTML)
    with open(INDEX_HTML, "r", encoding="utf-8") as fh:
        html = fh.read()

    def resolve(href: str) -> str:
        return os.path.join(DIST, href.lstrip("/").replace("/", os.sep))

    entry = [resolve(h) for h in _SCRIPT_RE.findall(html)]
    preload = [resolve(h) for h in _PRELOAD_RE.findall(html)]
    css = [resolve(h) for h in _CSS_RE.findall(html)]

    def bundle(paths):
        items = []
        for p in paths:
            if not os.path.exists(p):
                continue
            items.append({
                "file": os.path.basename(p),
                "raw_bytes": os.path.getsize(p),
                "gzip_bytes": gz_size(p),
            })
        return {
            "files": items,
            "raw_bytes": sum(i["raw_bytes"] for i in items),
            "gzip_bytes": sum(i["gzip_bytes"] for i in items),
        }

    all_chunks = []
    assets = os.path.join(DIST, "assets")
    if os.path.isdir(assets):
        for name in sorted(os.listdir(assets)):
            path = os.path.join(assets, name)
            if name.endswith(".js") and os.path.isfile(path):
                all_chunks.append({
                    "file": name,
                    "raw_bytes": os.path.getsize(path),
                    "gzip_bytes": gz_size(path),
                })
    all_chunks.sort(key=lambda c: c["raw_bytes"], reverse=True)

    js = bundle(entry + preload)
    js["entry_files"] = [os.path.basename(p) for p in entry]
    js["preload_files"] = [os.path.basename(p) for p in preload]
    return {
        "dist": DIST,
        "first_screen_js": js,
        "first_screen_css": bundle(css),
        "chunk_count": len(all_chunks),
        "total_js_raw_bytes": sum(c["raw_bytes"] for c in all_chunks),
        "top_chunks": all_chunks[:8],
    }


def kb(n: int) -> str:
    return "%.1f" % (n / 1024.0)


def build() -> None:
    print("== pnpm run build ==")
    cmd = ["pnpm.cmd" if os.name == "nt" else "pnpm", "run", "build"]
    out = subprocess.run(cmd, cwd=os.path.join(ROOT, "frontend"))
    if out.returncode != 0:
        raise SystemExit("[FATAL] pnpm run build 失败（退出码 %d）" % out.returncode)


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser(description="前端首屏产物探针（零依赖）")
    ap.add_argument("--build", action="store_true", help="先跑 pnpm run build")
    ap.add_argument("--baseline", help="把当前结果写成基线 JSON")
    ap.add_argument("--check", help="与基线 JSON 比对，回退超阈值即退出码 1")
    ap.add_argument("--tolerance", type=float, default=0.02,
                    help="允许的回退比例，默认 0.02（2%%）")
    ap.add_argument("--json", help="把当前结果写到该路径")
    args = ap.parse_args(argv)

    if args.build:
        build()

    now = measure()
    fs = now["first_screen_js"]
    css = now["first_screen_css"]

    print("== 首屏产物 ==")
    print("  入口   %s" % ", ".join(fs["entry_files"]))
    print("  预载   %s" % (", ".join(fs["preload_files"]) or "（无）"))
    for item in fs["files"]:
        print("    %-42s raw %9s KB  gzip %8s KB" % (
            item["file"], kb(item["raw_bytes"]), kb(item["gzip_bytes"])))
    print("  ---- 首屏 JS 合计：raw %s KB / gzip %s KB（%d 个文件）" % (
        kb(fs["raw_bytes"]), kb(fs["gzip_bytes"]), len(fs["files"])))
    print("  ---- 首屏 CSS 合计：raw %s KB / gzip %s KB" % (
        kb(css["raw_bytes"]), kb(css["gzip_bytes"])))
    print("  全部 JS chunk %d 个，raw 合计 %s KB" % (now["chunk_count"], kb(now["total_js_raw_bytes"])))
    print("  最大的 5 个 chunk：")
    for c in now["top_chunks"][:5]:
        print("    %-42s raw %9s KB  gzip %8s KB" % (c["file"], kb(c["raw_bytes"]), kb(c["gzip_bytes"])))

    if args.json:
        with open(args.json, "w", encoding="utf-8", newline="\n") as fh:
            json.dump(now, fh, ensure_ascii=False, indent=2)

    if args.baseline:
        with open(args.baseline, "w", encoding="utf-8", newline="\n") as fh:
            json.dump(now, fh, ensure_ascii=False, indent=2)
        print("\n  基线已写入 %s" % args.baseline)

    if args.check:
        return check(now, args.check, args.tolerance)
    return 0


def check(now: dict, baseline_path: str, tolerance: float) -> int:
    if not os.path.exists(baseline_path):
        print("[SKIP] 没有基线 %s" % baseline_path)
        return 0
    with open(baseline_path, "r", encoding="utf-8") as fh:
        base = json.load(fh)
    base_gz = base["first_screen_js"]["gzip_bytes"]
    now_gz = now["first_screen_js"]["gzip_bytes"]
    allowed = int(base_gz * (1.0 + tolerance))
    print("\n== 首屏 JS 门禁 ==")
    print("  基线 gzip %s KB → 当前 %s KB（允许上限 %s KB）" % (
        kb(base_gz), kb(now_gz), kb(allowed)))
    if now_gz > allowed:
        print("  [FAIL] 首屏 JS 回退超过 %.0f%%：多了 %s KB" % (
            tolerance * 100, kb(now_gz - base_gz)))
        return 1
    print("  [PASS] 首屏 JS 未回退")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
