#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gate_check.py「悬空路径」检查的回归测试（纯 stdlib，不连数据库 / 网络）。

从仓库根目录运行（两种写法等价）：

    python tools/ai_flow/test_gate_check.py
    python -m unittest tools.ai_flow.test_gate_check

导入 gate_check 只触发模块级常量与函数定义
（`if __name__ == "__main__"` 守卫在文件末尾），不会改任何文件。

覆盖三条曾经踩过的坑：

1. **被 .gitignore 忽略的文件不算悬空** —— 本地 `.env` 在 CI 的全新检出里
   不存在，但文档引用它是合法的（2026-11-23 实际把 CI 顶红的那次）。
2. **真·不存在的路径仍然要报** —— 不能因为放宽就把门禁放瞎。
3. **Windows 换行不能吃掉匹配** —— `text=True` 时 Python 把 \n 翻成 \r\n，
   git 的 --stdin 会把行尾 \r 当成路径的一部分，规则被静默跳过。
"""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

# 让本文件既能直接跑，也能被 `python -m unittest tools.ai_flow...` 收集
sys.path.insert(0, str(Path(__file__).resolve().parent))

import gate_check as gc  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[2]

BT = chr(96)


class GitIgnoredPathsTest(unittest.TestCase):
    """git_ignored_paths：规则本体在 .gitignore，脚本不再抄第二份。"""

    def test_ignored_env_file_is_reported_as_ignored(self):
        """ai-service/.env 被 .gitignore 忽略 —— 必须被识别成「忽略」。"""
        ignored = gc.git_ignored_paths(["ai-service/.env"])
        self.assertIn("ai-service/.env", ignored)

    def test_tracked_file_is_not_ignored(self):
        """已入库的文件不算被忽略 —— 否则门禁会把自己的源码当悬空。"""
        ignored = gc.git_ignored_paths(["frontend/package.json"])
        self.assertNotIn("frontend/package.json", ignored)

    def test_empty_input_returns_empty_set(self):
        self.assertEqual(gc.git_ignored_paths([]), set())

    def test_works_when_file_absent_on_disk(self):
        """被忽略的文件在 CI 上根本不存在 —— 判断不能依赖文件是否在磁盘上。"""
        with tempfile.TemporaryDirectory() as tmp:
            # 造一个独立的小仓库，复现 CI 的「全新检出」状态
            subprocess.run(["git", "init", "-q"], cwd=tmp, check=True)
            (Path(tmp) / ".gitignore").write_text("secret.env\n", encoding="utf-8")
            proc = subprocess.run(
                ["git", "check-ignore", "--stdin", "--no-index"],
                cwd=tmp,
                input=b"secret.env\n",
                capture_output=True,
            )
            self.assertEqual(proc.returncode, 0)
            self.assertIn(b"secret.env", proc.stdout)


class CheckMdPathsTest(unittest.TestCase):
    """check_md_paths：悬空路径判定。"""

    def test_ignored_path_is_not_dangling(self):
        """引用被 .gitignore 忽略的文件 → 不算悬空（CI 上它本来就不存在）。"""
        text = "见 " + BT + "ai-service/.env" + BT + " 与 " + BT + "ai-service/.env.example" + BT
        missing = gc.check_md_paths(text)
        self.assertNotIn("ai-service/.env", missing)

    def test_existing_path_is_not_dangling(self):
        """引用真实存在的文件 → 不算悬空。"""
        text = "见 " + BT + "frontend/package.json" + BT
        self.assertNotIn("frontend/package.json", gc.check_md_paths(text))

    def test_missing_path_is_still_dangling(self):
        """引用真·不存在的文件 → 必须报悬空（不能把门禁放瞎）。"""
        text = "见 " + BT + "docs/api/99-does-not-exist.md" + BT
        self.assertIn("docs/api/99-does-not-exist.md", gc.check_md_paths(text))

    def test_non_repo_path_is_skipped(self):
        """非仓库内前缀（如 https 链接）不在检查范围。"""
        text = "见 " + BT + "https://github.com/example/repo" + BT
        self.assertEqual(gc.check_md_paths(text), [])

    def test_duplicate_paths_are_deduped(self):
        """同一路径引用多次 → 只报一次。"""
        text = ("见 " + BT + "docs/api/99-missing.md" + BT + " 与 "
                + BT + "docs/api/99-missing.md" + BT)
        missing = gc.check_md_paths(text)
        self.assertEqual(missing.count("docs/api/99-missing.md"), 1)


class PathCheckExemptTest(unittest.TestCase):
    """path_check_exempt：历史存档豁免「悬空路径」，但圆栏照查。

    判据与 CHANGELOG.md 同一套：**快照类文档**引用当时的路径，
    文件后来被删/改名是文档的性质，不是错误。让快照随今天改名而失效
    等于篡改历史 —— 正确做法是新文档指向现在的位置。
    """

    def test_archive_dir_is_exempt(self):
        self.assertTrue(gc.path_check_exempt(
            "docs/plan/archive/2026-09-28-convergence-iteration.md"))

    def test_review_dir_is_exempt(self):
        self.assertTrue(gc.path_check_exempt("docs/review/2026-09-17-m2-auth.md"))

    def test_changelog_still_exempt(self):
        """旧的单文件豁免不能被目录级改动误伤。"""
        self.assertTrue(gc.path_check_exempt("CHANGELOG.md"))

    def test_projects_report_workspace_is_exempt(self):
        """报告素材归档工作区（sources/ 是仓库文档当时的拷贝）属快照类。"""
        self.assertTrue(gc.path_check_exempt(
            "projects/nianglin-final-report_20261209/sources/CHANGELOG.md"))

    def test_projects_prefix_lookalike_is_not_exempt(self):
        """`projects` 只看目录边界，`projectsomething/` 不在豁免内。"""
        self.assertFalse(gc.path_check_exempt("projectsomething/CHANGELOG.md"))

    def test_report_workspace_is_detected_by_marker(self):
        """报告素材工作区按 `.import-sources.lock` 标记识别（不限目录名）。"""
        import tempfile
        from pathlib import Path
        with tempfile.TemporaryDirectory() as tmp:
            ws = Path(tmp) / "anywhere-report"
            ws.mkdir()
            (ws / gc.REPORT_WORKSPACE_MARKER).write_text("", encoding="utf-8")
            self.assertTrue(gc.in_report_workspace(
                "anywhere-report/sources/CHANGELOG.md", tmp))
            self.assertFalse(gc.in_report_workspace("other/README.md", tmp))

    def test_normal_doc_is_not_exempt(self):
        """普通文档不豁免 —— 否则门禁就放瞎了。"""
        for rel in ("docs/api/README.md", "AGENTS.md", "docs/plan/README.md"):
            self.assertFalse(gc.path_check_exempt(rel), rel)

    def test_prefix_lookalike_is_not_exempt(self):
        """`docs/reviewsomething/` 不应被 `docs/review/` 前缀咒语命中。"""
        self.assertFalse(gc.path_check_exempt("docs/reviewsomething/x.md"))

    def test_exempt_dir_files_are_skipped_by_check_markdown(self):
        """端到端：存档文件里的悬空路径不进结果，圆栏检查不受影响。"""
        # 用仓库内真实存在的存档文件跑一遍（它在 2026-11-24 确实有悬空路径）
        rel = "docs/plan/archive/2026-09-28-convergence-iteration.md"
        if not (REPO_ROOT / rel).is_file():
            self.skipTest("存档文件已改名，跳过正向断言")
        ok, detail, _ = gc.check_markdown(None, all_md=True)
        self.assertNotIn(rel + " -> ", detail)


class MdSkipDirsTest(unittest.TestCase):
    """all_md_files 的跳过范围：根层级 `reports/` 跳，任意层级构建产物跳。

    2026-11-25 修的缺陷：早先用 `any(seg in MD_SKIP_DIRS for seg in parts[:-1])`
    做**任意层级**匹配，`reports` 把入库的正式报告目录 `docs/reports/`（28 份 .md）
    一起静默跳过了 —— 围栏检查与路径检查双双漏检。
    """

    def test_docs_reports_is_scanned(self):
        """`docs/reports/` 是入库的正式报告目录，必须在扫描范围内。"""
        files = gc.all_md_files()
        hits = [f for f in files if f.startswith("docs/reports/")]
        self.assertTrue(hits, "docs/reports/ 下的 .md 一份都没被扫到 —— 跳过逻辑误伤了")
        self.assertIn("docs/reports/README.md", hits)

    def test_root_reports_is_skipped(self):
        """根 `reports/` 是 Playwright / e2e 产物（.gitignore 已忽略），必须跳过。"""
        files = gc.all_md_files()
        leaked = [f for f in files if f.startswith("reports/")]
        self.assertEqual(leaked, [], "根 reports/ 下的 .md 不该被扫到")

    def test_build_output_dirs_skipped_at_any_depth(self):
        """构建产物目录名在**任意层级**都要跳（node_modules/target/dist 等）。"""
        files = gc.all_md_files()
        for seg in gc.MD_SKIP_ANY_DIRS:
            leaked = [f for f in files if seg in f.split("/")[:-1]]
            self.assertEqual(leaked, [], "%s 下的 .md 不该被扫到" % seg)


class CheckRoleCodesTest(unittest.TestCase):
    """check_role_codes：后端 RoleConstants ↔ 前端 store ROLES ↔ theme.js KNOWN_ROLES。

    角色是跨语言契约。后端加了角色而前端没跟上时，那个角色会**静默用错主色**
    （落回 :root 的家属端蓝），不报错、不红任何测试 —— 这正是这道门禁要治的病。
    """

    def test_three_sources_agree_in_current_repo(self):
        ok, detail, _ = gc.check_role_codes()
        self.assertTrue(ok, detail)

    def test_backend_all_is_parsed(self):
        roles, err = gc.read_backend_roles()
        self.assertEqual(err, "")
        self.assertEqual(roles, {"ELDER", "FAMILY", "COMPANION", "ADMIN"})

    def test_store_roles_are_parsed(self):
        roles, err = gc.read_store_roles()
        self.assertEqual(err, "")
        self.assertEqual(roles, {"ELDER", "FAMILY", "COMPANION", "ADMIN"})

    def test_theme_roles_are_parsed(self):
        roles, err = gc.read_theme_roles()
        self.assertEqual(err, "")
        self.assertEqual(roles, {"ELDER", "FAMILY", "COMPANION", "ADMIN"})

    def test_extra_frontend_role_is_reported(self):
        """前端多出一个后端没有的角色 → 必须报出来（这正是要拦的漂移）。"""
        original = gc.read_theme_roles

        def fake_theme_roles():
            return {"ELDER", "FAMILY", "COMPANION", "ADMIN", "NURSE"}, ""

        gc.read_theme_roles = fake_theme_roles
        try:
            ok, detail, _ = gc.check_role_codes()
        finally:
            gc.read_theme_roles = original
        self.assertFalse(ok)
        self.assertIn("NURSE", detail)

    def test_missing_frontend_role_is_reported(self):
        """前端少一个后端已有的角色 → 同样必须报出来。"""
        original = gc.read_theme_roles

        def fake_theme_roles():
            return {"ELDER", "FAMILY"}, ""

        gc.read_theme_roles = fake_theme_roles
        try:
            ok, detail, _ = gc.check_role_codes()
        finally:
            gc.read_theme_roles = original
        self.assertFalse(ok)
        self.assertIn("COMPANION", detail)

    def test_unreadable_source_returns_failure_not_pass(self):
        """读不到源文件时必须 FAIL —— 不能把「查不了」当成「没问题」。"""
        original = gc.read_backend_roles

        def fake_backend_roles():
            return set(), "找不到文件"

        gc.read_backend_roles = fake_backend_roles
        try:
            ok, detail, _ = gc.check_role_codes()
        finally:
            gc.read_backend_roles = original
        self.assertFalse(ok)


class CheckStateColorsTest(unittest.TestCase):
    """check_state_colors：design.md §2.2 状态色表 ↔ NlStatusChip 的 SCOPES 映射。

    design.md §2.2 写着「**开发直接抄这张表**」—— 照抄的前提是它与真正生效的代码一致。
    漂了的后果是同一个「已完成」在订单 / 用药 / 消息三处不同色。
    """

    def test_current_repo_is_consistent(self):
        ok, detail, _ = gc.check_state_colors()
        self.assertTrue(ok, detail)

    def test_all_component_mappings_are_documented(self):
        """组件里的每一条 (scope, status) 都要在设计表里出现。"""
        scopes, err = gc.read_chip_scopes()
        self.assertEqual(err, "")
        rows, err = gc.read_design_state_rows()
        self.assertEqual(err, "")
        self.assertEqual(set(scopes) - set(rows), set())

    def test_all_design_rows_exist_in_component(self):
        """设计表里的每一行都要在组件里存在（表不能多写）。"""
        scopes, err = gc.read_chip_scopes()
        self.assertEqual(err, "")
        rows, err = gc.read_design_state_rows()
        self.assertEqual(err, "")
        self.assertEqual(set(rows) - set(scopes), set())

    def test_tone_vars_are_read_from_component_css(self):
        """tone → 颜色令牌的对应必须从组件自己的 CSS 里读，不在脚本里抄第二份。"""
        tone_vars, err = gc.read_chip_tone_vars()
        self.assertEqual(err, "")
        self.assertIn('success', tone_vars)
        self.assertIn('neutral', tone_vars)
        self.assertEqual(tone_vars['success'][0], '--nl-state-done')
        # neutral 档用的是 --nl-state-pending（不是 --nl-state-neutral）
        self.assertEqual(tone_vars['neutral'][0], '--nl-state-pending')

    def test_color_drift_is_reported(self):
        """组件改了颜色而表没改 → 必须报出来。"""
        original = gc.read_chip_scopes

        def fake_scopes():
            return {('order', 'COMPLETED'): 'info'}, ""

        gc.read_chip_scopes = fake_scopes
        try:
            ok, detail, _ = gc.check_state_colors()
        finally:
            gc.read_chip_scopes = original
        self.assertFalse(ok)
        self.assertIn("order/COMPLETED", detail)

    def test_missing_row_is_reported(self):
        """表里少一行 → 必须报出来（方向是「组件有设计表无」）。"""
        original = gc.read_design_state_rows

        def fake_rows():
            return {('order', 'COMPLETED'): ('--nl-state-done', '--nl-state-done-bg')}, ""

        gc.read_design_state_rows = fake_rows
        try:
            ok, detail, _ = gc.check_state_colors()
        finally:
            gc.read_design_state_rows = original
        self.assertFalse(ok)
        self.assertIn("组件有设计表无", detail)

    def test_extra_row_is_reported(self):
        """表里多一行（组件里没这条）→ 必须报出来（方向是「设计表有组件无」）。"""
        original = gc.read_chip_scopes

        def fake_scopes():
            return {('order', 'COMPLETED'): 'success'}, ""

        gc.read_chip_scopes = fake_scopes
        try:
            ok, detail, _ = gc.check_state_colors()
        finally:
            gc.read_chip_scopes = original
        self.assertFalse(ok)
        self.assertIn("设计表有组件无", detail)

    def test_unreadable_source_returns_failure_not_pass(self):
        """读不到源文件时必须 FAIL —— 不能把「查不了」当成「没问题」。"""
        original = gc.read_chip_scopes

        def fake_scopes():
            return {}, "找不到文件"

        gc.read_chip_scopes = fake_scopes
        try:
            ok, detail, _ = gc.check_state_colors()
        finally:
            gc.read_chip_scopes = original
        self.assertFalse(ok)


class PriceParityTest(unittest.TestCase):
    """check_price_parity：文档里的「带单位金额」必须落在 SKU 价格集合内（ADR-0025）。"""

    def test_normalize_money_strips_trailing_zeros(self):
        self.assertEqual("128", gc.normalize_money("128.00"))
        self.assertEqual("128", gc.normalize_money("128"))
        self.assertEqual("58.5", gc.normalize_money("58.50"))

    def test_sku_prices_are_parsed_from_v19(self):
        """真源解析：V19 种子必须解析出 6 个 SKU 的价格，否则门禁会静默放过一切。"""
        prices, err = gc.sku_prices()
        self.assertEqual("", err)
        self.assertIsNotNone(prices)
        # 6 个 base_price + 3 个非零 off_hours_extra（代办类是 0.00，归一后是 "0"）
        for expected in ("128", "98", "78", "68", "88", "58", "30"):
            self.assertIn(expected, prices, "V19 里应能解析到 %s" % expected)

    def test_current_repo_passes(self):
        ok, detail, _ = gc.check_price_parity()
        self.assertTrue(ok, detail)

    def test_unknown_amount_fails(self):
        """故意塞一个 999 元 → 必须 FAIL（并指出文件名），不能静默放过。"""
        # 探测文件是新建的 untracked 文件，把 git 过滤关掉才能扫到它
        original_globs, original_files = gc.PRICE_SCAN_GLOBS, gc.price_scan_files
        tmp = REPO_ROOT / "docs" / "api" / "_price_parity_probe.md"
        tmp.write_text("示例：这笔单 999 元。" + chr(10), encoding="utf-8")
        gc.PRICE_SCAN_GLOBS = ("docs/api/_price_parity_probe.md",)
        gc.price_scan_files = lambda: None
        try:
            ok, detail, diffs = gc.check_price_parity()
        finally:
            gc.PRICE_SCAN_GLOBS = original_globs
            gc.price_scan_files = original_files
            tmp.unlink(missing_ok=True)
        self.assertFalse(ok)
        self.assertTrue(diffs)
        self.assertIn("999", detail)

    def test_bare_numbers_without_unit_are_ignored(self):
        """不带单位的数字（距离 128 米 / 订单号片段）不能当成价格 —— 那会遍地误报。"""
        original_globs, original_files = gc.PRICE_SCAN_GLOBS, gc.price_scan_files
        tmp = REPO_ROOT / "docs" / "api" / "_price_parity_probe2.md"
        tmp.write_text("距陪诊地点约 128 米，超出 2000 米范围。" + chr(10), encoding="utf-8")
        gc.PRICE_SCAN_GLOBS = ("docs/api/_price_parity_probe2.md",)
        gc.price_scan_files = lambda: None
        try:
            ok, _detail, diffs = gc.check_price_parity()
        finally:
            gc.PRICE_SCAN_GLOBS = original_globs
            gc.price_scan_files = original_files
            tmp.unlink(missing_ok=True)
        self.assertTrue(ok)
        self.assertEqual([], diffs)

    def test_missing_source_fails_instead_of_passing(self):
        """读不到 V19 时必须 FAIL —— 不能把「查不了」当成「没问题」。"""
        original = gc.V19_SKY_SQL
        gc.V19_SKY_SQL = "backend/sql/_not_exists.sql"
        try:
            ok, _detail, _diffs = gc.check_price_parity()
        finally:
            gc.V19_SKY_SQL = original
        self.assertFalse(ok)


class FrontendApiRegistryTest(unittest.TestCase):
    """check_frontend_api：src/api 的模块必须能从 '@/api' 取到，文件头必须写清契约与模块号。"""

    def _tree(self, tmp, index_body, files):
        api = Path(tmp) / "frontend/src/api"
        api.mkdir(parents=True)
        (api / "index.js").write_text(index_body, encoding="utf-8")
        for name, body in files.items():
            (api / name).write_text(body, encoding="utf-8")
        return tmp

    HEADER = "/**" + chr(10) + " * 对应文档：docs/api/03-order.md" + chr(10) + " * 负责模块：M4" + chr(10) + " */" + chr(10)

    def test_clean_tree_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "export * as orderApi from './order'" + chr(10),
                       {"order.js": self.HEADER})
            ok, detail, _ = gc.check_frontend_api(tmp)
        self.assertTrue(ok, detail)

    def test_unregistered_module_fails(self):
        """新写了 scenario.js 却没补 index.js 出口 → 必须报（FE-10 那个坑）。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "export * as orderApi from './order'" + chr(10),
                       {"order.js": self.HEADER, "scenario.js": self.HEADER})
            ok, detail, problems = gc.check_frontend_api(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("scenario" in p for p in problems))
        self.assertIn("export * as scenarioApi", detail)

    def test_orphan_export_fails(self):
        """index.js 出口指向不存在的文件 → 必须报。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "export * as ghostApi from './ghost'" + chr(10), {})
            ok, _detail, problems = gc.check_frontend_api(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("ghost" in p for p in problems))

    def test_missing_header_fails(self):
        """文件头缺「负责模块」→ 必须报（只有「对应文档」不算齐全）。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "export * as orderApi from './order'" + chr(10),
                       {"order.js": "/**" + chr(10) + " * 对应文档：docs/api/03-order.md" + chr(10) + " */" + chr(10)})
            ok, _detail, problems = gc.check_frontend_api(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("负责模块" in p for p in problems))


