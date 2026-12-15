# -*- coding: utf-8 -*-
"""静态门禁统一入口（本地版，不依赖 MySQL / Redis / 浏览器）。

背景
----
仓库里 CI (.github/workflows/ci.yml) 有三个 Python 静态门禁：
密钥体检、指标字典人读面↔机器面一致性、FAQ 锚点。
本地总闸门 tools/verify_all.ps1 里**没有**这三个 —— 只跑 lint / build / mvn test /
playwright / 覆盖率。结果是「本地全绿、CI 红了」。

本脚本把两侧收拢到同一个入口，并新增一道仓库此前没有的门禁：
错误码 ResultCode.java ↔ docs/api/README.md 错误码总表的**码值双向一致性**
（AGENTS.md §9 矩阵第 2 行要求同步，但此前全靠人记）。

用法
----
    python tools/ai_flow/gate_check.py                 # 全量静态门禁
    python tools/ai_flow/gate_check.py --skip-faq      # 跳过 FAQ 锚点
    python tools/ai_flow/gate_check.py --base HEAD~1   # 文档三项校验只覆盖该范围的改动
    python tools/ai_flow/gate_check.py --strict-text   # 错误码含义文字不一致也算失败

退出码：0 全过 / 1 有失败项。
零依赖（只用标准库）。
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

# --------------------------------------------------------------------------
# 输出编码：强制 UTF-8
# --------------------------------------------------------------------------
# Windows 下 Python 的 stdout 默认跟系统代码页（简中 = GBK / cp936），
# 本脚本与它调起的三个子脚本都会打印 ✅ / ❌ 这类符号，于是：
#
#     UnicodeEncodeError: 'gbk' codec can't encode character '\u2705'
#
# 最坏的后果不是报错本身，而是它**发生在检查全过之后的那行手上**：
# 检查 PASS，然后打印汇总时崩 → 退出码 1 → 调用方（人或 agent）看到的
# 是一个红门禁，会花时间去查一个根本不存在的码值不一致。
# 2026-11-26 实测：`python tools/ai_flow/gate_check.py --only secrets`
# 在默认环境下直接 FAIL，而单跑 check_secrets.py 五条全过。
#
# 所以在这里一次性把三处都钉住：
#   ① 本进程的 stdout / stderr；
#   ② 传给子进程的环境（PYTHONIOENCODING，子进程写到管道时默认也是 cp936）；
#   ③ 子进程自身的输出解码（run_script 里的 encoding="utf-8" 已就位）。
# 调用方不再需要记 PYTHONIOENCODING —— AGENTS.md §0.2 教的命令必须能直接跑。
for _stream in (sys.stdout, sys.stderr):
    if hasattr(_stream, "reconfigure"):
        _stream.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parents[2]
BT = chr(96)
FENCE = BT * 3

RESULT_CODE_JAVA = "backend/src/main/java/org/company/nianglin/common/ResultCode.java"
# ADR-0025：价格真源是 V19 的 service_sku 种子行；文档 / @Schema 示例里出现的金额必须落在这一集合里
V19_SKY_SQL = "backend/sql/V19__service_sku.sql"
API_README = "docs/api/README.md"
ROUTES_JS = "frontend/src/router/routes.js"
DESIGN_MD = "docs/design/design.md"
ROLE_CONSTANTS_JAVA = "backend/src/main/java/org/company/nianglin/constant/RoleConstants.java"
USER_STORE_JS = "frontend/src/store/modules/user.js"
THEME_JS = "frontend/src/utils/theme.js"
STATUS_CHIP_VUE = "frontend/src/components/NlStatusChip.vue"

PATH_PREFIXES = (
    "docs/",
    "backend/",
    "frontend/",
    "tools/",
    "ai-service/",
    "plans/",
    "reports/",
)


# --------------------------------------------------------------------------
# 门禁 1-3：直接复用仓库已有的脚本（规则本体只有一份，这里只做编排）
# --------------------------------------------------------------------------

def run_script(rel_path, label):
    cmd = [sys.executable, rel_path]
    # 子进程写的是**管道**，Windows 下管道编码取自 locale（cp936），
    # 于是一个打印 ✅ 的脚本会死在最后一行而不是检查失败。
    # PYTHONIOENCODING 是唯能穿透管道的可靠办法（PYTHONUTF8 也行，但显式编码更准）。
    env = dict(os.environ)
    env["PYTHONIOENCODING"] = "utf-8"
    env.setdefault("PYTHONUTF8", "1")
    proc = subprocess.run(
        cmd,
        cwd=str(ROOT),
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        env=env,
    )
    tail = (proc.stdout or "") + (proc.stderr or "")
    lines = [ln.strip() for ln in tail.splitlines() if ln.strip()]
    detail = lines[-1] if lines else "无输出"
    return proc.returncode == 0, detail


# --------------------------------------------------------------------------
# 门禁 4（新增）：错误码双向一致性
# --------------------------------------------------------------------------

JAVA_CODE_RE = re.compile(r"^\s*([A-Z][A-Z0-9_]*)\((\d+),\s*\"")


def read_java_codes():
    path = ROOT / RESULT_CODE_JAVA
    if not path.is_file():
        return {}, "找不到 " + RESULT_CODE_JAVA
    codes = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        m = JAVA_CODE_RE.match(line)
        if m:
            codes[m.group(2)] = m.group(1)
    return codes, ""


def read_doc_codes():
    path = ROOT / API_README
    if not path.is_file():
        return {}, "找不到 " + API_README
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()
    start = None
    for i, ln in enumerate(lines):
        if ln.strip().startswith("## ") and "错误码总表" in ln:
            start = i
            break
    if start is None:
        return {}, "在 " + API_README + " 里找不到「错误码总表」章节"
    codes = {}
    for ln in lines[start + 1:]:
        if ln.strip().startswith("## "):
            break
        m = re.match(r"^\|\s*(\d+)\s*\|", ln)
        if m:
            codes[m.group(1)] = ln
    return codes, ""


def check_error_codes(strict_text):
    java, err = read_java_codes()
    if err:
        return False, err
    doc, err = read_doc_codes()
    if err:
        return False, err

    only_java = sorted(set(java) - set(doc), key=lambda x: int(x))
    only_doc = sorted(set(doc) - set(java), key=lambda x: int(x))
    if only_java or only_doc:
        parts = []
        if only_java:
            parts.append("枚举有文档无：" + ",".join(only_java))
        if only_doc:
            parts.append("文档有枚举无：" + ",".join(only_doc))
        return False, "码值集不一致（" + "；".join(parts) + "）"

    # 含义文字比对：默认只提示，不算失败（历史文案口径本来就略有出入）
    text_diff = []
    for code in sorted(doc, key=lambda x: int(x)):
        cells = [c.strip() for c in doc[code].strip().strip("|").split("|")]
        doc_msg = cells[1] if len(cells) > 1 else ""
        java_name = java.get(code, "")
        if doc_msg and java_name:
            jline = None
            for ln in (ROOT / RESULT_CODE_JAVA).read_text(encoding="utf-8").splitlines():
                if JAVA_CODE_RE.match(ln) and JAVA_CODE_RE.match(ln).group(2) == code:
                    jline = ln
                    break
            if jline:
                jm = re.search(r"\(\d+,\s*\"" + java_name + r"\"", jline)
                jmsg = jm.group(0).split('"', 2)[2].rstrip('"') if jm else ""
                if jmsg and jmsg != doc_msg:
                    text_diff.append(code + "（枚举「" + jmsg + "」/ 文档「" + doc_msg + "」）")
    if text_diff:
        detail = "码值集一致；含义文字有 " + str(len(text_diff)) + " 处不一致：" + "；".join(text_diff[:5])
        if strict_text:
            return False, detail
        return True, detail
    return True, "码值集一致（" + str(len(java)) + " 个），含义文字也一致"


# --------------------------------------------------------------------------
# 门禁 5：改动 Markdown 的三项校验（围栏成对 / 引用路径存在）
# --------------------------------------------------------------------------

def changed_files(base=None):
    """本次改动涉及的 markdown：已跟踪的改动 + 未跟踪的新文件。

    未跟踪文件必须一起算 —— 全新写的 .md 恰恰最容易漏代码围栏。
    """
    args = ["git", "-c", "core.quotepath=false", "diff", "--name-only"]
    if base:
        # 区间写法（A..B）原样传；只给基线时补成 base..HEAD
        args.append(base if ".." in base else base + "..HEAD")
    else:
        args.append("HEAD")
    proc = subprocess.run(
        args, cwd=str(ROOT), capture_output=True, text=True, encoding="utf-8", errors="replace"
    )
    out = [ln.strip().replace("\\", "/") for ln in (proc.stdout or "").splitlines()]
    out = [p for p in out if p]
    if not base:
        proc2 = subprocess.run(
            ["git", "-c", "core.quotepath=false", "ls-files", "--others", "--exclude-standard"],
            cwd=str(ROOT),
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
        )
        out += [
            ln.strip().replace("\\", "/")
            for ln in (proc2.stdout or "").splitlines()
            if ln.strip()
        ]
    seen = set()
    uniq = []
    for p in out:
        if p not in seen:
            seen.add(p)
            uniq.append(p)
    return uniq


# 只在**根层级**生效的跳过目录名。
#
# ⚠️ `reports` 只能待在这一组里（2026-11-25 修）：
#   本意是跳过根目录的 `reports/`（`.gitignore:98` 的 `/reports/`，Playwright / e2e 产物），
#   但早先用 `any(seg in MD_SKIP_DIRS for seg in parts[:-1])` 做**任意层级**匹配，
#   于是 `docs/reports/` 这个**入库的正式报告目录**（28 份 .md）被一起静默跳过 ——
#   围栏检查与路径检查双双漏检。
#   根层级锚定后：根 `reports/` 照跳（它本来就被 gitignore），`docs/reports/` 回到扫描范围。
MD_SKIP_ROOT_DIRS = (
    "reports",
)

# 任意层级生效的跳过目录名（构建产物与工具缓存，仓库内不应有 .md）
MD_SKIP_ANY_DIRS = (
    "node_modules",
    "target",
    "dist",
    "__pycache__",
    ".venv",
    ".pytest_cache",
    ".idea",
)


def all_md_files():
    """仓库内全部 markdown（排除构建产物与隐藏目录）。

    CI 里没有「本次改动」这回事（checkout 出来工作区是干净的），
    所以 CI 走全量扫描；本地默认只扫改动过的。
    """
    out = []
    for p in ROOT.rglob("*.md"):
        rel = p.relative_to(ROOT).as_posix()
        parts = rel.split("/")
        if any(seg.startswith(".") for seg in parts):
            continue
        if parts[0] in MD_SKIP_ROOT_DIRS:
            continue
        if any(seg in MD_SKIP_ANY_DIRS for seg in parts[:-1]):
            continue
        out.append(rel)
    return sorted(out)


def check_fences(text):
    """返回未闭合的代码围栏数量（成对即 0）。"""
    depth = 0
    for ln in text.splitlines():
        stripped = ln.lstrip()
        if stripped.startswith(FENCE):
            if depth == 0:
                depth = len(stripped) - len(stripped.lstrip(BT))
            else:
                depth = 0
    return depth


# 占位符与区间写法：不是具体路径，不该报「悬空」
PLACEHOLDER_MARKERS = ("–", "—", "~", "{", "}", "YYYY", "NNNN", "...")
# 形如 Xxx / yyy / TODO 的占位文件名（大小写不敏感）
PLACEHOLDER_NAME_RE = re.compile(r"(?:^|[^a-z0-9])(?:x{2,}|todo|tbd)(?:[^a-z0-9]|$)", re.IGNORECASE)
# 路径中间出现纯数字段 = 范围写法（如 iteration-test-report-1/2/3.md 指三份文件）
RANGE_SEGMENT_RE = re.compile(r"^\d+$")
# 历史档案：CHANGELOG 记录的是当时的计划文档，那些文件后来被重命名/合并，
# 悬空是正常现象，不该让 CI 为历史流水账变红。围栏仍要查。
PATH_CHECK_EXEMPT_FILES = ("CHANGELOG.md",)

# 历史档案目录，与上面同一判据：
#   · `docs/plan/archive/` —— 计划存档，含「当时 git rm 了哪些文件」的执行步骤；
#   · `docs/review/`       —— 评审记录，引用被评审那天的代码位置；
#   · `projects/`          —— 答辩 / 汇报报告素材的归档工作区（sources/ 下是仓库文档当时的
#                            拷贝，相对链接按仓库根写，换到嵌套目录必然悬空）。
# 让快照随文件改名而失效，等于篡改历史；正确做法是**新文档**指向现在的位置。
# 围栏（代码块成对）照旧检查 —— 那跟时间无关。
PATH_CHECK_EXEMPT_DIRS = ("docs/plan/archive/", "docs/review/", "projects/")

# 报告素材归档工作区的标记文件（ppt / 报告流水线生成）：目录内带 `.import-sources.lock`。
# 这类工作区可能落在任意路径（不只 `projects/`），sources/ 下是仓库文档当时的拷贝，
# 相对链接按仓库根写、换位置必然悬空 → 整树按快照类豁免路径判定（围栏照查）。
# 靠标记而不是目录名，是为了不把未来的工作区名写死成清单。
REPORT_WORKSPACE_MARKER = ".import-sources.lock"


def in_report_workspace(rel, root=ROOT):
    """rel 是否落在报告素材归档工作区（某层祖先目录带标记文件）内。"""
    cur = Path(root)
    for seg in rel.split("/")[:-1]:
        cur = cur / seg
        if (cur / REPORT_WORKSPACE_MARKER).exists():
            return True
    return False


def path_check_exempt(rel):
    """该 .md 是否豁免「悬空路径」判定（只豁免路径，围栏照查）。"""
    return (rel in PATH_CHECK_EXEMPT_FILES
            or rel.startswith(PATH_CHECK_EXEMPT_DIRS)
            or in_report_workspace(rel))


def git_ignored_paths(paths):
    """问 git：这些路径里哪些被 .gitignore 忽略。

    ⚠️ **不要**在脚本里再抄一份忽略清单 —— 抄两份必然漂移，
    而漂移的表现恰恰是「本地绿、CI 红」：本地有那个被忽略的文件
    （如 `ai-service/.env`），CI 的全新检出里没有，于是同一段文档
    一边 PASS 一边 FAIL。

    规则本体只有一处，就是 `.gitignore`，由 git 自己回答。

    被忽略的文件（本地 `.env`、构建产物、测试产出）在 CI 上本来就不存在，
    但文档引用它们是**合法**的 —— 所以它们不算「悬空路径」。
    """
    if not paths:
        return set()
    try:
        # ⚠️ 必须传**字节**：`text=True` 时 Python 在 Windows 会把 \n 翻成 \r\n，
        # 而 git 的 --stdin 把行尾的 \r 当成路径的一部分 —— 于是路径匹配不到，
        # 规则被静默跳过（Linux 上不会复现，属典型「本地绿、CI 绿但规则失效」）。
        payload = ("\n".join(paths) + "\n").encode("utf-8")
        proc = subprocess.run(
            ["git", "check-ignore", "--stdin", "--no-index"],
            cwd=str(ROOT),
            input=payload,
            capture_output=True,
        )
    except OSError:
        return set()
    out = (proc.stdout or b"").decode("utf-8", errors="replace")
    return {
        ln.strip().replace("\\", "/")
        for ln in out.splitlines()
        if ln.strip()
    }


def check_md_paths(text):
    """找出文档里引用但不存在的仓库内路径。"""
    span_re = re.compile(BT + r"([^" + BT + r"\n]+)" + BT)
    candidates = []
    for m in span_re.finditer(text):
        token = m.group(1).strip()
        # 只取第一个空白分隔片段（后面通常是散文说明）
        token = token.split()[0] if token.split() else ""
        token = token.rstrip("，。、；：,.;:。")
        # 行号后缀：index.js:70 / auth.js:13,77 / spec.md:270-272 -> 去掉行号
        token = re.sub(r":[\d,\-\u2013]+$", "", token)
        # 锚点后缀：README.md#L360-L376 -> README.md
        token = token.split("#")[0]
        if not token.startswith(PATH_PREFIXES):
            continue
        if any(ch in token for ch in "*?<>|"):
            continue
        if any(mark in token for mark in PLACEHOLDER_MARKERS):
            continue
        if PLACEHOLDER_NAME_RE.search(token):
            continue
        if token.endswith("/"):
            continue
        # 必须像具体文件名（有扩展名），排除「docs/api/01」这类片段
        last = token.rsplit("/", 1)[-1]
        if "." not in last:
            continue
        # 中间段是纯数字 = 范围写法（report-1/2/3.md 指三份文件）
        segments = token.split("/")
        if any(RANGE_SEGMENT_RE.match(seg) for seg in segments[1:-1]):
            continue
        candidates.append(token)
    # 磁盘上不存在的候选才可能是「悬空路径」——
    # 再用 git 排除「被 .gitignore 忽略」的：它们在 CI 的全新检出里同样不存在，
    # 但文档引用它们是合法的（本地 .env / 构建产物 / 测试产出）。
    not_exist = [t for t in dict.fromkeys(candidates) if not (ROOT / t).exists()]
    ignored = git_ignored_paths(not_exist)
    return [t for t in not_exist if t not in ignored]


def check_markdown(base, all_md=False):
    files = all_md_files() if all_md else [p for p in changed_files(base) if p.endswith(".md")]
    if not files:
        return True, "本次改动没有 .md 文件，跳过", []
    bad_fence = []
    bad_path = []
    for rel in files:
        path = ROOT / rel
        if not path.is_file():
            continue
        text = path.read_text(encoding="utf-8", errors="replace")
        if check_fences(text):
            bad_fence.append(rel)
        if path_check_exempt(rel):
            continue
        for token in check_md_paths(text):
            bad_path.append(rel + " -> " + token)
    detail = "检查 " + str(len(files)) + " 个 .md：围栏 " + str(len(bad_fence)) + " 处不闭合，悬空路径 " + str(len(bad_path)) + " 处"
    if bad_fence or bad_path:
        parts = []
        if bad_fence:
            parts.append("围栏不闭合：" + ",".join(bad_fence))
        if bad_path:
            parts.append("悬空路径（" + str(len(bad_path)) + " 处）：" + "；".join(bad_path[:40]))
        return False, detail + " | " + " | ".join(parts), bad_fence + bad_path
    return True, detail, []


# --------------------------------------------------------------------------
# 门禁 5（新增）：页面编号双向一致
# --------------------------------------------------------------------------
# routes.js 的 meta.code 注释写着「页面编号，如 M-04（与 docs/design/design.md
# §1.2/1.3 对齐）」—— 但这个对齐关系此前**从未被检查过**：
# 2026-11-26 实测 design.md 只有 22 条、routes.js 有 52 条，28 个编号只存在于路由一侧。
# 新增页面的人（包括 AI）只能手工扫表挑一个没人用的号，然后自己记得往 design.md 补一行。
#
# 形状与上面的「错误码双向一致」完全一样：两边各跑一个正则取集合，做双向差集。
# 为什么值得单独一门禁而不是靠评审：挑号是机械动作，而「已经有人用了」这件事
# 只能靠全局视图知道 —— 单看一个文件永远看不出来。

ROUTE_CODE_RE = re.compile(r"code:\s*'(M-\d+|W-\d+)'")
# design.md 里部分行把编号整格加粗（`| **M-04** |`），因此正则必须先吃掉可选的 `**`。
# 不处理这个会让「已经写了的 11 行」被误报成缺失，门禁一上来就是假红。
DESIGN_CODE_RE = re.compile(r"^\|\s*(?:\*\*)?(M-\d+|W-\d+)(?:\*\*)?\s*\|", re.M)

#: design.md 允许出现、但**不**对应独立路由的编号（每条都带理由）。
#:
#: 为什么需要这份白名单而不是把三行删掉：design.md §1.2/1.3 是**设计稿的页面清单**，
#: 它描述的是「要画哪些界面」，与「路由表里有哪些 path」本来就不同构 ——
#: 一个路由可以有多种形态（老人模式），一个编号可以是一组全局组件。
#: 把差异写成带理由的白名单，比让两侧集合强制相等诚实，也比静默跳过安全：
#: 新增的孤立编号会真实报错，而非滲在白名单里。
DESIGN_ONLY_CODES = {
    # 与 M-04 共用 /elder/home，只差全局字号与对比度；不另建路由。
    "M-05": "老人端首页的老人模式形态，与 M-04 共用同一条路由",
    # 用药详情与确认服药是 /family/medication 页内的状态，不是独立页面。
    "M-13": "用药计划详情 / 确认服药，是 M-12 页内的状态而非独立路由",
    # 「空状态/加载/错误」是一组共享组件的设计约定，全站复用，没有自己的 path。
    "M-23": "空状态 / 加载 / 错误三态组件集合，全站复用，无独立路由",
}


def read_route_codes():
    path = ROOT / ROUTES_JS
    if not path.is_file():
        return set(), "找不到 " + ROUTES_JS
    return set(ROUTE_CODE_RE.findall(path.read_text(encoding="utf-8"))), ""


def read_design_codes():
    path = ROOT / DESIGN_MD
    if not path.is_file():
        return set(), "找不到 " + DESIGN_MD
    return set(DESIGN_CODE_RE.findall(path.read_text(encoding="utf-8"))), ""


def check_page_codes():
    route_codes, err = read_route_codes()
    if err:
        return False, err, []
    design_codes, err = read_design_codes()
    if err:
        return False, err, []

    only_route = sorted(route_codes - design_codes, key=_code_sort_key)
    orphan_design = sorted(design_codes - route_codes - set(DESIGN_ONLY_CODES), key=_code_sort_key)
    detail = "路由 %d 个编号 / 设计稿 %d 个编号（另有 %d 个设计稿专属）" % (
        len(route_codes), len(design_codes), len(design_codes & set(DESIGN_ONLY_CODES)))
    if only_route or orphan_design:
        parts = []
        if only_route:
            parts.append("已建路由但 design.md 无记录（%d）：%s —— 新增页面时补一行页面表"
                         % (len(only_route), ",".join(only_route)))
        if orphan_design:
            parts.append("design.md 有但既无路由也不在白名单（%d）：%s —— 要么补路由，要么加进 DESIGN_ONLY_CODES 并写理由"
                         % (len(orphan_design), ",".join(orphan_design)))
        return False, detail + " | " + "；".join(parts), only_route + orphan_design
    return True, detail + "，覆盖完整", []


def _code_sort_key(code):
    """按「前缀 M/W + 数字」排序，让报错顺序与 design.md 表格顺序一致（M-02 在 M-10 之前）。"""
    kind, num = code.split("-")
    return (0 if kind == "M" else 1, int(num))


# --------------------------------------------------------------------------
# 门禁 6：角色集合三处一致（后端 RoleConstants ↔ 前端 store ↔ 前端 theme.js）
# --------------------------------------------------------------------------
#
# 为什么值得做一道门禁：
#
# 角色是**跨语言契约**。后端 RoleConstants 加一个角色，前端要改三处：
#   · store/modules/user.js 的 ROLES（登录后拿到的 role 字符串）
#   · utils/theme.js 的 KNOWN_ROLES（决定 <html data-role> 写不写，四端主色由此切换）
#   · styles/index.scss 的 html[data-role='X'] 规则（真正改颜色）
# 三处都靠注释写着「与后端保持一致」—— 但注释不会报错。
#
# 后端加了角色而前端没跟上时，那个角色**静默用错主色**（落回 :root 的家属端蓝），
# 且没有任何报错、任何测试失败。这类漂移正是错误码 / 页面编号两道门禁当初要治的病。
#
# 本门禁只比**角色集合**（不含文案、不含顺序）—— 文案口径允许不同。

JAVA_ALL_RE = re.compile(r"String\[\]\s*ALL\s*=\s*\{([^}]*)\}")


def read_backend_roles():
    """后端 RoleConstants.ALL 的角色集合。"""
    path = ROOT / ROLE_CONSTANTS_JAVA
    if not path.is_file():
        return set(), "找不到 " + ROLE_CONSTANTS_JAVA
    text = path.read_text(encoding="utf-8")
    m = JAVA_ALL_RE.search(text)
    if not m:
        return set(), "在 " + ROLE_CONSTANTS_JAVA + " 里找不到 ALL = {...} 声明"
    roles = {s.strip() for s in m.group(1).split(",") if s.strip()}
    return roles, ""


def read_store_roles():
    """前端 store/modules/user.js 的 ROLES 键集合。"""
    path = ROOT / USER_STORE_JS
    if not path.is_file():
        return set(), "找不到 " + USER_STORE_JS
    text = path.read_text(encoding="utf-8")
    m = re.search(r"export const ROLES\s*=\s*\{([^}]*)\}", text)
    if not m:
        return set(), "在 " + USER_STORE_JS + " 里找不到 ROLES 声明"
    roles = set(re.findall(r"(\w+)\s*:", m.group(1)))
    return roles, ""


def read_theme_roles():
    """前端 utils/theme.js 的 KNOWN_ROLES 集合。"""
    path = ROOT / THEME_JS
    if not path.is_file():
        return set(), "找不到 " + THEME_JS
    text = path.read_text(encoding="utf-8")
    m = re.search(r"KNOWN_ROLES\s*=\s*\[([^\]]*)\]", text)
    if not m:
        return set(), "在 " + THEME_JS + " 里找不到 KNOWN_ROLES 声明"
    roles = {s.strip().strip("'\"") for s in m.group(1).split(",") if s.strip()}
    return roles, ""


def check_role_codes():
    """三处角色集合必须一致：后端 RoleConstants.ALL / 前端 store ROLES / 前端 theme.js KNOWN_ROLES。"""
    sources = (
        ("后端 RoleConstants.ALL", read_backend_roles()),
        ("前端 store ROLES", read_store_roles()),
        ("前端 theme.js KNOWN_ROLES", read_theme_roles()),
    )
    sets = {}
    for label, (roles, err) in sources:
        if err:
            return False, err, []
        sets[label] = roles

    backend = sets["后端 RoleConstants.ALL"]
    detail = "三处角色集合（后端 / store / theme.js）"
    if not backend:
        return False, detail + "：后端角色集合为空 —— 解析失败？", []

    diffs = []
    for label, roles in sets.items():
        if label == "后端 RoleConstants.ALL":
            continue
        only_backend = sorted(backend - roles)
        only_this = sorted(roles - backend)
        if only_backend or only_this:
            parts = []
            if only_backend:
                parts.append("后端有此处无：" + ",".join(only_backend))
            if only_this:
                parts.append("此处有后端无：" + ",".join(only_this))
            diffs.append(label + "（" + "；".join(parts) + "）")

    if diffs:
        return False, detail + "不一致：" + "；".join(diffs), diffs
    return True, detail + "一致（" + ",".join(sorted(backend)) + "）", []


# --------------------------------------------------------------------------
# 门禁 7：状态色表 ↔ NlStatusChip 映射一致（design.md §2.2 ↔ 组件 SCOPES）
# --------------------------------------------------------------------------
#
# 为什么值得做：
#
# design.md §2.2 写着「**开发直接抄这张表**」—— 它是给后续开发照抄的。
# 照抄的前提是它与真正生效的代码一致，而真正生效的是
# `frontend/src/components/NlStatusChip.vue` 的 SCOPES 映射。
#
# 两者不一致时，后果是**同一个「已完成」在订单 / 用药 / 消息三处不同色**
# —— 正是《设计定位》§2.3 要求「三处一致靠令牌保证」要治的病。
# 而且这个漂移方向特别隐蔽：改组件的人不会想到要回头改设计稿，
# 照设计稿写新页面的人又会照着一张**过期的**表写。
#
# 门禁做法：逐行比对（scope / 枚举 / 文字色令牌 / 底色令牌）。
# 组件里 tone → CSS 令牌的对应关系**从组件自己的 CSS 块里读**，
# 不在本脚本里再抄一份 —— 抄两份必然漂移（与 workflow 里同一纪律）。

#: tone → 文字色/底色令牌。从 NlStatusChip.vue 的 `&--{tone}` 规则里解析出来。
CHIP_TONE_VAR_RE = re.compile(
    r"&--(?P<tone>[a-z]+)\s*\{\s*color:\s*var\((?P<fg>--[\w-]+)\);\s*"
    r"background:\s*var\((?P<bg>--[\w-]+)\);"
)

#: 组件里 `scope: {` / `STATUS: { tone: 'x', ... }` 的解析
CHIP_SCOPE_RE = re.compile(r"(\w+):\s*\{([^{}]*(?:\{[^{}]*\}[^{}]*)*)\}")
CHIP_ENTRY_RE = re.compile(r"(\w+):\s*\{\s*tone:\s*'([a-z]+)'")


def read_chip_tone_vars():
    """从 NlStatusChip.vue 的 CSS 读出 tone → (文字色令牌, 底色令牌)。"""
    path = ROOT / STATUS_CHIP_VUE
    if not path.is_file():
        return {}, "找不到 " + STATUS_CHIP_VUE
    text = path.read_text(encoding="utf-8")
    out = {}
    for m in CHIP_TONE_VAR_RE.finditer(text):
        out[m.group("tone")] = (m.group("fg"), m.group("bg"))
    if not out:
        return {}, "在 " + STATUS_CHIP_VUE + " 里没解析出任何 tone 的颜色规则"
    return out, ""


def read_chip_scopes():
    """从 NlStatusChip.vue 的 SCOPES 读出 (scope, status) → tone。"""
    path = ROOT / STATUS_CHIP_VUE
    if not path.is_file():
        return {}, "找不到 " + STATUS_CHIP_VUE
    text = path.read_text(encoding="utf-8")
    if "const SCOPES = {" not in text:
        return {}, "在 " + STATUS_CHIP_VUE + " 里找不到 SCOPES 声明"
    block = text.split("const SCOPES = {", 1)[1].split("\n}", 1)[0]
    out = {}
    for sm in CHIP_SCOPE_RE.finditer(block):
        scope = sm.group(1)
        for em in CHIP_ENTRY_RE.finditer(sm.group(2)):
            out[(scope, em.group(1))] = em.group(2)
    if not out:
        return {}, "在 " + STATUS_CHIP_VUE + " 里没解析出 SCOPES 映射"
    return out, ""


#: design.md §2.2 表格行：| 业务状态 | scope | 枚举 | 文字色 | 底色 |
#:
#: ⚠️ **逐行匹配，不用 finditer 扫整段** —— 正则里的 \s 会贪婪吃掉换行，
#:    跨行匹配会在真实表格上直接失效（实测：finditer 0 个、逐行 25 个）。
DESIGN_STATE_ROW_RE = re.compile(
    r"^\|\s*[^|]+?\s*\|\s*`(?P<scope>\w+)`\s*\|\s*`(?P<status>\w+)`\s*\|"
    r"\s*`(?P<fg>--[\w-]+)`\s*\|\s*`(?P<bg>--[\w-]+)`\s*\|"
)


def read_design_state_rows():
    """从 design.md §2.2 读出 (scope, status) → (文字色令牌, 底色令牌)。"""
    path = ROOT / DESIGN_MD
    if not path.is_file():
        return {}, "找不到 " + DESIGN_MD
    text = path.read_text(encoding="utf-8")
    if "### 2.2" not in text:
        return {}, "在 " + DESIGN_MD + " 里找不到 §2.2 章节"
    sec = text.split("### 2.2", 1)[1].split("### 2.3", 1)[0]
    out = {}
    for line in sec.splitlines():
        m = DESIGN_STATE_ROW_RE.match(line)
        if m:
            out[(m.group("scope"), m.group("status"))] = (m.group("fg"), m.group("bg"))
    if not out:
        return {}, "在 " + DESIGN_MD + " §2.2 里没解析出状态色表行"
    return out, ""


def check_state_colors():
    """design.md §2.2 状态色表 ↔ NlStatusChip 的 SCOPES 映射必须逐行一致。"""
    tone_vars, err = read_chip_tone_vars()
    if err:
        return False, err, []
    scopes, err = read_chip_scopes()
    if err:
        return False, err, []
    rows, err = read_design_state_rows()
    if err:
        return False, err, []

    diffs = []
    # 1) 表里有、组件里没有的（scope, status）
    for key in sorted(set(rows) - set(scopes)):
        diffs.append("设计表有组件无：%s/%s" % key)
    # 2) 组件里有、表里没有的
    for key in sorted(set(scopes) - set(rows)):
        diffs.append("组件有设计表无：%s/%s" % key)
    # 3) 两边都有、颜色令牌不同
    for key in sorted(set(rows) & set(scopes)):
        tone = scopes[key]
        if tone not in tone_vars:
            diffs.append("组件 tone 无对应颜色规则：%s/%s（tone=%s）" % (key[0], key[1], tone))
            continue
        fg, bg = tone_vars[tone]
        dfg, dbg = rows[key]
        if (dfg, dbg) != (fg, bg):
            diffs.append("颜色不一致：%s/%s 组件=%s/%s 表=%s/%s"
                         % (key[0], key[1], fg, bg, dfg, dbg))

    detail = "状态色表 %d 行 ↔ NlStatusChip 映射 %d 条" % (len(rows), len(scopes))
    if diffs:
        return False, detail + " 不一致：" + "；".join(diffs), diffs
    return True, detail + "，逐行一致", []


# --------------------------------------------------------------------------
# 价格口径一致性（ADR-0025 · D15）
# --------------------------------------------------------------------------

# 价格真源：V19 里 service_sku 的 base_price / off_hours_extra 两列
SKU_PRICE_ROW = re.compile(
    r"\(\s*\d+,\s*'[A-Z_]+',\s*'[^']*',\s*(\d+(?:\.\d{1,2})?),\s*(\d+(?:\.\d{1,2})?)")
# 形如「128 元」「158.00 元」「¥128」的金额；只认**带单位**的，避免把订单号 / 距离 / 章节号当成价格
MONEY_IN_TEXT = re.compile(r"(\d{2,6}(?:\.\d{1,2})?)\s*元|¥\s*(\d{2,6}(?:\.\d{1,2})?)")

# 扫描范围：所有面向用户 / 审查者的文案面。代码注释刻意**不在**范围内 ——
# 注释里写「旧实现是 128」是历史说明，把它当成报价去比对只会制造噪声。
PRICE_SCAN_GLOBS = (
    "README.md",
    "docs/api/*.md",
    "docs/spec/metric-dictionary.md",
    "frontend/public/landing/**/*.html",
    "ai-service/knowledge/*.json",
)


def sku_prices():
    """{金额字符串去尾零}：V19 种子里的 base_price 与 off_hours_extra。"""
    path = ROOT / V19_SKY_SQL
    if not path.exists():
        return None, "找不到 " + V19_SKY_SQL
    prices = set()
    for m in SKU_PRICE_ROW.finditer(path.read_text(encoding="utf-8")):
        for raw in m.groups():
            if raw:
                prices.add(normalize_money(raw))
    if not prices:
        return None, "在 " + V19_SKY_SQL + " 里解析不到任何 SKU 价格（正则与种子格式脱节？）"
    return prices, ""


def normalize_money(raw):
    """`128` / `128.00` / `128.0` → `128`；`58.50` → `58.5`。只做尾零归一。"""
    text = str(raw).strip()
    if "." in text:
        text = text.rstrip("0").rstrip(".")
    return text


def price_scan_files():
    """本次要扫的文件（相对仓库根的 posix 路径集合）。git 不可用时退回 glob 全扫。"""
    try:
        proc = subprocess.run(
            ["git", "-c", "core.quotepath=false", "ls-files", "-z"],
            cwd=str(ROOT), capture_output=True, text=True, encoding="utf-8", errors="replace")
        if proc.returncode == 0:
            return set(x for x in (proc.stdout or "").split(chr(0)) if x)
    except Exception:
        pass
    return None


def check_price_parity():
    """
    文档 / landing / FAQ 里出现的**带单位金额**必须落在 SKU 价格集合内。

    为什么只查「带单位」的：不带单位的 128 可能是距离（米）、订单号片段、章节号。
    这条门禁的判据刻意收窄 —— 宁可漏掉一处裸数字，也不要逼着人给门禁加白名单，
    白名单一多，这条门禁就退化成「谁都能过」。
    """
    prices, err = sku_prices()
    if prices is None:
        return False, err, []
    known = prices | {normalize_money(150)}  # 150：大厅「高额」阈值的默认值（OPS_PARAM）
    diffs = []
    scanned = 0
    tracked = price_scan_files()
    for pattern in PRICE_SCAN_GLOBS:
        for path in sorted(ROOT.glob(pattern)):
            if not path.is_file():
                continue
            rel = path.relative_to(ROOT).as_posix()
            # 本地产物（taste-skill 的 rendered.html 等）不入库，扫它只会让
            # 本地与 CI 结论不一致；只扫 git 认识的文件（git 不可用时全扫）。
            if tracked is not None and rel not in tracked:
                continue
            scanned += 1
            text = path.read_text(encoding="utf-8", errors="replace")
            for lineno, line in enumerate(text.splitlines(), 1):
                for m in MONEY_IN_TEXT.finditer(line):
                    amount = normalize_money(m.group(1) or m.group(2) or "")
                    if amount and amount not in known:
                        rel = path.relative_to(ROOT).as_posix()
                        diffs.append("%s:%d 出现 %s 元（SKU 价格集合内没有它）" % (rel, lineno, amount))
    if diffs:
        return False, "扫描 %d 个文件，%d 处金额不在 SKU 价格集合内：%s" % (
            scanned, len(diffs), "；".join(diffs[:5])), diffs
    return True, "扫描 %d 个文件，金额全部落在 SKU 价格集合内（%d 个取值）" % (
        scanned, len(known)), []


# --------------------------------------------------------------------------

# --------------------------------------------------------------------------
# 门禁 10：前端注册表 —— 「模板里用了，就必须被注册」
# --------------------------------------------------------------------------
# 背景：入口 chunk 曾经是 1065 KB，因为 main.js 里 `app.use(ElementPlus)` +
# `import * as ElementPlusIconsVue` 全量注册（878 个图标，实测只用到 34 个）。
# 按需引入的标准解是 unplugin-vue-components，但 AGENTS.md §0.2 禁止新增依赖，
# 所以换成「生成器 + 门禁」：`tools/gen_frontend_registrations.py` 扫描模板产出
# `frontend/src/plugins/element-plus.generated.js`，本门禁负责不让人忘了跑它。
#
# 为什么这道门禁必须存在（而不是「记得跑就行」）：
#   漏注册的后果不是构建失败，而是**运行时 console 报 failed to resolve component** +
#   那个页面悄无声息地少一块 UI。构建是绿的、lint 是绿的、单测多半也是绿的。
#   这正是最需要机器盯而不是人盯的一类回退。
#
# 门禁 11：首屏 JS 预算 —— 与 `frontend/dist` 的实测体积比
# --------------------------------------------------------------------------
# 只在 dist 存在时跑（CI 里 build 之后），否则跳过而不是判红：
# 没构建过不代表回退。基线文件 tools/perf/frontend-baseline.json 是上一版的实测值。

def check_frontend_registrations():
    script = "tools/gen_frontend_registrations.py"
    if not (ROOT / script).exists():
        return False, "缺少 %s" % script
    cmd = [sys.executable, script, "--check"]
    env = dict(os.environ)
    env["PYTHONIOENCODING"] = "utf-8"
    out = subprocess.run(cmd, cwd=str(ROOT), capture_output=True, env=env)
    text = (out.stdout or b"").decode("utf-8", "replace") + (out.stderr or b"").decode("utf-8", "replace")
    detail = " ".join(text.strip().splitlines()[-3:]) if text.strip() else ""
    return out.returncode == 0, detail or ("组件/图标注册与模板一致" if out.returncode == 0 else "校验失败")


def check_frontend_bundle():
    dist_index = ROOT / "frontend/dist/index.html"
    if not dist_index.exists():
        return True, "SKIP：frontend/dist 不存在（未构建），体积门禁不适用"
    script = "tools/perf/frontend_bundle_probe.py"
    baseline = "tools/perf/frontend-baseline.json"
    if not (ROOT / script).exists() or not (ROOT / baseline).exists():
        return True, "SKIP：缺少 %s 或 %s" % (script, baseline)
    cmd = [sys.executable, script, "--check", baseline]
    env = dict(os.environ)
    env["PYTHONIOENCODING"] = "utf-8"
    out = subprocess.run(cmd, cwd=str(ROOT), capture_output=True, env=env)
    text = (out.stdout or b"").decode("utf-8", "replace") + (out.stderr or b"").decode("utf-8", "replace")
    lines = [ln.strip() for ln in text.strip().splitlines() if ln.strip()]
    head = [ln for ln in lines if "基线 gzip" in ln or "PASS" in ln or "FAIL" in ln]
    return out.returncode == 0, " | ".join(head) if head else " ".join(lines[-2:])


# --------------------------------------------------------------------------
# 门禁 12-14：前端三条结构约定（原先是 docs/agents/frontend-conventions.md 里的散文）
# --------------------------------------------------------------------------
# 这三条都满足「机械可判 + 违反了构建不报错 + 只有全局视图才能发现」：
#   · api 注册表 —— 漏登记 `index.js` 时页面改走路径直连，构建、lint、单测全绿；
#   · 令牌名 —— 写错的 `--nl-*` 在 CSS 里**静默失效**（有 fallback 时更像「改对了」）；
#   · import 收口 —— 直接 import axios 绕过拦截器，401 刷新 / 脱包 / 提示全部失效。
# 规则能写成检查的就不要再写进文档：文档里的副本必然与代码漂移（见 AGENTS.md §0.2.1）。

def _strip_css_comments(text):
    """去掉 /* */ 与 // 注释：注释里提到某个令牌名不算「使用」。"""
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    return re.sub(r"(?m)^\s*//.*$", "", text)


