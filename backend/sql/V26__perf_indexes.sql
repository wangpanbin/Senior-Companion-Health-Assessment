-- =============================================================================
-- 银龄伴诊 —— 补齐 medication_task 的 plan_time 范围索引（V8 · 性能）
-- -----------------------------------------------------------------------------
-- 版本      : V26
-- 覆盖模块  : 运营驾驶舱 / 统计总览 / 漏服率 / 老人健康概览（只读查询，无行为变更）
-- 变更内容  : 1) medication_task 增加 idx_deleted_plan_time (deleted, plan_time)
--
-- 为什么现在加（不是拍脑袋「多加点索引总没错」）
-- ---------------------------------------------
-- 由 `tools/perf/perf_probe.py` 采集的基线（`docs/perf-baseline.md`）显示：
-- 以下四条聚合查询在 **MySQL 侧自己就花了 0.9–4.2ms**，占对应接口总耗时的大半：
--
--   · GET /api/statistics/overview          （按天服药三桶聚合）      2.68ms
--   · GET /api/statistics/medication-missed （同上，同一段 SQL）        3.15ms
--   · GET /api/admin/operations/exceptions  （漏服任务 × 订单 JOIN）   4.19ms
--   · GET /api/admin/operations/exceptions  （三桶计数）               0.90ms
--
-- 它们共同的长相是：
--
--   FROM medication_task WHERE deleted = 0 AND plan_time BETWEEN ? AND ?
--
-- 而 V1 建表时给 medication_task 的索引只有：
--
--   uk_plan_time          (plan_id, plan_time)   ← plan_time 在第 2 列，范围查询用不上
--   idx_elder_date_status (elder_id, plan_date, status)
--   idx_status_plan_time  (status, plan_time)    ← 首列是 status，本查询不过滤 status
--   idx_plan_date         (plan_date)            ← 查的是 plan_time，不是 plan_date
--   idx_plan_id           (plan_id)
--
-- 也就是说：**没有任何一条索引的首列能让 plan_time 的范围条件用上**。
-- EXPLAIN 实测（MySQL 8.0.42，种子数据 1710 行）：
--
--   type=ALL  possible_keys=NULL  key=NULL  rows=1710  Extra=Using where
--
-- 即每次聚合都全表扫一遍，一天的症状页面会扫 4–5 遍。
--
-- 为什么是 (deleted, plan_time) 而不是 (plan_time)
-- -----------------------------------------------
-- 这些查询**每一条**都带 `deleted = 0`（逻辑删除，见 StatisticsMapper 的
-- 「三条口径铁律」第 1 条）。把 deleted 放首列可以让等值前缀先收敛，
-- 再在第二列上走范围扫描；只建 (plan_time) 也能用，但 range 段里会夹着
-- 已删除行，需要额外回表过滤。
--
-- 注意：本迁移**只加索引，不改任何列、不碰数据**。加索引对查询结果零影响，
-- 只是让优化器多一个选择；因此不存在「影响现有业务逻辑」的可能。
--
-- 幂等：沿用 V6 起的信息schema 守卫写法 —— MySQL 8 不支持
--       `CREATE INDEX IF NOT EXISTS`，直接裸写 ALTER 会在重放时报 1061。
-- =============================================================================

SET @ddl := (
  SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `medication_task` ADD INDEX `idx_deleted_plan_time` (`deleted`, `plan_time`)',
    'DO 0')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'medication_task'
    AND INDEX_NAME = 'idx_deleted_plan_time'
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
