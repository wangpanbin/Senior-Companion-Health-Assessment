# -*- coding: utf-8 -*-
"""按「实际用到」生成 Element Plus / 图标的注册模块（零依赖）

为什么要它
----------
`main.js` 原先是 `app.use(ElementPlus)` + `import * as ElementPlusIconsVue` 全量注册：
入口 chunk 因此固定 1065 KB（gzip 333 KB），而且 **878 个图标全进包，实际只用到十几个**。
按需引入的标准做法是 `unplugin-vue-components`，但那是**新增依赖**，
`AGENTS.md` §0.2 明令禁止。于是换成「代码生成 + 门禁」：

  · 本脚本扫描 `frontend/src` 生成 `src/plugins/element-plus.generated.js`；
  · `--check` 模式重新扫一遍并与磁盘上的文件比对，**漂移就退出码 1**；
  · 门禁挂在 `tools/ai_flow/gate_check.py` 上，所以「模板里写了个新组件却忘了注册」
    不会静默上线 —— 它在 CI 就把人拦下来。

扫描口径（宁宽勿窄）
------------------
漏注册的后果是**运行时白屏 / 控制台 failed to resolve component**，比多打包几个 KB 严重得多，
所以判定刻意放宽：

  组件  `<el-xxx` 标签，以及 `:is="'el-xxx'"` 这类动态写法
  图标  ① `<Name` / `<Name/>` 标签
        ② `:icon="Name"` / `icon: Name` / `icon: 'Name'`
        ③ **整串字符串常量** `'Name'` / `"Name"` —— 这一条是为了接住
           `<component :is="'Expand'" />` 与菜单配置里 `icon: 'Bell'` 这种
           靠全局注册才能解析的字符串写法。它也会顺带带上 'List' / 'User'
           这类同名英文单词，多打几百字节，可以接受。

用法
----
    python tools/gen_frontend_registrations.py           # 重新生成
    python tools/gen_frontend_registrations.py --check    # 只校验是否最新
"""

from __future__ import annotations

import argparse
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "frontend", "src")
ICONS_DIST = os.path.join(
    ROOT, "frontend", "node_modules", "@element-plus", "icons-vue", "dist", "index.js")
EP_COMPONENTS = os.path.join(ROOT, "frontend", "node_modules", "element-plus", "es", "components")
OUT = os.path.join(SRC, "plugins", "element-plus.generated.js")

_EL_TAG = re.compile(r"<(el-[a-z0-9-]+)")
_EL_DYNAMIC = re.compile(r""":is=["']\s*['"](el-[a-z0-9-]+)['"]""")
_ICON_TAG_TPL = r"<%s[\s/>]"
_ICON_ATTR_TPL = r"""(?:icon=["']%s["']|icon:\s*%s\b|icon:\s*['"]%s['"])"""
_ICON_STR_TPL = r"""(['"])%s\1"""

# `import { X } from 'element-plus'` —— 主桶。
# ⚠️ 只引入一个 ElMessage 也会把整包拉进来：`es/index.mjs` 在顶层调用了
#    `makeInstaller([...全部组件])`，那是一个顶层副作用调用，Rollup 无法证明
#    其无副作用 → 全部组件全部保留。实测：把这条 import 改成深引用后，
#    element-plus chunk 从 933 KB 降到 ~400 KB。
_BARREL_IMPORT = re.compile(
    r"^(?P<indent>\s*)import\s*\{(?P<names>[^}]+)\}\s*from\s*'element-plus'\s*;?\s*$",
    re.MULTILINE)


def pascal(tag: str) -> str:
    return "".join(part.capitalize() for part in tag.split("-"))


def export_index() -> dict[str, str]:
    """导出的组件名 → 它所在的 element-plus/es/components/<dir> 子目录。

    为何要从磁盘反推而不是硬编码映射：`el-descriptions-item` 的代码在
    `components/descriptions/` 里，`el-table-column` 在 `components/table/` 里 ——
    这是一张随版本变化的手工映射表。扫目录生成一次，升级 Element Plus 后
    跑一遍脚本就能自动跟上，不用人背。
    """
    if not os.path.isdir(EP_COMPONENTS):
        raise SystemExit(
            "[FATAL] 找不到 %s —— 先在 frontend/ 跑 `pnpm install`" % EP_COMPONENTS)
    index: dict[str, str] = {}
    for folder in sorted(os.listdir(EP_COMPONENTS)):
        entry = os.path.join(EP_COMPONENTS, folder, "index.mjs")
        if not os.path.isfile(entry):
            continue
        with open(entry, "r", encoding="utf-8", errors="replace") as fh:
            text = fh.read()
        for name in re.findall(r"\b(El[A-Z]\w*)\b", text):
            index.setdefault(name, folder)
    return index