API_EXPORT_RE = re.compile(r"export\s+\*\s+as\s+\w+\s+from\s+['\"]\./([A-Za-z0-9_]+)['\"]")
API_HEADER_KEYS = ("对应文档", "负责模块")
API_HEADER_LINES = 15


def check_frontend_api(root=None):
    """frontend/src/api 的每个模块都必须能从 `@/api` 取到，且文件头写清契约与模块号。"""
    base = Path(root) if root else ROOT
    api_dir = base / "frontend/src/api"
    index = api_dir / "index.js"
    if not index.exists():
        return False, "缺少 frontend/src/api/index.js", ["缺少 frontend/src/api/index.js"]
    exported = set(API_EXPORT_RE.findall(index.read_text(encoding="utf-8")))
    modules = set(p.stem for p in api_dir.glob("*.js") if p.name != "index.js")
    problems = []
    for name in sorted(modules - exported):
        problems.append(
            "%s.js 未登记 → 在 frontend/src/api/index.js 补 `export * as %sApi from './%s'`"
            % (name, name, name))
    for name in sorted(exported - modules):
        problems.append(
            "index.js 里的 %s 出口悬空 → frontend/src/api/%s.js 不存在，删掉那一行" % (name, name))
    for p in sorted(api_dir.glob("*.js")):
        if p.name == "index.js":
            continue
        head = "\n".join(p.read_text(encoding="utf-8").splitlines()[:API_HEADER_LINES])
        missing = [k for k in API_HEADER_KEYS if k not in head]
        if missing:
            problems.append(
                "%s 文件头缺%s → 补 `对应文档：docs/api/<n>-<name>.md` 与 `负责模块：M<n> <模块名>`"
                % (p.name, "、".join(missing)))
    detail = "src/api %d 个模块 / index.js 登记 %d 个" % (len(modules), len(exported))
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，全部已登记且文件头齐全", []