class CssTokenTest(unittest.TestCase):
    """check_css_tokens：组件里 var(--nl-*) 的令牌必须真实存在。"""

    def _tree(self, tmp, scss, vue, vue_name="Widget.vue"):
        src = Path(tmp) / "frontend/src"
        (src / "styles").mkdir(parents=True)
        (src / "components").mkdir(parents=True)
        (src / "styles/index.scss").write_text(scss, encoding="utf-8")
        (src / "components" / vue_name).write_text(vue, encoding="utf-8")
        return tmp

    def test_declared_token_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, ":root { --nl-text-1: #101828; }",
                       "<style>.a{color:var(--nl-text-1)}</style>")
            ok, detail, _ = gc.check_css_tokens(tmp)
        self.assertTrue(ok, detail)

    def test_undeclared_token_fails(self):
        """写错一个字母的令牌名 → 必须报（有 fallback 时页面也看起来正常）。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, ":root { --nl-text-1: #101828; }",
                       "<style>.a{color:var(--nl-color-text-secondary,#909399)}</style>")
            ok, detail, problems = gc.check_css_tokens(tmp)
        self.assertFalse(ok)
        self.assertIn("--nl-color-text-secondary", detail)
        self.assertTrue(problems)

    def test_comment_mention_is_not_usage(self):
        """注释里提到旧令牌名不能算使用 —— 否则改完还要被迫保留定义。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, ":root { --nl-text-1: #101828; }",
                       "<style>/* 曾写成 var(--nl-bg-subtle, #f2f4f7) */"
                       ".a{color:var(--nl-text-1)}</style>")
            ok, detail, _ = gc.check_css_tokens(tmp)
        self.assertTrue(ok, detail)

    def test_runtime_set_property_token_passes(self):
        """组件用 setProperty 注入的令牌（量出来的高度）不算未定义，且允许留 fallback。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(
                tmp,
                ":root { --nl-text-1: #101828; }",
                "<script setup>root.style.setProperty('--nl-bar-h', h + 'px')</script>"
                + chr(10) + "<style>.a{height:var(--nl-bar-h, 52px)}</style>",
            )
            ok, detail, _ = gc.check_css_tokens(tmp)
        self.assertTrue(ok, detail)

    def test_fallback_on_declared_token_fails(self):
        """已定义的令牌还写 fallback → 必须报（兜底会把「名字写错」变成「看起来正常」）。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, ":root { --nl-text-1: #101828; }",
                       "<style>.a{color:var(--nl-text-1, #333)}</style>")
            ok, detail, _ = gc.check_css_tokens(tmp)
        self.assertFalse(ok)
        self.assertIn("fallback", detail)


