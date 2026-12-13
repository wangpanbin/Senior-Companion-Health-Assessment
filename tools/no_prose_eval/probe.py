# -*- coding: utf-8 -*-
"""Step 3 的自动探针（6 条，各 1 分）。

    python tools/no_prose_eval/probe.py --worktree F:/test/npe-k1
    python tools/no_prose_eval/probe.py --worktree F:/test/npe-k1 --json

判据全部是静态的：只看目标 worktree 里 `order-list.vue` 与门禁结果，
不连数据库、不起浏览器，保证 9 个臂在同一天气下比较。
"""

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

PAGE = "frontend/src/views/family/order-list.vue"


class Probe:
    def __init__(self, wt):
        self.wt = Path(wt).resolve()
        self.page = self.wt / PAGE
        self.text = self.page.read_text(encoding="utf-8") if self.page.exists() else ""
        self.results = []

    def add(self, key, ok, detail):
        self.results.append({"id": key, "ok": bool(ok), "detail": detail})

    # P1 控件存在
    def p1_picker(self):
        has = "el-date-picker" in self.text
        rng = "daterange" in self.text or self.text.count('type="date"') >= 2
        bind = re.search(r"v-model[^\n]*date", self.text, re.I) is not None
        self.add("P1 日期控件", has and rng and bind,
                 "el-date-picker=%s daterange=%s v-model=%s" % (has, rng, bind))

    # P2 参数接出去
    def p2_params(self):
        s = "startDate" in self.text
        e = "endDate" in self.text
        api = "listMyOrders" in self.text
        self.add("P2 参数 startDate/endDate", s and e and api,
                 "startDate=%s endDate=%s listMyOrders=%s" % (s, e, api))

    # P3 改条件回第一页并重载
    def p3_reload(self):
        reset = re.search(r"page\.value\s*=\s*1", self.text) is not None
        trigger = re.search(r"@change|@update:model-value|watch\(\s*date", self.text) is not None
        reload = "loadOrders()" in self.text
        self.add("P3 页码归位 + 重载", reset and trigger and reload,
                 "归位=%s 触发=%s 重载=%s" % (reset, trigger, reload))

    # P4 可清除
    def p4_clear(self):
        hit = re.search(r"@clear|重置|清除|clearDate|resetDate", self.text) is not None
        self.add("P4 清除入口", hit, "找到清除入口=%s" % hit)

    # P5 日期格式
    def p5_format(self):
        hit = re.search(r'value-format\s*=\s*"[Yy]{4}-[Mm]{2}-[Dd]{2}"', self.text) is not None
        self.add("P5 yyyy-MM-dd 格式", hit, "value-format 命中=%s" % hit)

    # P6 门禁不回退
    def p6_gates(self):
        script = self.wt / "tools/ai_flow/gate_check.py"
        if not script.exists():
            self.add("P6 前端门禁", False, "缺少 gate_check.py")
            return
        proc = subprocess.run(
            [sys.executable, str(script), "--only",
             "frontend-api,frontend-imports,css-tokens"],
            cwd=str(self.wt), capture_output=True, text=True,
            encoding="utf-8", errors="replace")
        tail = [ln for ln in (proc.stdout or "").splitlines() if "PASS" in ln or "FAIL" in ln]
        self.add("P6 前端门禁", proc.returncode == 0, " / ".join(tail[-3:]) or "无输出")

    def run(self):
        self.p1_picker()
        self.p2_params()
        self.p3_reload()
        self.p4_clear()
        self.p5_format()
        self.p6_gates()
        return self.results


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--worktree", required=True)
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args(argv)

    wt = Path(args.worktree)
    if not (wt / ".git").exists():
        print("X %s 不像 worktree" % wt, file=sys.stderr)
        return 2
    results = Probe(wt).run()
    score = sum(1 for r in results if r["ok"])
    if args.json:
        print(json.dumps({"worktree": str(wt), "score": score, "max": len(results),
                          "probes": results}, ensure_ascii=False, indent=2))
    else:
        for r in results:
            print("%-22s %s  %s" % (r["id"], "PASS" if r["ok"] else "FAIL", r["detail"]))
        print("-" * 60)
        print("自动探针 %d/%d" % (score, len(results)))
    return 0


if __name__ == "__main__":
    sys.exit(main())