CSS_TOKEN_DECL_RE = re.compile(r"(--nl-[a-z0-9-]+)\s*:")
CSS_TOKEN_USE_RE = re.compile(r"var\(\s*(--nl-[a-z0-9-]+)")
CSS_TOKEN_FALLBACK_RE = re.compile(r"var\(\s*(--nl-[a-z0-9-]+)\s*,")
CSS_SETPROP_RE = re.compile(r"setProperty\(\s*['\"](--nl-[a-z0-9-]+)['\"]")


def check_css_tokens(root=None):
    """① 组件里 `var(--nl-*)` 用到的令牌必须真实存在；② 存在的令牌不许再写 fallback。

    两条治的是同一个病：**令牌名写错时页面看起来仍然正常**。
    ① 把名字集合对齐，写错的立刻报错；② 禁掉 `var(--nl-x, 兜底值)` ——
    那层 fallback 会把「名字写错」变成「渲染正常但换主题不跟随」。
    例外：运行期由 JS `setProperty` 注入的令牌（如量出来的高度）可以留 fallback。
    """
    base = Path(root) if root else ROOT
    src = base / "frontend/src"
    styles = src / "styles"
    if not styles.is_dir():
        return False, "缺少 frontend/src/styles", ["缺少 frontend/src/styles"]

    static = set()
    for p in sorted(styles.glob("*.scss")):
        static |= set(CSS_TOKEN_DECL_RE.findall(_strip_css_comments(p.read_text(encoding="utf-8"))))
    runtime = set()
    for p in sorted(list(src.rglob("*.vue")) + list(src.rglob("*.js"))):
        runtime |= set(CSS_SETPROP_RE.findall(_strip_css_comments(p.read_text(encoding="utf-8"))))
    declared = static | runtime

    used = {}
    fallback = {}
    for p in sorted(list(src.rglob("*.vue")) + list(src.rglob("*.scss"))):
        rel = p.relative_to(base).as_posix()
        text = _strip_css_comments(p.read_text(encoding="utf-8"))
        for token in CSS_TOKEN_USE_RE.findall(text):
            used.setdefault(token, rel)
        for token in CSS_TOKEN_FALLBACK_RE.findall(text):
            if token in static:
                fallback.setdefault(token, rel)

    problems = [
        "%s（%s）未声明 → 在 frontend/src/styles/index.scss 的 :root 里定义，或改用已存在的令牌"
        % (t, used[t])
        for t in sorted(used)
        if t not in declared
    ]
    problems += [
        "%s（%s）已定义却写了 fallback → 去掉 `, 兜底值`，名字写错要立刻暴露"
        % (t, fallback[t])
        for t in sorted(fallback)
    ]
    detail = "%d 个 --nl-* 令牌，组件用到 %d 个" % (len(declared), len(used))
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，全部有定义且无多余 fallback", []


