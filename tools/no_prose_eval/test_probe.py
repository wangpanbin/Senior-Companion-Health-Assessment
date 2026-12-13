#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""probe.py P3（页码归位 + 重载）的回归测试（纯 stdlib，不连数据库 / 浏览器）。

    python tools/no_prose_eval/test_probe.py
    python -m unittest tools.no_prose_eval.test_probe

P3 是静态探针，判据只有一条：**日期条件变化后排到第 1 页再请求**。
它曾经只认 `watch(dateXxx` 的字面写法，于是把 `watch([tab, dateRange], resetAndReload)`
这类等价写法全判成 FAIL（2026-12-13 的 9 臂实测里 6 臂误判，跨 A/B/C 三组）。
这里锁住四条：

1. 内联回调、命名处理器、`@change` 三种接线都算过。
2. 处理器里没有 `page.value = 1` 仍然要判失败（不能放宽成「有 watch 就给分」）。
3. 只监听 tab、不监听日期的，不算过。
4. 有 `page.value = 1` 但日期根本没接线，也不算过。
"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from probe import Probe  # noqa: E402


def p3(text):
    return [r for r in Probe(".", text=text).run() if r["id"].startswith("P3")][0]


INLINE = """
<script setup>
const dateRange = ref(null)
watch([tab, dateRange], () => {
  page.value = 1
  loadOrders()
})
</script>
"""

NAMED = """
<script setup>
const dateKey = computed(() => (dateRange.value || []).join('~'))
function resetAndReload() {
  page.value = 1
  loadOrders()
}
watch(tab, resetAndReload)
watch(dateKey, resetAndReload)
</script>
"""

CHANGE_ONLY = """
<template>
  <el-date-picker v-model="dateRange" @change="onDateChange" />
</template>
<script setup>
function onDateChange() {
  page.value = 1
  loadOrders()
}
</script>
"""

NO_RESET = """
<script setup>
watch([startDate, endDate], () => {
  loadOrders()
})
</script>
"""

TAB_ONLY = """
<script setup>
watch(tab, () => {
  page.value = 1
  loadOrders()
})
</script>
"""

UNWIRED = """
<script setup>
const dateRange = ref(null)
function loadOrders() {}
page.value = 1
</script>
"""


class P3Test(unittest.TestCase):
    def test_inline_watch_array(self):
        self.assertTrue(p3(INLINE)["ok"], p3(INLINE)["detail"])

    def test_named_handler(self):
        self.assertTrue(p3(NAMED)["ok"], p3(NAMED)["detail"])

    def test_change_binding(self):
        self.assertTrue(p3(CHANGE_ONLY)["ok"], p3(CHANGE_ONLY)["detail"])

    def test_handler_without_page_reset_fails(self):
        self.assertFalse(p3(NO_RESET)["ok"], p3(NO_RESET)["detail"])

    def test_tab_only_watch_fails(self):
        self.assertFalse(p3(TAB_ONLY)["ok"], p3(TAB_ONLY)["detail"])

    def test_unwired_date_fails(self):
        self.assertFalse(p3(UNWIRED)["ok"], p3(UNWIRED)["detail"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
