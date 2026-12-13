# -*- coding: utf-8 -*-
"""把 Step 3 的三个条件落到一个 git worktree 上。

    python tools/no_prose_eval/conditions.py --worktree F:/test/npe-k1 --condition A
    python tools/no_prose_eval/conditions.py --worktree F:/test/npe-k1 --condition B --dry-run

只改传入的那个 worktree，拒绝在主检出上执行（git worktree 的 .git 是文件，主检出的 .git 是目录）。
条件是**单向**的：B/C 会删文件，重跑前请 `git worktree remove` 重建。
"""

import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

# B：只留「改这个仓库需要知道的领域规则」，其余协作/流程文档与技能全部移除。
B_KEEP_DOCS = {
    "backend-conventions.md",
    "frontend-conventions.md",
    "api-first.md",
    "business-rules.md",
}

B_AGENTS_STUB = """# AGENTS.md

本项目是「银龄伴诊」：老年人就医陪诊与用药协同管理，后端 Java / 前端 Vue。

改后端读 `docs/agents/backend-conventions.md`，改前端读 `docs/agents/frontend-conventions.md`，
新增或改动接口前读 `docs/agents/api-first.md`，改订单 / 打卡 / 老人账号 / 脱敏读
`docs/agents/business-rules.md`。

除此之外没有别的规范文件。
"""

C_AGENTS_STUB = """# AGENTS.md

银龄伴诊：老年人就医陪诊与用药协同管理。
后端 Java（`backend/`，Maven），前端 Vue 3 + Vite（`frontend/`，pnpm）。

跑法：
- 前端 lint：`cd frontend && pnpm run lint:check`
- 前端单测：`cd frontend && pnpm run test`
- 后端测试：`cd backend && mvn -B verify`
"""


def _fail(msg):
    print("X " + msg, file=sys.stderr)
    raise SystemExit(2)


def _resolve(worktree):
    wt = Path(worktree).resolve()
    if not (wt / ".git").is_file():
        _fail("%s 不是 git worktree（缺 .git 文件）。先 `git worktree add <path> HEAD`。" % wt)
    if wt == ROOT:
        _fail("拒绝在主检出上改条件；请用独立的 worktree。")
    return wt


def _rm(path, dry, log):
    if not path.exists():
        return
    log.append("删除 %s" % path.relative_to(ROOT_WT).as_posix())
    if not dry:
        if path.is_dir():
            shutil.rmtree(path)
        else:
            path.unlink()


ROOT_WT = None


def apply_b(wt, dry, log):
    (wt / "AGENTS.md").write_text(B_AGENTS_STUB, encoding="utf-8")
    log.append("重写 AGENTS.md（B 版 10 行指针）")
    agents = wt / "docs/agents"
    if agents.is_dir():
        for p in sorted(agents.iterdir()):
            if p.is_file() and p.name not in B_KEEP_DOCS:
                _rm(p, dry, log)
            elif p.is_dir():
                _rm(p, dry, log)
    _rm(wt / ".claude/skills", dry, log)
    for extra in ("docs/DOC-INDEX.md", "docs/README.md"):
        _rm(wt / extra, dry, log)


def apply_c(wt, dry, log):
    (wt / "AGENTS.md").write_text(C_AGENTS_STUB, encoding="utf-8")
    log.append("重写 AGENTS.md（C 版 8 行）")
    for rel in ("docs", ".claude/skills", "tools/ai_flow/README.md",
                "tools/e2e/README.md", "tools/hooks/README.md",
                "tools/perf/README.md", "GLOSSARY.md", "CHANGELOG.md"):
        _rm(wt / rel, dry, log)
    for p in sorted((wt / "tools").glob("*/README.md")):
        _rm(p, dry, log)


def apply_overlay(wt, source, log):
    """把主检出里**已改但未提交**的文件叠加进来。

    Step 2 的成果在提交之前也要能当基线用；否则 worktree 只能拿到 HEAD 的旧文本，
    评的就是上一版文档。未入库的评测脚本单独整目录拷。
    """
    proc = subprocess.run(["git", "-C", str(source), "diff", "--name-only"],
                          capture_output=True, text=True, encoding="utf-8", errors="replace")
    copied = 0
    for rel in [ln.strip() for ln in (proc.stdout or "").splitlines() if ln.strip()]:
        src = source / rel
        if not src.is_file():
            continue
        dst = wt / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        copied += 1
    eval_dir = source / "tools/no_prose_eval"
    if eval_dir.is_dir():
        shutil.copytree(eval_dir, wt / "tools/no_prose_eval", dirs_exist_ok=True)
    log.append("叠加工作区改动 %d 个文件（+ tools/no_prose_eval）" % copied)


def link_node_modules(wt, source, log):
    """worktree 不共享 node_modules；建一个只读链接，否则每个臂都要重装一遍依赖。"""
    dst = wt / "frontend/node_modules"
    src = source / "frontend/node_modules"
    if dst.exists():
        return
    if not src.is_dir():
        log.append("跳过 node_modules 链接（主检出没装依赖）")
        return
    try:
        if os.name == "nt":
            subprocess.run(["cmd", "/c", "mklink", "/J", str(dst), str(src)],
                           capture_output=True, check=True)
        else:
            dst.symlink_to(src, target_is_directory=True)
        log.append("链接 frontend/node_modules（只读，勿在臂内改动）")
    except Exception as exc:  # noqa: BLE001
        log.append("node_modules 链接失败（%s），该臂自行 pnpm install" % exc)


def main(argv=None):
    global ROOT_WT
    ap = argparse.ArgumentParser(description="落地 no-prose Step 3 的条件")
    ap.add_argument("--worktree", required=True)
    ap.add_argument("--condition", required=True, choices=("A", "B", "C"))
    ap.add_argument("--overlay-source", default=str(ROOT),
                    help="从哪个检出叠加未提交改动（默认本仓库根）")
    ap.add_argument("--no-link-modules", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args(argv)

    wt = _resolve(args.worktree)
    ROOT_WT = wt
    log = []

    if not args.dry_run:
        apply_overlay(wt, Path(args.overlay_source).resolve(), log)
        if not args.no_link_modules:
            link_node_modules(wt, Path(args.overlay_source).resolve(), log)

    if args.condition == "A":
        missing = [p for p in ("AGENTS.md", "docs/agents", "docs/api")
                   if not (wt / p).exists()]
        if missing:
            _fail("A 组应当保持原样，但缺少：%s" % ", ".join(missing))
        log.append("A 组：未改动（全量文档与技能）")
    elif args.condition == "B":
        apply_b(wt, args.dry_run, log)
    else:
        apply_c(wt, args.dry_run, log)

    print("条件 %s%s @ %s" % (args.condition, "（dry-run）" if args.dry_run else "", wt))
    for line in log:
        print("  - " + line)
    print("改动 %d 项" % len(log))
    return 0


if __name__ == "__main__":
    sys.exit(main())