AXIOS_IMPORT_RE = re.compile(r"(?:from|require\()\s*['\"]axios['\"]")
REQUEST_IMPORT_RE = re.compile(r"from\s+['\"][^'\"]*utils/request['\"]")


def check_frontend_imports(root=None):
    """① 只有 utils/request.js 可以 import axios；② views/ 不直接取 request。"""
    base = Path(root) if root else ROOT
    src = base / "frontend/src"
    if not src.is_dir():
        return False, "缺少 frontend/src", ["缺少 frontend/src"]
    problems = []
    files = sorted(list(src.rglob("*.vue")) + list(src.rglob("*.js")))
    for p in files:
        rel = p.relative_to(base).as_posix()
        text = p.read_text(encoding="utf-8")
        if rel != "frontend/src/utils/request.js" and AXIOS_IMPORT_RE.search(text):
            problems.append(
                "%s 直接 import axios → 改 `import request from '@/utils/request'`" % rel)
        if rel.startswith("frontend/src/views/") and REQUEST_IMPORT_RE.search(text):
            problems.append(
                "%s 在页面里直接取 request → 把请求写进 frontend/src/api/<module>.js，页面从 '@/api' 取"
                % rel)
    detail = "扫描 %d 个前端源文件" % len(files)
    if problems:
        return False, "｜".join(problems[:6]), problems
    return True, detail + "，import 收口符合约定", []


