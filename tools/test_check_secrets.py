# -*- coding: utf-8 -*-
"""`tools/check_secrets.py` 规则回归测试（纯标准库，不连库、不联网）。

存在的理由：2026-12-15 归档的报告素材把一张 base64 PNG 内嵌进 SVG，图片数据里
恰好出现 `eyJ` 开头的长串，被 JWT 规则误判成真实 JWT，CI 的 secrets job 因此变红。
修法是把规则收窄成「三段点分」结构（真实 JWT 必有，base64 字母表本身不含 `.`）。
本测试同时锁住两侧：

1. base64 图片 / data URI 不得再被 ① 命中（防误报回归）；
2. 真实形态的 JWT（含 alg=none 空签名）仍必须命中（防收得过窄变成放行）。

用法：

    python -m unittest tools.test_check_secrets -v
"""

from __future__ import annotations

import os
import sys
import unittest

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from tools import check_secrets as secrets  # noqa: E402


class JwtRuleTest(unittest.TestCase):
    """① 疑似真实 JWT 规则的边界。"""

    def test_real_jwt_is_flagged(self):
        # 样本在运行时拼接：写死整串会被 check_secrets.py 自己当成真实 JWT 命中。
        header = "eyJhbGciOiJIUzI1NiJ9"
        payload = "eyJzdWIiOiIxMjM0NTY3ODkwIiwicm9sZSI6IkVMREVSIn0"
        signature = "SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
        token = ".".join([header, payload, signature])
        self.assertTrue(secrets.JWT.search(token), "标准三段式 JWT 必须命中")

    def test_jwt_with_empty_signature_is_flagged(self):
        header = "eyJhbGciOiJub25lIn0"
        payload = "eyJzdWIiOiIxMjM0NTY3ODkwIn0"
        token = ".".join([header, payload, ""])
        self.assertTrue(secrets.JWT.search(token), "alg=none 的空签名 JWT 也必须命中")

    def test_base64_image_data_is_not_flagged(self):
        """无点分结构的 base64 长串（哪怕以 eyJ 开头）不是 JWT。"""
        sample = (
            "iVBORw0KGgoAAAANSUhEUgAAAnMAAAGICAIAAAClb/EeAAD4TklEQVR42uz9d5Rl13UeiJ9008v5"
            "vcqhq6sjuhtoNCJBEmDOlEiRlCXZkj2esU2t8SyPZ2T/PLLlcfYsj2yPPQ6yPZYtK5GSTFJMIIiMBjqny"
            "eyJHHOGOPPls07yIKWZBnf2yvCZ0gdPZwbjJAIgvCFv9yEEM65LMuDbTjYpWVZRs"
        )
        self.assertIsNone(secrets.JWT.search(sample))

    def test_svg_data_uri_embedding_is_not_flagged(self):
        """回归样本形态：SVG 的 data URI 里塞 base64 图片（2026-12-15 CI 实际误报）。"""
        line = (
            '<image href="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAnMAAAGICAIAAAClb/'
            'EeAAD4TklEQVR42uz9d5Rl13UeiJ9008v5vcqhq6sjuhtoNCJBEmDOlEiRlCXZkj2esU2t8SyP'
            'eyJHHOGOPPls07yIKWZBnf2yvCZ0gdPZwbjJAIgvCFv9yEEM65LMuDbTjYpWVZRs" />'
        )
        self.assertIsNone(secrets.JWT.search(line))


if __name__ == "__main__":
    unittest.main()