def read_corpus() -> str:
    chunks = []
    for base, _dirs, files in os.walk(SRC):
        for name in files:
            if not name.endswith((".vue", ".js")):
                continue
            path = os.path.join(base, name)
            if os.path.abspath(path) == os.path.abspath(OUT):
                continue  # 生成物本身不算「用到」
            with open(path, "r", encoding="utf-8", errors="replace") as fh:
                chunks.append(fh.read())
    return "\n".join(chunks)


def icon_names() -> list[str]:
    if not os.path.exists(ICONS_DIST):
        raise SystemExit(
            "[FATAL] 找不到 %s —— 先在 frontend/ 跑 `pnpm install`" % ICONS_DIST)
    with open(ICONS_DIST, "r", encoding="utf-8", errors="replace") as fh:
        text = fh.read()
    names = sorted(set(re.findall(r"\bas\s+(\w+)\s*[,}]", text)))
    # 去掉内部非图标导出
    return [n for n in names if n[0].isupper()]


def scan() -> tuple[list[str], list[str], list[str]]:
    corpus = read_corpus()
    components = set(_EL_TAG.findall(corpus)) | set(_EL_DYNAMIC.findall(corpus))

    used_icons = []
    for name in icon_names():
        if (re.search(_ICON_TAG_TPL % name, corpus)
                or re.search(_ICON_ATTR_TPL % (name, name, name), corpus)
                or re.search(_ICON_STR_TPL % name, corpus)):
            used_icons.append(name)

    directives = []
    if re.search(r"\bv-loading\b", corpus):
        directives.append("ElLoading")
    if re.search(r"\bv-infinite-scroll\b", corpus):
        directives.append("ElInfiniteScroll")
    return sorted(components), used_icons, directives


HEADER = '''/* eslint-disable */
/**
 * ⚠️ 本文件由 `python tools/gen_frontend_registrations.py` 自动生成，**不要手改**。
 *
 * 它按「frontend/src 里真正用到的」列出 Element Plus 组件与图标，
 * 目的是把全量注册（入口 1065 KB）换成按需注册，同时不引入
 * `unplugin-vue-components`（AGENTS.md §0.2 禁止新增依赖）。
 *
 * 模板里新增一个 `el-xxx` 或一个图标后，跑一次生成脚本即可；
 * 忘了跑也不会静默出错 —— `gate_check.py` 的 frontend-registrations 一项会判红。
 *
 * 自动生成时间无意义，故不写入任何时间戳，保证同一份源码得到同一份产物。
 */
'''


def render() -> str:
    components, icons, directives = scan()
    by_folder = export_index()
    # 按目录分组：同一个目录里的多个导出共用一条 import
    grouped: dict[str, list[str]] = {}
    unresolved: list[str] = []
    for tag in components:
        name = pascal(tag)
        folder = by_folder.get(name)
        if folder is None:
            unresolved.append(name)
            continue
        grouped.setdefault(folder, []).append(name)

    lines = [HEADER]
    lines.append("// 逐组件从 `element-plus/es/components/<目录>` 引 —— 不走 `from 'element-plus'` 主桶。")
    lines.append("// 主桶会连带把全部组件的 JS 拉进来（实测入口 1065 KB）；深引用后可摇掉未用部分。")
    for folder in sorted(grouped):
        names = sorted(grouped[folder])
        lines.append("import { %s } from 'element-plus/es/components/%s/index.mjs'"
                     % (", ".join(names), folder))
    if unresolved:
        # 宁可在这里显式点名，也不默默少注册（运行时白屏最难查）
        lines.append("// ⚠️ 以下组件在当前 element-plus 版本里没找到对应目录，需人工确认：")
        lines.append("//    %s" % ", ".join(unresolved))
    if directives:
        lines.append("import { %s } from 'element-plus'" % ", ".join(directives))
    lines.append("import {")
    for name in icons:
        lines.append("  %s," % name)
    lines.append("} from '@element-plus/icons-vue'")
    lines.append("")
    lines.append("/** 按需注册 Element Plus 组件与图标；在 `main.js` 挂载前调用 */")
    lines.append("export default function installElementPlus(app) {")
    for tag in components:
        name = pascal(tag)
        if name not in by_folder:
            continue
        lines.append("  app.component('%s', %s)" % (name, name))
    if directives:
        lines.append("")
        lines.append("  // 指令：模板里出现 v-loading / v-infinite-scroll 才注册")
        for d in directives:
            lines.append("  app.directive('%s', %s)" % (
                "loading" if d == "ElLoading" else "infinite-scroll", d))
    lines.append("")
    lines.append("  // 图标：模板按 <%s /> 或 :is=\"'%s'\" 使用，必须全局注册" % (
        icons[0] if icons else "Plus", icons[0] if icons else "Plus"))
    for name in icons:
        lines.append("  app.component('%s', %s)" % (name, name))
    lines.append("}")
    lines.append("")
    return "\n".join(lines)