# --------------------------------------------------------------------------
# 门禁 15-21：代码结构硬约束
# --------------------------------------------------------------------------
# 这几条原先只是 AGENTS.md §0 / §1 / §10 与 docs/agents/frontend-conventions.md
# §3.8 里的文字。入选标准与门禁 12-14 同一把尺子：
#   · 规则本身是机械的，判断它不需要语境；
#   · 违反了**构建、lint、单测全绿**，只有「全局视图」才看得见；
#   · 文档里的那份副本不会在 CI 里报错，所以它等于没人管。
# 规则搬进代码之后，文档里对应的句子已删除（AGENTS.md §0.2.1 单一真源）。

LOCKFILE_NAMES = ("pnpm-lock.yaml", "package-lock.json", "yarn.lock",
                  "npm-shrinkwrap.json", "bun.lockb")
LOCKFILE_ALLOWED = frozenset({"frontend/pnpm-lock.yaml"})

FROZEN_DEP_HINT = "依赖清单冻结：先说明理由并报批，再把新依赖登记进本文件的 FROZEN_* 清单"

FROZEN_FRONTEND_DEPS = frozenset({
    "@baidumap/jsapi-loader", "@element-plus/icons-vue", "axios", "echarts",
    "element-plus", "pinia", "vue", "vue-router",
})
FROZEN_FRONTEND_DEV_DEPS = frozenset({
    "@eslint/js", "@playwright/test", "@vitejs/plugin-vue", "@vue/test-utils",
    "eslint", "eslint-config-prettier", "eslint-plugin-vue", "jsdom",
    "prettier", "sass", "vite", "vitest",
})
FROZEN_BACKEND_DEPS = frozenset({
    "cn.hutool:hutool-all", "com.alibaba:easyexcel", "com.aliyun.oss:aliyun-sdk-oss",
    "com.baomidou:mybatis-plus-spring-boot3-starter",
    "com.github.xiaoymin:knife4j-openapi3-jakarta-spring-boot-starter",
    "com.mysql:mysql-connector-j", "io.jsonwebtoken:jjwt-api",
    "io.jsonwebtoken:jjwt-impl", "io.jsonwebtoken:jjwt-jackson", "javax.xml.bind:jaxb-api",
    "org.apache.commons:commons-pool2", "org.flywaydb:flyway-core",
    "org.flywaydb:flyway-mysql", "org.glassfish.jaxb:jaxb-runtime",
    "org.projectlombok:lombok", "org.springframework.boot:spring-boot-starter-aop",
    "org.springframework.boot:spring-boot-starter-data-redis",
    "org.springframework.boot:spring-boot-starter-security",
    "org.springframework.boot:spring-boot-starter-test",
    "org.springframework.boot:spring-boot-starter-validation",
    "org.springframework.boot:spring-boot-starter-web",
    "org.springframework.boot:spring-boot-starter-websocket",
    "org.springframework.security:spring-security-test",
})
# ai-service 的清单经人工逐项批准（ADR-0020），因此这里是**白名单**而不是快照比对。
FROZEN_PY_DEPS = frozenset({
    "fastapi", "uvicorn", "langchain", "langchain-core", "langchain-openai",
    "pydantic-settings", "httpx", "pytest", "pytest-asyncio",
})

