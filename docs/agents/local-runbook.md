# 本地运行与演示手册

> 本文件承接 README「快速开始」之后的**运维细节**：演示造数、跑测前置、常见坑、日志与基线复位。
> README 只留对外入口与快速开始，排障步骤一律放这里 —— 一处定义，免得两份命令各自漂移。
>
> 所有命令默认在**仓库根**执行；只有标注 `cd` 的步骤才切目录。

---

## 1 · 演示造数

仓库只带种子数据，演示大厅 / 履约风险条时需要把一部分 PENDING 订单的 `visit_time` 移到未来。
造数脚本放在本机未入库的 `presentation/` 目录（该目录被 `.gitignore` 排除，**不随仓库分发**），
所以它属于「演示环境准备」，不属于产品代码：

```powershell
cd presentation
$env:MYSQL_PASSWORD = '<本机 root 口令>'
python scripts/seed-hall-demo.py            # 应用演示态
python scripts/seed-hall-demo.py --rollback # 回滚到种子基线
```

**它只动 `visit_time` 一列**，可原样回滚。

> ⚠️ 跑 `mvn -B verify` 前必须先 `--rollback`：两条真实库测试
> （`OrderAccessMatrixTest.timeShouldUseDocumentedFormat`、
> `OperationsGapRealDbTest.seedDataShouldActuallyContainPendingOrders`）断言的是**种子基线**的
> `visit_time`，演示态会把它们移出断言窗口 → BUILD FAILURE（2 红）。
> 这不是测试不稳，恰恰是测试在锁真数据。

---

## 2 · 演示前 10 分钟自检

1. `python tools/e2e/l0_identity_gate.py` → 必须 **10/10**（确认 5 个进程在线，且 8080 / 8081 / 5141 上确实是本项目进程）。
2. 重新应用 `seed-hall-demo.py`（若此前跑过测试回滚了造数）。
3. 浏览器预登录 4 个角色（`admin` / `fam001` / `comp009` / `elder001`），确认 `GET /api/health` 返回 `UP`。

---

## 3 · 两个踩过的坑

### 3.1 Redis 服务壳显示 Running 但进程不存在

Windows 服务状态不可信，**以 `redis-cli ping` 返回 `PONG` 为准**。对不上时直接起进程：

```powershell
redis-server --port 6379 --appendonly no    # 后台常驻即可
```

否则所有 `@SpringBootTest` 会以 `Unable to connect to Redis` 失败，看起来像代码问题。

### 3.2 手工 `mysql < V*.sql` 之后又手工 DROP 表

应用启动时 Flyway 发现迁移表里已记录该版本，`CREATE TABLE IF NOT EXISTS` 会空转；
此时若手工删表，就出现「历史说有、实物没有」，测试报 `Table 'xxx' doesn't exist`。

正确做法是**重新执行同一份迁移脚本**补回结构。**不要**改 `flyway_schema_history`，
也**不要**手工删表。

---

## 4 · 日志轮转与清理

`logback-spring.xml` 已配置滚动（按天 + 50MB 分卷，全量日志保留 30 天 / 错误日志 60 天 / 总量上限 2GB），
不需要手工轮转。

`backend/logs/` 偶发膨胀的主因是 **surefire fork 与应用共写相对路径 `./logs`**
（测试栈帧混进 `nianglin-error.log`，属已知现象、非产品缺陷）。演示前若要展示日志目录，
可手动清空 `backend/logs/` —— **属删除操作，执行前自行确认**。

---

## 5 · 只增审计表的复位

跑测会在 `sys_login_log` / `sys_file` 两张只增审计表留痕。需要绝对干净的基线时：

```powershell
python tools/e2e/restore_clean_baseline.py
```

同样是删除操作，执行前先看它输出的计划（它会列出将删除的行数与水位）。

---

## 7 · 两个配置坑

### 7.1 运营参数优先于配置文件与环境变量

`sys_dict` 中 `dict_type='OPS_PARAM'` 且 `status=1` 的值**优先于** `application.yml`、启动参数与环境变量。
字典里一旦有值且启用，同名环境变量（如 `NIANGLIN_SMS_FREQUENCY_MISSEDDOSEDAILYCAP`、
`NIANGLIN_EXPORT_MAXROWS`）**不再生效**；只有把该字典行 `status=0` 停用后环境变量才兜底。

配错时先查：

```sql
SELECT dict_code, dict_value, status FROM sys_dict WHERE dict_type='OPS_PARAM';
```

不要先怀疑配置文件。字段级说明见 [`docs/api/08-admin.md`](../api/08-admin.md) §28.4。

### 7.2 删除 / 停用用药任务会「归还」当日短信额度

这是刻意行为，不是漏发：未发送的回执置 `VOIDED`，当日漏服短信额度回到可用。
存量孤儿回执用 `backend/sql/tools/cleanup_orphan_sms_logs.sql` 清理。

---

## 8 · 进程与端口自查

端口定义只有一处：[`README.md`](../../README.md) 的「技术形态」表。本节的命令只是**怎么确认它在跑**，
不重复端口号：

- MySQL —— `mysqladmin ping`
- Redis —— `redis-cli ping` 返回 `PONG`
- 后端 —— `GET /api/health` 返回 `UP`（地址见 README 技术形态表的后端行）
- AI 助手 —— 仅监听 `127.0.0.1`；`python -m app.selfcheck` 一键体检
- 前端 —— 浏览器打开首页，`/api` 自动代理到后端