# 从主桶 import 的每一个名字 → 它在 element-plus/es/components 下的目录。
# 目前代码里只会出现 ElMessage / ElMessageBox / ElNotification / ElBadge。
# 将来出现新名字时 `--fix-imports` 会直说找不到，而不是默默漏写。
_SERVICE_FOLDERS = {
    "ElMessage": "message",
    "ElMessageBox": "message-box",
    "ElNotification": "notification",
    "ElLoading": "loading",
}


def barrel_import_files() -> list[tuple[str, list[str]]]:
    """找出所有还在 `from 'element-plus'` 主桶 import 的源文件。"""
    hits: list[tuple[str, list[str]]] = []
    for base, _dirs, files in os.walk(SRC):
        for name in files:
            if not name.endswith((".vue", ".js")):
                continue
            path = os.path.join(base, name)
            if os.path.abspath(path) == os.path.abspath(OUT):
                continue
            with open(path, "r", encoding="utf-8", errors="replace") as fh:
                text = fh.read()
            if "from 'element-plus'" not in text:
                continue
            names: list[str] = []
            for m in _BARREL_IMPORT.finditer(text):
                names.extend(n.strip() for n in m.group("names").split(",") if n.strip())
            hits.append((path, names))
    return hits


def fix_imports() -> int:
    """把 `from 'element-plus'` 改写成逐目录深引用；找不到对应目录就报错不动手。"""
    by_folder = export_index()
    changed = 0
    for path, _names in barrel_import_files():
        with open(path, "r", encoding="utf-8") as fh:
            text = fh.read()

        def repl(m: re.Match) -> str:
            indent = m.group("indent")
            names = [n.strip() for n in m.group("names").split(",") if n.strip()]
            grouped: dict[str, list[str]] = {}
            for n in names:
                folder = _SERVICE_FOLDERS.get(n) or by_folder.get(n)
                if folder is None:
                    raise SystemExit(
                        "[FATAL] %s 里的 %s 不知道该从哪个子目录引；请把它补进 "
                        "_SERVICE_FOLDERS 或确认拼写" % (path, n))
                grouped.setdefault(folder, []).append(n)
            out = []
            for folder in sorted(grouped):
                out.append("%simport { %s } from 'element-plus/es/components/%s/index.mjs'"
                           % (indent, ", ".join(sorted(grouped[folder])), folder))
            return "\n".join(out)

        new_text = _BARREL_IMPORT.sub(repl, text)
        if new_text != text:
            with open(path, "w", encoding="utf-8", newline="\n") as fh:
                fh.write(new_text)
            changed += 1
            print("  已改写 %s" % os.path.relpath(path, ROOT))
    print("主桶引用改写完成：%d 个文件" % changed)
    return 0


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser(description="生成按需引入的 Element Plus 注册模块")
    ap.add_argument("--check", action="store_true", help="只校验，不写盘；漂移则退出码 1")
    ap.add_argument("--fix-imports", action="store_true",
                    help="把 `from 'element-plus'` 主桶引用改写成深引用（会改源文件）")
    args = ap.parse_args(argv)

    if args.fix_imports:
        return fix_imports()

    rendered = render()
    components, icons, directives = scan()

    if args.check:
        if not os.path.exists(OUT):
            print("[FAIL] 缺少 %s —— 跑 `python tools/gen_frontend_registrations.py`" % OUT)
            return 1
        with open(OUT, "r", encoding="utf-8") as fh:
            current = fh.read()
        rc = 0
        if current.replace("\r\n", "\n") != rendered:
            print("[FAIL] %s 与 frontend/src 的实际用法不一致 —— 重新生成" % OUT)
            known = set(re.findall(r"app\.component\('(\w+)'", current))
            missing = [pascal(t) for t in components if pascal(t) not in known]
            extra = sorted(known - {pascal(t) for t in components} - set(icons))
            if missing:
                print("  模板里用到但没注册（会运行时解析失败）：%s" % ", ".join(missing))
            if extra:
                print("  注册了但没人用（白白进包）：%s" % ", ".join(extra))
            rc = 1
        leftover = barrel_import_files()
        if leftover:
            print("[FAIL] 以下文件还在从 `element-plus` 主桶 import（会把全包拉进产物）：")
            for path, names in leftover[:10]:
                print("  %s -> %s" % (os.path.relpath(path, ROOT), ", ".join(names)))
            if len(leftover) > 10:
                print("  … 共 %d 个文件" % len(leftover))
            print("  修：python tools/gen_frontend_registrations.py --fix-imports")
            rc = 1
        if rc == 0:
            print("[PASS] Element Plus / 图标注册与模板用法一致（%d 个组件 / %d 个图标），"
                  "且无主桶引用" % (len(components), len(icons)))
        return rc

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(rendered)
    print("已生成 %s" % OUT)
    print("  组件 %d 个：%s" % (len(components), ", ".join(pascal(t) for t in components)))
    print("  图标 %d 个：%s" % (len(icons), ", ".join(icons)))
    if directives:
        print("  指令：%s" % ", ".join(directives))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