# 业务接口统一 /api 前缀。两条基础设施路径不是业务接口，故豁免：
#   /sse      —— EventSource 不能带 Authorization 头，单独成一路；
#   /uploads  —— 静态回源与 OSS 签名跳转，不能挂在 /api 下（否则被鉴权链拦掉）。
API_PREFIX_EXEMPT = frozenset({"/sse", "/uploads"})

CONTROLLER_DIR = "backend/src/main/java/org/company/nianglin/controller"
CLASS_MAPPING_RE = re.compile(r'@RequestMapping\(\s*(?:value\s*=\s*)?"([^"]*)"')

STORAGE_WRITE_RE = re.compile(r"(localStorage|sessionStorage)\.setItem\(")
STORAGE_SECRET_RE = re.compile(
    r"(?i)(password|passwd|pwd|idcard|id_card|idnumber|id_number|bankcard|bank_card|身份证|密码)")
STORAGE_PHONE_RE = re.compile(r"(?i)phone")

# ADR-0022：百度地图只在家属订单详情与陪诊员打卡页渲染，且只显示直线距离。
# 新增消费方等于放宽隐私边界，必须走 ADR，不能顺手 import。
MAP_ALLOWED_IMPORTERS = frozenset({
    "frontend/src/components/index.js",
    "frontend/src/components/NlMapPanel.vue",
    "frontend/src/utils/baiduMap.js",
    "frontend/src/views/family/order-detail.vue",
    "frontend/src/views/companion/execute.vue",
})
MAP_REF_RE = re.compile(r"NlMapPanel|utils/baiduMap|baidumap/jsapi-loader")

SKIP_DIR_PARTS = ("__tests__/", "/e2e/", "assets/landing/")


def _in_tests(rel):
    """测试夹具里出现敏感字段 / 地图引用是合法的，判定时跳过。"""
    return (any(part in rel for part in SKIP_DIR_PARTS)
            or rel.endswith(".test.js") or rel.endswith(".spec.js"))


