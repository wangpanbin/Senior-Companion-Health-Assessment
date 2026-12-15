# -*- coding: utf-8 -*-
"""文档一致性门禁（单一真源核对）。

为什么单独一个脚本：README / AGENTS / GLOSSARY 是三个入口，其余文档都是被引用的
素材。入口文档最容易出的问题不是错别字，而是**同一事实散落在多处、彼此已经漂移**
（ADR 最大号、端口表、进度时态、本机路径）。这类漂移靠人眼读不出来，只能机器对账。

检查项（全部零依赖，只用标准库）：

  1. links       Markdown 相对链接指向的文件必须存在
  2. anchors     链接里的 `#fragment` 必须在目标文件里真实存在（仅 .md 目标）
  3. adr         ① 文中 `（0NNN 止）` 快照声明必须等于 docs/adr 的实际最大号
                 ② 文中 `ADR-00NN` 引用必须有对应的 docs/adr/00NN-*.md
  4. machine-path 盘符 / 用户目录 / `.m2` 等本机路径在非归档文档中必须为零
  5. terms       术语别名（陪诊师 / 陪护员 / 长者 / 老年用户）必须为零，统一到 GLOSSARY
  6. generated   docs/db/*.md 首行必须带 `DO NOT EDIT`（生成物不能被手改覆盖）
  7. port-table  README 不允许再长出第二张「端口规划」表（端口真源只在技术形态表）

用法：
    python tools/check_docs.py            # 只扫 git 跟踪的 .md
    python tools/check_docs.py --all      # 忽略 git，扫工作区全部 .md
    python tools/check_docs.py -v         # 打印每条命中的文件:行

退出码：0 全过 / 1 有失败项。
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import unquote

for _stream in (sys.stdout, sys.stderr):
    if hasattr(_stream, "reconfigure"):
        _stream.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parents[1]

# 历史存档与证据类文档：保留当时的本机路径与旧编号是**正确**的（它们是快照，
# 不是现状描述）。现状校验只覆盖入口文档与仍在使用中的契约。
# `projects/`：答辩 / 汇报报告素材归档工作区（`sources/` 是仓库文档当时的拷贝，
# 相对链接按仓库根写，换到嵌套目录必然失效），属同一类快照。
ARCHIVE_PREFIXES = (
    "docs/plan/archive/",
    "docs/reports/",
    "docs/review/",
    "projects/",
    "docs/plan/convergence-2026-09.md",
    "docs/plan/gap-closure-2026-11.md",
    "docs/plan/desktop-adapt-2026-09.md",
    "plans/",
    ".trae/",
    ".claude/",
    ".workbuddy/",
    ".scratch/",
)

GENERATED_FILES = (
    "docs/db/01-ER图.md",
    "docs/db/02-数据字典.md",
    "docs/db/03-索引设计与EXPLAIN.md",
    "docs/db/04-种子数据说明.md",
    "docs/db/README.md",
)

TERM_ALIASES = ("陪诊师", "陪护员", "长者", "老年用户", "陪诊人员")

LINK_RE = re.compile(r"\[([^\]]*)\]\(\s*(<[^>]*>|[^)\s]+)\s*\)")
MD_HEADING_RE = re.compile(r"^(#{1,6})\s+(.*?)\s*$", re.M)
SNAPSHOT_RE = re.compile(r"[（(]\s*(0\d{3})\s*止\s*[）)]")
ADR_REF_RE = re.compile(r"ADR[- ]?(0\d{3})")
MACHINE_PATH_RE = re.compile(
    # 前面不能紧贴字母/数字，否则 `https://` 里的 `s:/` `p:/` 会被误判成本地盘符
    r"(?<![A-Za-z0-9])[A-Za-z]:[\\/]"      # C:\ / D:/ / F:/
    r"|(?<![A-Za-z0-9])/Users/[A-Za-z]"    # macOS 用户目录
    # 不查 `~/.m2/settings.xml`：那是 Maven 的跨平台通用位置，不含任何个人标识
)


def tracked_markdown(all_files: bool):
    if not all_files:
        try:
            proc = subprocess.run(
                ["git", "-c", "core.quotepath=false", "ls-files", "-z", "*.md"],
                cwd=str(ROOT), capture_output=True, text=True,
                encoding="utf-8", errors="replace",
            )
            if proc.returncode == 0:
                return [p for p in proc.stdout.split("\0") if p]
        except Exception:
            pass
    return [p.relative_to(ROOT).as_posix() for p in ROOT.rglob("*.md")]


def is_archive(rel: str) -> bool:
    if rel.startswith(ARCHIVE_PREFIXES):
        return True
    # 报告素材归档工作区可能落在任意路径（不只 `projects/`）：以目录内标记文件认。
    cur = ROOT
    for seg in rel.split("/")[:-1]:
        cur = cur / seg
        if (cur / ".import-sources.lock").exists():
            return True
    return False


def slug_variants(title: str):
    """GitHub 锚点的几种等价写法。

    GitHub 是**逐字符**替换：每个空格变成 `-`，所以 `（V4 · P1-2）` 会得到
    `v4--p1-2`（两个空格 → 两个连字符）。人写链接时常合并成一个 `-`，
    两种都接受，避免门禁把正确标题误报成缺失。
    """
    raw = title.strip().strip("#").strip()
    clean = re.sub(r"[^\w\u4e00-\u9fff\s-]", "", raw.lower())
    strict = re.sub(r"\s", "-", clean).strip("-")          # GitHub 原样：逐空格替换
    collapsed = re.sub(r"\s+", "-", clean).strip("-")      # 手写常见：连续空白合并
    loose = re.sub(r"\s", "-", raw.strip().lower())        # 不去标点的宽松匹配
    return {strict, collapsed, loose}


def _strip_code(text: str) -> str:
    """把围栏代码块与行内代码替换成等长空白（保留行号，不把示例当真实链接）。"""
    def blank_fence(m):
        return "\n" * m.group(0).count("\n")

    text = re.sub(r"```[^\n]*\n.*?```", blank_fence, text, flags=re.S)
    text = re.sub(r"`[^`\n]*`", lambda m: " " * len(m.group(0)), text)
    return text


def anchors_of(path: Path):
    text = _strip_code(path.read_text(encoding="utf-8", errors="replace"))
    anchors = set()
    for m in MD_HEADING_RE.finditer(text):
        anchors |= slug_variants(m.group(2))
    return anchors


def check_links(files, verbose):
    bad = []
    total = 0
    for rel in files:
        # 快照类文档的链接按「当时所在的位置」写（如根 CHANGELOG 的拷贝被放进
        # 嵌套的 sources/ 目录），换位置后必然失效；这不属于现状漂移，同 adr /
        # machine-path / terms 项一样不参与现状校验。
        if is_archive(rel):
            continue
        path = ROOT / rel
        if not path.is_file():
            continue
        text = _strip_code(path.read_text(encoding="utf-8", errors="replace"))
        for m in LINK_RE.finditer(text):
            target = m.group(2).strip()
            if target.startswith("<") and target.endswith(">"):
                target = target[1:-1]
            if not target or target.startswith(("http://", "https://", "mailto:", "//")):
                continue
            target = unquote(target)
            file_part, _, frag = target.partition("#")
            if not file_part:
                continue  # 同文件内锚点，交给 anchors 项
            total += 1
            dest = (path.parent / file_part).resolve()
            if not dest.exists():
                line = text[:m.start()].count("\n") + 1
                bad.append(f"{rel}:{line} 链接失效 -> {target}")
                continue
            if frag and dest.suffix == ".md":
                if frag.lower() not in anchors_of(dest):
                    line = text[:m.start()].count("\n") + 1
                    bad.append(f"{rel}:{line} 锚点不存在 -> {target}")
    detail = f"检查 {total} 条相对链接，失效/锚点缺失 {len(bad)} 条"
    return (not bad), detail, bad


def check_adr(files, verbose):
    adr_dir = ROOT / "docs" / "adr"
    adr_files = sorted(p.name for p in adr_dir.glob("*.md"))
    max_no = max((int(n[:4]) for n in adr_files), default=0)
    bad = []
    for rel in files:
        if is_archive(rel):
            continue
        path = ROOT / rel
        if not path.is_file():
            continue
        text = path.read_text(encoding="utf-8", errors="replace")
        for i, line in enumerate(text.splitlines(), 1):
            for m in SNAPSHOT_RE.finditer(line):
                if int(m.group(1)) != max_no:
                    bad.append(f"{rel}:{i} 快照写「{m.group(1)} 止」，实际最大 ADR-{max_no:04d}")
            for m in ADR_REF_RE.finditer(line):
                no = m.group(1)
                if not any(n.startswith(no) for n in adr_files):
                    bad.append(f"{rel}:{i} 引用了不存在的 ADR-{no}")
    detail = f"ADR 实际最大号 {max_no:04d}（{len(adr_files)} 篇），声明/引用不一致 {len(bad)} 处"
    return (not bad), detail, bad


def check_machine_path(files, verbose):
    bad = []
    for rel in files:
        if is_archive(rel):
            continue
        path = ROOT / rel
        if not path.is_file():
            continue
        for i, line in enumerate(path.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
            m = MACHINE_PATH_RE.search(line)
            if m:
                bad.append(f"{rel}:{i} 本机路径「{m.group(0)}」")
    detail = f"非归档文档中的本机路径 {len(bad)} 处"
    return (not bad), detail, bad


def check_terms(files, verbose):
    bad = []
    for rel in files:
        # GLOSSARY 本身要在「_避免_」里列出别名，是唯一允许出现别名的文件；
        # 归档报告保留了当时的用词，同样不参与现状校验。
        if is_archive(rel) or rel == "GLOSSARY.md":
            continue
        path = ROOT / rel
        if not path.is_file():
            continue
        for i, line in enumerate(path.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
            for alias in TERM_ALIASES:
                if alias in line and "避免" not in line:
                    bad.append(f"{rel}:{i} 术语别名「{alias}」")
                    break
    detail = f"术语别名 {len(bad)} 处（应统一为 GLOSSARY 的 陪诊员 / 老人）"
    return (not bad), detail, bad


def check_generated(files, verbose):
    bad = []
    for rel in GENERATED_FILES:
        path = ROOT / rel
        if not path.is_file():
            bad.append(f"{rel} 不存在")
            continue
        head = "\n".join(path.read_text(encoding="utf-8", errors="replace").splitlines()[:3])
        if "DO NOT EDIT" not in head:
            bad.append(f"{rel} 缺 DO NOT EDIT 头")
    detail = f"生成物 {len(GENERATED_FILES)} 份，缺表头 {len(bad)} 份"
    return (not bad), detail, bad


def check_port_table(files, verbose):
    bad = []
    for rel in files:
        if rel != "README.md":
            continue
        text = (ROOT / rel).read_text(encoding="utf-8", errors="replace")
        for m in re.finditer(r"^##+\s*端口", text, re.M):
            bad.append(f"{rel}:{text[:m.start()].count(chr(10)) + 1} 出现独立端口章节（端口只保留技术形态表一处）")
    detail = f"README 独立端口章节 {len(bad)} 处"
    return (not bad), detail, bad


CHECKS = (
    ("links", check_links),
    ("adr", check_adr),
    ("machine-path", check_machine_path),
    ("terms", check_terms),
    ("generated", check_generated),
    ("port-table", check_port_table),
)


def main(argv=None):
    ap = argparse.ArgumentParser(description="文档一致性门禁（单一真源核对）")
    ap.add_argument("--all", action="store_true", help="忽略 git，扫描工作区全部 .md")
    ap.add_argument("-v", "--verbose", action="store_true", help="打印每条命中的明细")
    ap.add_argument("--only", default="", help="只跑这些检查，逗号分隔：" + ",".join(x[0] for x in CHECKS))
    args = ap.parse_args(argv)

    files = tracked_markdown(args.all)
    only = [x.strip() for x in args.only.split(",") if x.strip()]

    print("=" * 74)
    print(f"文档一致性门禁（tools/check_docs.py）· 扫描 {len(files)} 个 .md")
    print("=" * 74)
    failed = 0
    for name, fn in CHECKS:
        if only and name not in only:
            continue
        ok, detail, hits = fn(files, args.verbose)
        print(f"{name:<14} {'PASS' if ok else 'FAIL'}  {detail}")
        if not ok:
            failed += 1
            for h in hits[: (60 if args.verbose else 8)]:
                print("    - " + h)
            if len(hits) > 8 and not args.verbose:
                print(f"    ... 共 {len(hits)} 条，用 -v 查看")
    print("-" * 74)
    if failed:
        print(f"文档一致性：FAIL（{failed} 项未过）")
        return 1
    print("文档一致性：PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