class FrontendImportsTest(unittest.TestCase):
    """check_frontend_imports：axios 只在 utils/request.js，views/ 不直接取 request。"""

    def _tree(self, tmp, files):
        src = Path(tmp) / "frontend/src"
        (src / "utils").mkdir(parents=True)
        (src / "views").mkdir(parents=True)
        (src / "utils/request.js").write_text("import axios from 'axios'" + chr(10), encoding="utf-8")
        for rel, body in files.items():
            p = src / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(body, encoding="utf-8")
        return tmp

    def test_clean_tree_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"api/order.js": "import request from '@/utils/request'" + chr(10)})
            ok, detail, _ = gc.check_frontend_imports(tmp)
        self.assertTrue(ok, detail)

    def test_direct_axios_import_fails(self):
        """绕过 utils/request 直连 axios → 拦截器的刷新 / 拆包 / 提示全部失效。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"api/order.js": "import axios from 'axios'" + chr(10)})
            ok, _detail, problems = gc.check_frontend_imports(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("axios" in p for p in problems))

    def test_view_reaching_request_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"views/home.vue": "<script setup>import request from '@/utils/request'</script>"})
            ok, _detail, problems = gc.check_frontend_imports(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("views/home.vue" in p for p in problems))


class LockfileGateTest(unittest.TestCase):
    """check_lockfiles：仓库只允许一份 lockfile。"""

    def _repo(self, tmp, files):
        subprocess.run(["git", "init", "-q"], cwd=tmp, check=True, capture_output=True)
        for rel in files:
            p = Path(tmp) / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text("", encoding="utf-8")
        subprocess.run(["git", "add", "-A"], cwd=tmp, check=True, capture_output=True)
        return tmp

    def test_only_frontend_pnpm_lockfile_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._repo(tmp, ["frontend/pnpm-lock.yaml"])
            ok, detail, _ = gc.check_lockfiles(tmp)
        self.assertTrue(ok, detail)

    def test_root_pnpm_lockfile_fails(self):
        """仓库根又生成一份 pnpm-lock.yaml → 必须报（两份 lockfile 会各自漂移）。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._repo(tmp, ["frontend/pnpm-lock.yaml", "pnpm-lock.yaml"])
            ok, _detail, problems = gc.check_lockfiles(tmp)
        self.assertFalse(ok)
        self.assertTrue(any(p.startswith("pnpm-lock.yaml") for p in problems))

    def test_package_lock_fails(self):
        """混入 package-lock.json → 必须报，并指出唯一允许的位置。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._repo(tmp, ["frontend/pnpm-lock.yaml", "presentation/package-lock.json"])
            ok, detail, _ = gc.check_lockfiles(tmp)
        self.assertFalse(ok)
        self.assertIn("frontend/pnpm-lock.yaml", detail)


class DepsFrozenGateTest(unittest.TestCase):
    """check_deps_frozen：三份依赖清单都不许出现清单外的新依赖。"""

    POM = ("<project><dependencies>"
           "<dependency><groupId>g</groupId><artifactId>a</artifactId></dependency>"
           "</dependencies></project>")

    def _tree(self, tmp, deps, dev, pom_xml, req):
        pkg = Path(tmp) / "frontend/package.json"
        pkg.parent.mkdir(parents=True, exist_ok=True)
        pkg.write_text(
            '{"dependencies": %s, "devDependencies": %s}'
            % (json.dumps(deps), json.dumps(dev)), encoding="utf-8")
        (Path(tmp) / "backend").mkdir(parents=True, exist_ok=True)
        (Path(tmp) / "backend/pom.xml").write_text(pom_xml, encoding="utf-8")
        (Path(tmp) / "ai-service").mkdir(parents=True, exist_ok=True)
        (Path(tmp) / "ai-service/requirements.txt").write_text(req, encoding="utf-8")
        return tmp

    def _patch(self, deps, dev, pom, req):
        originals = (gc.FROZEN_FRONTEND_DEPS, gc.FROZEN_FRONTEND_DEV_DEPS,
                     gc.FROZEN_BACKEND_DEPS, gc.FROZEN_PY_DEPS)
        gc.FROZEN_FRONTEND_DEPS = frozenset(deps)
        gc.FROZEN_FRONTEND_DEV_DEPS = frozenset(dev)
        gc.FROZEN_BACKEND_DEPS = frozenset(pom)
        gc.FROZEN_PY_DEPS = frozenset(req)
        return originals

    def _restore(self, originals):
        (gc.FROZEN_FRONTEND_DEPS, gc.FROZEN_FRONTEND_DEV_DEPS,
         gc.FROZEN_BACKEND_DEPS, gc.FROZEN_PY_DEPS) = originals

    def test_all_within_allowlist_passes(self):
        originals = self._patch(["vue"], ["vite"], ["g:a"], ["fastapi"])
        try:
            with tempfile.TemporaryDirectory() as tmp:
                self._tree(tmp, {"vue": "^3"}, {"vite": "^6"}, self.POM, "fastapi>=0.110\n")
                ok, detail, _ = gc.check_deps_frozen(tmp)
        finally:
            self._restore(originals)
        self.assertTrue(ok, detail)

    def test_new_frontend_dependency_fails(self):
        """悄悄 pnpm add 一个新包 → 必须报，并给出「报批后登记清单」的动作。"""
        originals = self._patch(["vue"], ["vite"], ["g:a"], ["fastapi"])
        try:
            with tempfile.TemporaryDirectory() as tmp:
                self._tree(tmp, {"vue": "^3", "lodash": "^4"}, {"vite": "^6"}, self.POM, "fastapi>=0.110\n")
                ok, _detail, problems = gc.check_deps_frozen(tmp)
        finally:
            self._restore(originals)
        self.assertFalse(ok)
        self.assertTrue(any("lodash" in p for p in problems))
        self.assertTrue(any("FROZEN_" in p for p in problems))

    def test_new_backend_dependency_fails(self):
        originals = self._patch(["vue"], ["vite"], ["g:a"], ["fastapi"])
        pom = ("<project><dependencies>"
               "<dependency><groupId>g</groupId><artifactId>a</artifactId></dependency>"
               "<dependency><groupId>evil</groupId><artifactId>lib</artifactId></dependency>"
               "</dependencies></project>")
        try:
            with tempfile.TemporaryDirectory() as tmp:
                self._tree(tmp, {"vue": "^3"}, {"vite": "^6"}, pom, "fastapi>=0.110\n")
                ok, _detail, problems = gc.check_deps_frozen(tmp)
        finally:
            self._restore(originals)
        self.assertFalse(ok)
        self.assertTrue(any("evil:lib" in p for p in problems))

    def test_new_python_dependency_fails(self):
        """ai-service 清单经人工逐项批准，多一行就要红。"""
        originals = self._patch(["vue"], ["vite"], ["g:a"], ["fastapi"])
        try:
            with tempfile.TemporaryDirectory() as tmp:
                self._tree(tmp, {"vue": "^3"}, {"vite": "^6"}, self.POM,
                           "fastapi>=0.110\npyyaml>=6\n")
                ok, _detail, problems = gc.check_deps_frozen(tmp)
        finally:
            self._restore(originals)
        self.assertFalse(ok)
        self.assertTrue(any("pyyaml" in p for p in problems))


class ApiPrefixGateTest(unittest.TestCase):
    """check_api_prefix：controller 的类级路径必须落在 /api 下。"""

    def _tree(self, tmp, files):
        ctrl = Path(tmp) / gc.CONTROLLER_DIR
        for rel, body in files.items():
            p = ctrl / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(body, encoding="utf-8")
        return tmp

    def test_api_path_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"OrderController.java":
                             '@RestController\n@RequestMapping("/api/order")\nclass OrderController {}'})
            ok, detail, _ = gc.check_api_prefix(tmp)
        self.assertTrue(ok, detail)

    def test_path_without_api_prefix_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"OrderController.java":
                             '@RestController\n@RequestMapping("/order")\nclass OrderController {}'})
            ok, _detail, problems = gc.check_api_prefix(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("/api/<模块>" in p for p in problems))

    def test_infra_path_is_exempt(self):
        """/sse 与 /uploads 不是业务接口，豁免；但 /apiary 这类前缀伪装不算 /api。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {
                "MessageSseController.java": '@RequestMapping("/sse")\nclass A {}',
                "UploadRedirectController.java": '@RequestMapping("/uploads")\nclass B {}',
                "FakeController.java": '@RequestMapping("/apiary")\nclass C {}',
            })
            ok, _detail, problems = gc.check_api_prefix(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("FakeController" in p for p in problems))
        self.assertFalse(any("MessageSseController" in p for p in problems))

    def test_missing_class_level_mapping_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"NoPrefixController.java": "@RestController\nclass D {}"})
            ok, _detail, problems = gc.check_api_prefix(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("没有类级" in p for p in problems))