def _tracked_files(base):
    """git 索引里的文件清单；不在仓库内返回 None（门禁不能把「查不了」当「没问题」）。"""
    proc = subprocess.run(["git", "ls-files", "-z"], cwd=str(base), capture_output=True)
    if proc.returncode != 0:
        return None
    return [p for p in proc.stdout.decode("utf-8", "replace").split("\0") if p]


def check_lockfiles(root=None):
    """仓库里只允许一份 lockfile：frontend/pnpm-lock.yaml。"""
    base = Path(root) if root else ROOT
    tracked = _tracked_files(base)
    if tracked is None:
        return False, "不在 git 仓库内，无法判定 lockfile", ["git ls-files 失败"]
    found = [p for p in tracked if Path(p).name in LOCKFILE_NAMES]
    problems = [
        "%s 不该入库 → 删掉它，包管理器统一 pnpm（lockfile 只留 frontend/pnpm-lock.yaml）" % p
        for p in sorted(found) if p not in LOCKFILE_ALLOWED
    ]
    problems += [
        "%s 缺失 → 跑一次 pnpm install 并一起提交" % p
        for p in sorted(LOCKFILE_ALLOWED - set(found))
    ]
    detail = "入库 lockfile %d 份" % len(found)
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "（仅 frontend/pnpm-lock.yaml）", []


def _py_requirement_names(text):
    names = set()
    for raw in text.splitlines():
        line = raw.split("#", 1)[0].strip()
        if not line or line.startswith("-"):
            continue
        name = re.split(r"[<>=!~\[\s;]", line, maxsplit=1)[0].strip().lower()
        if name:
            names.add(name)
    return names


def _pom_direct_deps(path):
    root = ET.parse(str(path)).getroot()
    ns = root.tag.split("}")[0] + "}" if root.tag.startswith("{") else ""
    deps = set()
    for dep in root.findall("%sdependencies/%sdependency" % (ns, ns)):
        gid = (dep.findtext("%sgroupId" % ns) or "").strip()
        aid = (dep.findtext("%sartifactId" % ns) or "").strip()
        if gid and aid:
            deps.add("%s:%s" % (gid, aid))
    return deps


def check_deps_frozen(root=None):
    """三份依赖清单都不许出现清单外的新依赖。"""
    base = Path(root) if root else ROOT
    problems, counts = [], []

    pkg_path = base / "frontend/package.json"
    if pkg_path.exists():
        data = json.loads(pkg_path.read_text(encoding="utf-8"))
        for key, allowed in (("dependencies", FROZEN_FRONTEND_DEPS),
                             ("devDependencies", FROZEN_FRONTEND_DEV_DEPS)):
            names = set(data.get(key) or {})
            counts.append("%s %d" % (key, len(names)))
            for name in sorted(names - allowed):
                problems.append("frontend/package.json 的 %s 出现清单外的 %s → %s"
                                % (key, name, FROZEN_DEP_HINT))
            for name in sorted(allowed - names):
                problems.append("frontend/package.json 的 %s 少了已批准的 %s → 补回那一行"
                                % (key, name))
    else:
        problems.append("缺少 frontend/package.json → 判不了依赖，不能当通过")

    pom_path = base / "backend/pom.xml"
    if pom_path.exists():
        names = _pom_direct_deps(pom_path)
        counts.append("pom %d" % len(names))
        for name in sorted(names - FROZEN_BACKEND_DEPS):
            problems.append("backend/pom.xml 出现清单外的 %s → %s" % (name, FROZEN_DEP_HINT))
        for name in sorted(FROZEN_BACKEND_DEPS - names):
            problems.append("backend/pom.xml 少了已批准的 %s → 补回那一行" % name)
    else:
        problems.append("缺少 backend/pom.xml → 判不了依赖，不能当通过")

    req_path = base / "ai-service/requirements.txt"
    if req_path.exists():
        names = _py_requirement_names(req_path.read_text(encoding="utf-8"))
        counts.append("requirements %d" % len(names))
        for name in sorted(names - FROZEN_PY_DEPS):
            problems.append("ai-service/requirements.txt 出现清单外的 %s → %s（该清单经人工逐项批准，ADR-0020）"
                            % (name, FROZEN_DEP_HINT))
    else:
        problems.append("缺少 ai-service/requirements.txt → 判不了依赖，不能当通过")

    detail = " / ".join(counts) if counts else "未找到依赖清单"
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，全部在冻结清单内", []


def check_api_prefix(root=None):
    """controller 的类级 @RequestMapping 必须落在 /api 下（基础设施路径除外）。"""
    base = Path(root) if root else ROOT
    ctrl = base / CONTROLLER_DIR
    if not ctrl.is_dir():
        return False, "缺少 %s" % CONTROLLER_DIR, ["缺少 %s" % CONTROLLER_DIR]
    problems, count = [], 0
    for p in sorted(ctrl.rglob("*.java")):
        rel = p.relative_to(base).as_posix()
        m = CLASS_MAPPING_RE.search(p.read_text(encoding="utf-8"))
        if not m:
            problems.append("%s 没有类级 @RequestMapping(\"/api/<模块>\") → 补上，路径不要散落在方法上" % rel)
            continue
        count += 1
        path = m.group(1)
        if path == "/api" or path.startswith("/api/") or path in API_PREFIX_EXEMPT:
            continue
        problems.append("%s 的 @RequestMapping(\"%s\") 不在 /api 下 → 改成 /api/<模块>（只有 %s 例外）"
                        % (rel, path, "、".join(sorted(API_PREFIX_EXEMPT))))
    detail = "%d 个 controller 的类级路径" % count
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，全部落在 /api 下", []


def check_controller_shape(root=None):
    """Controller 层只做三件事：接参、校验、转调；异常、Entity、Service 都不该出现在这里。"""
    base = Path(root) if root else ROOT
    ctrl = base / CONTROLLER_DIR
    if not ctrl.is_dir():
        return False, "缺少 %s" % CONTROLLER_DIR, ["缺少 %s" % CONTROLLER_DIR]
    problems, count = [], 0
    for p in sorted(ctrl.rglob("*.java")):
        rel = p.relative_to(base).as_posix()
        text = p.read_text(encoding="utf-8")
        count += 1
        if p.name.endswith("ServiceImpl.java") or p.name.endswith("Service.java"):
            problems.append("%s 是 Service 却放在 controller/ → 移到 service/impl/" % rel)
        if "Result.fail(" in text:
            problems.append("%s 里 Result.fail(...) → 业务失败抛 BusinessException(ResultCode.X)，由 GlobalExceptionHandler 统一转"
                            % rel)
        if re.search(r"import\s+org\.company\.nianglin\.entity\.", text):
            problems.append("%s 直接 import Entity → 返回 VO，转换放在 Service 或 VO 工厂里" % rel)
    detail = "扫描 %d 个 controller" % count
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，形态符合约定", []


def _call_text(text, start, limit=400):
    """从 `setItem(` 起截到配对的右括号，够判定写入的字段名即可。"""
    depth = 0
    for i in range(start, min(len(text), start + limit)):
        ch = text[i]
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return text[start:i + 1]
    return text[start:start + limit]


def check_storage_secrets(root=None):
    """localStorage / sessionStorage 不许写密码、证件号、未脱敏手机号。"""
    base = Path(root) if root else ROOT
    src = base / "frontend/src"
    if not src.is_dir():
        return False, "缺少 frontend/src", ["缺少 frontend/src"]
    problems, count = [], 0
    for p in sorted(list(src.rglob("*.js")) + list(src.rglob("*.vue"))):
        rel = p.relative_to(base).as_posix()
        if _in_tests(rel):
            continue
        text = p.read_text(encoding="utf-8")
        for m in STORAGE_WRITE_RE.finditer(text):
            count += 1
            stmt = _call_text(text, m.start())
            line = text.count("\n", 0, m.start()) + 1
            if STORAGE_SECRET_RE.search(stmt):
                problems.append("%s:%d 往 %s 写了敏感字段 → 密码 / 证件号 / 卡号一律不落浏览器存储"
                                % (rel, line, m.group(1)))
            elif STORAGE_PHONE_RE.search(stmt) and "mask" not in stmt.lower():
                problems.append("%s:%d 往 %s 写了未脱敏手机号 → 先过 MaskUtil 等价的前端脱敏再存"
                                % (rel, line, m.group(1)))
    detail = "扫描 %d 处存储写入" % count
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，无敏感字段", []


