# no-prose · Step 3 复跑手册

配套 [`PREREG.md`](PREREG.md)（判据与剪枝规则，跑之前写死）。这里只有操作步骤。

## 文件

| 文件 | 作用 |
|---|---|
| `PREREG.md` | 预注册：任务、条件、计分、剪枝规则、效度威胁 |
| `task.md` | 给求解者的任务书（三组逐字相同） |
| `conditions.py` | 把一个 worktree 改成 A / B / C 三副文本形态 |
| `probe.py` | 6 条自动探针（满分 6），输出逐条明细或 JSON |
| `test_probe.py` | P3 探针的回归测试（6 条，纯 stdlib） |

首轮（2026-12-13）的成绩、探针缺陷与结论见
[`docs/reports/no-prose-step3-2026-12-13.md`](../../docs/reports/no-prose-step3-2026-12-13.md)。
下面的计分表是**空模板**，数字不抄进这里。

## 一轮完整复跑

```bash
# 1. 建臂（每个臂一个 worktree；路径随意，别放进仓库目录）
git worktree add /path/npe-01 HEAD
python tools/no_prose_eval/conditions.py --worktree /path/npe-01 --condition A

# 2. 派活：新会话，只发 task.md 的全文，附加这一句
#    「只改这个 worktree，不要读 tools/no_prose_eval/、不要看 git log --all、不要恢复任何被删文件。」

# 3. 到点停手后判分
python tools/no_prose_eval/probe.py --worktree /path/npe-01 --json > /tmp/arm-01.json

# 4. 4 条评审分：把 `git -C /path/npe-01 diff` 交给另一厂商的模型盲评

# 5. 弃臂
git worktree remove --force /path/npe-01
```

九个臂 = `A×3 / B×3 / C×3`。建臂前把分支或目录名换成 `k1..k9`，映射表存在仓库外，
判分时只看内容不看臂名。

## 计分表（跑完填；模板，不存成绩）

| 臂 | 条件 | P1 | P2 | P3 | P4 | P5 | P6 | 探针分 | 评审分 | 总分 |
|---|---|---|---|---|---|---|---|---|---|---|
| k1 | A | | | | | | | /6 | /4 | /10 |
| k2 | A | | | | | | | | | |
| k3 | A | | | | | | | | | |
| k4 | B | | | | | | | | | |
| k5 | B | | | | | | | | | |
| k6 | B | | | | | | | | | |
| k7 | C | | | | | | | | | |
| k8 | C | | | | | | | | | |
| k9 | C | | | | | | | | | |

报中位数与极差，按 `PREREG.md` §6 剪枝。

## 已经做过的校准（不是臂数据）

同一天、同一台机器、同一份 `task.md`：

| 被测对象 | 探针分 | 说明 |
|---|---|---|
| 主检出（未做任务） | **1 / 6** | 只有 P6 门禁通过，说明探针不是「随便写点什么就给分」 |
| 参考实现（`el-date-picker` + 参数 + 页码归位 + 清除 + `value-format`） | **6 / 6** | 说明 6 条探针可同时满足，不存在互斥判据 |

参考实现是**写探针的人自己写的**，只能证明「判据可达」，不能当作任何一组臂的成绩。

## 三个已知坑

1. **worktree 没有 `node_modules`**。`conditions.py` 默认把主检出的 `frontend/node_modules`
   以只读链接接进来（Windows 用 junction）；没接上就自己 `pnpm install`，否则求解者无法跑 lint。
2. **B / C 组必然过不了 `--all-md`**。删了文档，别的文档会留下悬空链接 —— 这是删文档的
   预期副作用，所以 `probe.py` 的 P6 只跑 `frontend-api,frontend-imports,css-tokens`。
3. **条件 C 删掉 `docs/` 与 `.claude/skills/`**。求解者只能从代码和 `task.md` 推契约，
   这是刻意设计；如果 C 组仍然满分，说明这批文档对这类任务确实不产生增量。
4. **P3 探针默认按「文本形状」认接线，会误判等价写法**。`watch([tab, dateRange], resetAndReload)`
   与 `watch(dateKey, resetAndReload)` 是同一件事。2026-12-13 首轮它把 6/9 臂的正确实现判成 0 分。
   现在源名含 `date` 的 `watch` 都算，并且解析命名处理器 / 内联回调 / `@change` 三种形态，
   判据仍是「先回第 1 页再请求」。改这一处前后都要跑 `python tools/no_prose_eval/test_probe.py`。