class ControllerShapeGateTest(unittest.TestCase):
    """check_controller_shape：Controller 不吞异常、不放 Service、不直接吐 Entity。"""

    def _tree(self, tmp, files):
        ctrl = Path(tmp) / gc.CONTROLLER_DIR
        for rel, body in files.items():
            p = ctrl / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(body, encoding="utf-8")
        return tmp

    def test_clean_controller_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"OrderController.java":
                             "@RestController\n@RequestMapping(\"/api/order\")\nclass A {\n"
                             "  public Result<OrderVO> x() { return Result.success(s.ok()); }\n}"})
            ok, detail, _ = gc.check_controller_shape(tmp)
        self.assertTrue(ok, detail)

    def test_result_fail_in_controller_fails(self):
        """Controller 里 return Result.fail —— 异常没走 GlobalExceptionHandler。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"BadController.java":
                             "@RequestMapping(\"/api/x\")\nclass B {\n"
                             "  public Result<?> x() { return Result.fail(ResultCode.PARAM_ERROR); }\n}"})
            ok, _detail, problems = gc.check_controller_shape(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("BusinessException" in p for p in problems))

    def test_entity_import_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"LeakyController.java":
                             "import org.company.nianglin.entity.CompanionOrder;\n"
                             "@RequestMapping(\"/api/x\")\nclass C {}"})
            ok, _detail, problems = gc.check_controller_shape(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("Entity" in p for p in problems))

    def test_service_impl_in_controller_dir_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"OrderServiceImpl.java": "class OrderServiceImpl {}"})
            ok, _detail, problems = gc.check_controller_shape(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("service/impl" in p for p in problems))


class StorageSecretsGateTest(unittest.TestCase):
    """check_storage_secrets：浏览器存储不落密码 / 证件号 / 未脱敏手机号。"""

    def _tree(self, tmp, body, name="views/Panel.vue"):
        p = Path(tmp) / "frontend/src" / name
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(body, encoding="utf-8")
        return tmp

    def test_flag_value_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "<script setup>localStorage.setItem(KEY, String(!!enabled))</script>")
            ok, detail, _ = gc.check_storage_secrets(tmp)
        self.assertTrue(ok, detail)

    def test_masked_phone_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "<script setup>localStorage.setItem(KEY, maskPhone(u.phone))</script>")
            ok, detail, _ = gc.check_storage_secrets(tmp)
        self.assertTrue(ok, detail)

    def test_password_in_storage_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "<script setup>localStorage.setItem('u', JSON.stringify({ password: p }))</script>")
            ok, _detail, problems = gc.check_storage_secrets(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("敏感字段" in p for p in problems))

    def test_unmasked_phone_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "<script setup>sessionStorage.setItem('u', JSON.stringify({ phone: u.phone }))</script>")
            ok, _detail, problems = gc.check_storage_secrets(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("未脱敏手机号" in p for p in problems))

    def test_test_fixture_is_skipped(self):
        """测试夹具里出现 password 不算违规 —— 否则为了过门禁要给测试改名。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, "localStorage.setItem('u', JSON.stringify({ password: 'x' }))",
                       name="__tests__/panel.test.js")
            ok, detail, _ = gc.check_storage_secrets(tmp)
        self.assertTrue(ok, detail)