def check_map_boundary(root=None):
    """百度地图只允许出现在 ADR-0022 批准的两页。"""
    base = Path(root) if root else ROOT
    src = base / "frontend/src"
    if not src.is_dir():
        return False, "缺少 frontend/src", ["缺少 frontend/src"]
    problems = []
    present = [rel for rel in MAP_ALLOWED_IMPORTERS
               if (base / rel).exists()]
    for p in sorted(list(src.rglob("*.js")) + list(src.rglob("*.vue"))):
        rel = p.relative_to(base).as_posix()
        if _in_tests(rel) or rel in MAP_ALLOWED_IMPORTERS:
            continue
        text = p.read_text(encoding="utf-8")
        if MAP_REF_RE.search(text):
            problems.append("%s 引用了百度地图 → 只允许 %s（ADR-0022）；要放宽先改 ADR 再改这里"
                            % (rel, "、".join(sorted(MAP_ALLOWED_IMPORTERS))))
    detail = "%d/%d 个批准的地图消费点存在" % (len(present), len(MAP_ALLOWED_IMPORTERS))
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，无越界引用", []


def check_sql_binding(root=None):
    """MyBatis 里不许出现 ${} 拼接：一律 #{} 参数绑定或 LambdaQueryWrapper。"""
    base = Path(root) if root else ROOT
    main_dir = base / "backend/src/main"
    if not main_dir.is_dir():
        return False, "缺少 backend/src/main", ["缺少 backend/src/main"]
    problems, count = [], 0
    for p in sorted(main_dir.rglob("*.xml")):
        text = p.read_text(encoding="utf-8", errors="replace")
        if "${" in text and re.search(r"<(select|insert|update|delete)\b", text, re.I):
            problems.append("%s 的 SQL 里出现 ${} → 改成 #{} 参数绑定" % p.relative_to(base).as_posix())
    for p in sorted(main_dir.rglob("*.java")):
        text = p.read_text(encoding="utf-8", errors="replace")
        if "${" in text and re.search(r"@(Select|Insert|Update|Delete)\b", text):
            problems.append("%s 的注解 SQL 里出现 ${} → 改成 #{} 参数绑定；动态列名用白名单校验后再拼"
                            % p.relative_to(base).as_posix())
        count += 1
    detail = "扫描 %d 个 Java 源文件" % count
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，无 ${} 拼接", []


def check_transition_entry(root=None):
    """订单状态只有一个写入口：OrderTransitionService。

    这条此前是 doc-sync.md 里的一句「旁路写不出来就用 grep 自查」——
    把自查动作写成门禁，才不用每次靠人记得 grep。
    """
    base = Path(root) if root else ROOT
    main_dir = base / "backend/src/main"
    if not main_dir.is_dir():
        return False, "缺少 backend/src/main", ["缺少 backend/src/main"]
    entry = base / "backend/src/main/java/org/company/nianglin/service/support/OrderTransitionService.java"
    problems = []
    if not entry.exists():
        problems.append("缺少 OrderTransitionService.java → 状态流转的唯一入口不能消失")
    elif "canTransitTo" not in entry.read_text(encoding="utf-8"):
        problems.append("OrderTransitionService.java 里没有 canTransitTo(...) → 合法流转判定必须留在入口内")
    for p in sorted(main_dir.rglob("*.java")):
        # 入口自己的实现（OrderTransitionService / OrderTransitionServiceImpl）当然要写状态
        if p.name.startswith("OrderTransitionService"):
            continue
        text = p.read_text(encoding="utf-8", errors="replace")
        if "set(CompanionOrder::getStatus" in text:
            rel = p.relative_to(base).as_posix()
            problems.append("%s 用 lambda 直接写订单状态 → 改调 OrderTransitionService#transition(...)" % rel)
    detail = "扫描 %d 个 Java 源文件" % sum(1 for _ in main_dir.rglob("*.java"))
    if problems:
        return False, detail + "｜" + "；".join(problems[:6]), problems
    return True, detail + "，状态写入只有一个入口", []


GATE_IDS = ("secrets", "metric-dict", "faq", "error-codes", "page-codes", "role-codes",
            "state-colors", "md", "price-parity", "frontend-registrations", "frontend-bundle",
            "frontend-api", "css-tokens", "frontend-imports",
            "lockfiles", "deps-frozen", "api-prefix", "controller-shape",
            "storage-secrets", "map-boundary", "sql-binding", "transition-entry")


def main(argv=None):
    ap = argparse.ArgumentParser(description="静态门禁统一入口")
    ap.add_argument("--base", default=None, help="校验范围：某个 ref..HEAD；默认工作区 vs HEAD")
    ap.add_argument("--skip-faq", action="store_true", help="跳过 FAQ 锚点检查（--skip 的别名）")
    ap.add_argument("--strict-text", action="store_true", help="错误码含义文字不一致也算失败")
    ap.add_argument("--all-md", action="store_true", help="Markdown 校验覆盖仓库全部 .md（CI 用）")
    ap.add_argument(
        "--only",
        default="",
        help="只跑这些门禁，逗号分隔。可选：" + ",".join(GATE_IDS) + "（CI 按需取用，避免与既有 job 重复）",
    )
    ap.add_argument("--skip", default="", help="跳过这些门禁，逗号分隔")
    args = ap.parse_args(argv)

    only = [x.strip() for x in args.only.split(",") if x.strip()]
    skip = [x.strip() for x in args.skip.split(",") if x.strip()]
    if args.skip_faq and "faq" not in skip:
        skip.append("faq")
    for gid in only + skip:
        if gid not in GATE_IDS:
            ap.error("未知门禁 id：" + gid + "（可选：" + ",".join(GATE_IDS) + "）")

    def enabled(gid):
        if only:
            return gid in only
        return gid not in skip

    results = []

    def add(name, ok, detail):
        results.append((name, "PASS" if ok else "FAIL", detail))

    if enabled("secrets"):
        ok, detail = run_script("tools/check_secrets.py", "secrets")
        add("密钥体检", ok, detail)
    if enabled("metric-dict"):
        ok, detail = run_script("tools/check_metric_dict_parity.py", "metric")
        add("指标字典 parity", ok, detail)
    if enabled("faq"):
        ok, detail = run_script("tools/check_faq_anchors.py", "faq")
        add("FAQ 锚点", ok, detail)
    if enabled("error-codes"):
        ok, detail = check_error_codes(args.strict_text)
        add("错误码双向一致", ok, detail)
    if enabled("page-codes"):
        ok, detail, _ = check_page_codes()
        add("页面编号双向一致", ok, detail)
    if enabled("role-codes"):
        ok, detail, _ = check_role_codes()
        add("角色集合三处一致", ok, detail)
    if enabled("state-colors"):
        ok, detail, _ = check_state_colors()
        add("状态色表 ↔ 组件映射一致", ok, detail)
    if enabled("md"):
        ok, detail, _ = check_markdown(args.base, args.all_md)
        add("Markdown 三项校验", ok, detail)
    if enabled("price-parity"):
        ok, detail, _ = check_price_parity()
        add("价格口径一致", ok, detail)
    if enabled("frontend-registrations"):
        ok, detail = check_frontend_registrations()
        add("前端组件/图标注册表", ok, detail)
    if enabled("frontend-bundle"):
        ok, detail = check_frontend_bundle()
        add("首屏 JS 体积预算", ok, detail)
    if enabled("frontend-api"):
        ok, detail, _ = check_frontend_api()
        add("src/api 注册表", ok, detail)
    if enabled("css-tokens"):
        ok, detail, _ = check_css_tokens()
        add("设计令牌名有定义", ok, detail)
    if enabled("frontend-imports"):
        ok, detail, _ = check_frontend_imports()
        add("前端 import 收口", ok, detail)
    if enabled("lockfiles"):
        ok, detail, _ = check_lockfiles()
        add("lockfile 唯一", ok, detail)
    if enabled("deps-frozen"):
        ok, detail, _ = check_deps_frozen()
        add("依赖清单冻结", ok, detail)
    if enabled("api-prefix"):
        ok, detail, _ = check_api_prefix()
        add("接口 /api 前缀", ok, detail)
    if enabled("controller-shape"):
        ok, detail, _ = check_controller_shape()
        add("Controller 形态", ok, detail)
    if enabled("storage-secrets"):
        ok, detail, _ = check_storage_secrets()
        add("浏览器存储不含敏感字段", ok, detail)
    if enabled("map-boundary"):
        ok, detail, _ = check_map_boundary()
        add("地图渲染边界", ok, detail)
    if enabled("sql-binding"):
        ok, detail, _ = check_sql_binding()
        add("SQL 参数绑定", ok, detail)
    if enabled("transition-entry"):
        ok, detail, _ = check_transition_entry()
        add("订单状态唯一入口", ok, detail)

    print("=" * 74)
    print("静态门禁汇总（tools/ai_flow/gate_check.py）")
    if only:
        print("本次只跑：" + ",".join(only))
    elif skip:
        print("本次跳过：" + ",".join(skip))
    print("=" * 74)
    for name, res, detail in results:
        print("{:<16} {:<5} {}".format(name, res, detail))
    failed = [r for r in results if r[1] == "FAIL"]
    print("-" * 74)
    if failed:
        print("静态门禁：FAIL（" + str(len(failed)) + " 项未过）")
        return 1
    print("静态门禁：PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