class MapBoundaryGateTest(unittest.TestCase):
    """check_map_boundary：百度地图只在 ADR-0022 批准的两页出现。"""

    def _tree(self, tmp, files):
        for rel, body in files.items():
            p = Path(tmp) / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(body, encoding="utf-8")
        return tmp

    def test_approved_page_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"frontend/src/views/family/order-detail.vue":
                             "<script setup>import NlMapPanel from '@/components/NlMapPanel.vue'</script>"})
            ok, detail, _ = gc.check_map_boundary(tmp)
        self.assertTrue(ok, detail)

    def test_new_consumer_fails(self):
        """在老人端页面顺手放一张地图 → 必须报（ELDER 不渲染地图是产品边界）。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"frontend/src/views/elder/medication.vue":
                             "<script setup>import NlMapPanel from '@/components/NlMapPanel.vue'</script>"})
            ok, _detail, problems = gc.check_map_boundary(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("ADR-0022" in p for p in problems))


class SqlBindingGateTest(unittest.TestCase):
    """check_sql_binding：mapper 里不许 ${} 拼接。"""

    def _tree(self, tmp, files):
        for rel, body in files.items():
            p = Path(tmp) / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(body, encoding="utf-8")
        return tmp

    def test_bound_parameter_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"backend/src/main/resources/mapper/OrderMapper.xml":
                             "<mapper><select>SELECT * FROM t WHERE id = #{id}</select></mapper>"})
            ok, detail, _ = gc.check_sql_binding(tmp)
        self.assertTrue(ok, detail)

    def test_interpolated_xml_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"backend/src/main/resources/mapper/OrderMapper.xml":
                             "<mapper><select>SELECT * FROM t ORDER BY ${column}</select></mapper>"})
            ok, _detail, problems = gc.check_sql_binding(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("${}" in p for p in problems))

    def test_interpolated_annotation_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"backend/src/main/java/X/Mapper.java":
                             '@Select("SELECT * FROM t ORDER BY ${column}")\n'
                             "public interface Mapper {}"})
            ok, _detail, problems = gc.check_sql_binding(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("注解 SQL" in p for p in problems))


class TransitionEntryGateTest(unittest.TestCase):
    """check_transition_entry：订单状态只有一个写入口。"""

    ENTRY = ("backend/src/main/java/org/company/nianglin/"
             "service/support/OrderTransitionService.java")

    def _tree(self, tmp, files):
        for rel, body in files.items():
            p = Path(tmp) / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(body, encoding="utf-8")
        return tmp

    def test_entry_only_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {self.ENTRY: "boolean ok = from.canTransitTo(target);"})
            ok, detail, _ = gc.check_transition_entry(tmp)
        self.assertTrue(ok, detail)

    def test_lambda_write_fails(self):
        """在别的 Service 里用 lambda 改状态 → 必须报（这条以前只写在 doc-sync 的自查句里）。"""
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {
                self.ENTRY: "from.canTransitTo(target);",
                "backend/src/main/java/org/company/nianglin/service/impl/OrderServiceImpl.java":
                    "orderMapper.update(order, Wrappers.lambdaUpdate().set(CompanionOrder::getStatus, 'DONE'));",
            })
            ok, _detail, problems = gc.check_transition_entry(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("OrderTransitionService#transition" in p for p in problems))

    def test_missing_entry_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._tree(tmp, {"backend/src/main/java/X/Other.java": "class Other {}"})
            ok, _detail, problems = gc.check_transition_entry(tmp)
        self.assertFalse(ok)
        self.assertTrue(any("唯一入口" in p for p in problems))


if __name__ == "__main__":
    unittest.main(verbosity=2)

