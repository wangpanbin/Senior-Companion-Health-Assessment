-- =============================================================================
-- V23 · 诊后清单（aftercare_checklist / report / advice / followup）
-- -----------------------------------------------------------------------------
-- 覆盖模块  : 诊后清单（docs/api/16-aftercare.md · ADR-0027）
-- 变更内容  : 1) 新建清单容器表 aftercare_checklist（一单一清单，唯一键 order_id）；
--             2) 新建三类条目表 aftercare_report / aftercare_advice / aftercare_followup；
--             3) 刷新 sys_file.biz_type 的**列注释**，纳入新增取值 AFTERCARE_REPORT
--                （只改元数据，不动类型与数据，幂等）。
--
-- 为什么是四张表而不是一张宽表：
--             三类条目的字段几乎没有重叠（报告有结果与参考范围、医嘱有药名与频次、
--             复诊有日期与状态）。塞进一张宽表会得到二十多个可空列，
--             而「哪些列对哪类条目有意义」只能靠应用层记 —— 那是必然会漂的口径。
--             容器表的存在是为了「一单一清单」这个唯一约束、打印单元与时间线单元，
--             以及最后修改人 / 时间（不建完整审计流，见 ADR-0027）。
--
-- 四条硬边界（见 docs/api/16-aftercare.md §〇）：
--   1. ADMIN 一律不可见（读也 403）—— 清单含检查报告原件与医嘱转述，属医疗信息，
--      比 ADR-0011 的「聊天仲裁只读」更严；
--   2. ELDER 只读，写操作由 ElderReadOnlyInterceptor 全局兜底，本模块不开豁免；
--   3. 医嘱要点入参只过 SensitiveWordUtil，不过 ComplianceCheckUtil
--      （医嘱转述是用户数据，平台不产生建议 —— ADR-0027 §四）；
--   4. 报告附件走专属端点，且 AFTERCARE_REPORT 必须进 UploadAccessGuardFilter
--      的受控读取名单，否则 /uploads/** 可直连，「ADMIN 不可见」形同虚设。
--
-- 回滚：
--   DROP TABLE IF EXISTS `aftercare_followup`;
--   DROP TABLE IF EXISTS `aftercare_advice`;
--   DROP TABLE IF EXISTS `aftercare_report`;
--   DROP TABLE IF EXISTS `aftercare_checklist`;
--   并把 sys_file.biz_type 的列注释改回 V13 的版本（去掉 AFTERCARE_REPORT）。
--
-- 回滚影响面：仅本四张表；不涉及 companion_order / sys_file 的数据与索引。
-- 回滚即丢失全部诊后记录且不可恢复，仅限开发 / 演示环境。
--
-- 种子数据  : **无**。诊后清单是用户产出（家属 / 陪诊员录入），
--             预置假数据只会在演示时把「查了什么、医生说了什么」变成假话 ——
--             而这恰恰是本功能唯一的存在理由。
--
-- @since ADR-0027 · 诊后清单
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- 1. aftercare_checklist —— 清单容器（一单一清单）
--
-- 唯一键只含 order_id、**不带 deleted**，判据见 docs/agents/database.md §5.1 三问：
--   · 这张表会不会被逻辑删除？**不会** —— 容器没有删除入口（只有备注更新），
--     条目的增删改不删容器；
--   · 同键重建是业务需求还是误操作？都不是 —— 一单一份清单是硬口径；
--   · 删除接口返回成功但同键插不进去，用户看到什么？不存在该场景。
-- 因此不加 deleted 到唯一键（那会让约束失去约束力）。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `aftercare_checklist` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`          BIGINT       NOT NULL                COMMENT '陪诊订单 ID（一单一清单的唯一真源）',
  `elder_id`          BIGINT       NOT NULL                COMMENT '就诊老人档案 ID（冗余自订单，用于归属校验与健康时间线聚合）',
  `family_id`         BIGINT       NOT NULL                COMMENT '下单家属用户 ID（冗余自订单）',
  `companion_id`      BIGINT                DEFAULT NULL   COMMENT '接单陪诊员用户 ID（冗余自订单；未接单为 NULL）',
  `remark`            VARCHAR(500)          DEFAULT NULL   COMMENT '整体备注（**用户输入，只过敏感词**）',
  `last_operator_id`  BIGINT                DEFAULT NULL   COMMENT '最后修改人用户 ID（不建完整审计流）',
  `last_operate_time` DATETIME              DEFAULT NULL   COMMENT '最后修改时间',
  `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`           TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0-未删除 1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_aftercare_order` (`order_id`),
  KEY `idx_aftercare_elder_time` (`elder_id`, `update_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
  COMMENT='诊后清单容器（一单一清单，ADR-0027）';

-- -----------------------------------------------------------------------------
-- 2. aftercare_report —— 检查报告条目
--
-- attachments 存 JSON 数组 [{fileId, url}]，最多 3 个（上限由应用层守，
-- 错误码 13007）。**url 仅作标识，不可直连** ——
-- AFTERCARE_REPORT 已被 UploadAccessGuardFilter 拦，读取走
-- GET /api/aftercare/report/{id}/attachment/{fileId}（服务端转发字节流）。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `aftercare_report` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `checklist_id`    BIGINT       NOT NULL                COMMENT '所属清单 ID',
  `order_id`        BIGINT       NOT NULL                COMMENT '订单 ID（冗余，便于按订单直查与越权校验）',
  `elder_id`        BIGINT       NOT NULL                COMMENT '就诊老人档案 ID（冗余）',
  `item_name`       VARCHAR(100) NOT NULL                COMMENT '检查项目名（**用户录入**，如「血常规」）',
  `result_text`     VARCHAR(500)          DEFAULT NULL   COMMENT '结果摘要（用户录入，平台不做任何解读）',
  `reference_range` VARCHAR(255)          DEFAULT NULL   COMMENT '参考范围（用户照抄报告原文）',
  `exam_date`       DATE                  DEFAULT NULL   COMMENT '检查日期',
  `hospital`        VARCHAR(100)          DEFAULT NULL   COMMENT '检查医院',
  `department`      VARCHAR(100)          DEFAULT NULL   COMMENT '检查科室',
  `attachments`     JSON                  DEFAULT NULL   COMMENT '附件数组 [{fileId, url}]，最多 3 个；url 不可直连',
  `sort_no`         INT          NOT NULL DEFAULT 0      COMMENT '展示排序（升序）',
  `operator_id`     BIGINT                DEFAULT NULL   COMMENT '录入人用户 ID',
  `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`         TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0-未删除 1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_report_checklist` (`checklist_id`, `deleted`),
  KEY `idx_report_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
  COMMENT='诊后清单 · 检查报告条目（ADR-0027）';

-- -----------------------------------------------------------------------------
-- 3. aftercare_advice —— 医嘱要点条目
--
-- content 是**家属 / 陪诊员转述的医生原话**，属用户数据：
-- 入参只过 SensitiveWordUtil（辱骂 / 违规引流），**不过** ComplianceCheckUtil
-- （医疗建议词表）。平台自产文案仍过医疗词表 —— 口径见 ADR-0027 §四。
--
-- idx_advice_medication 供「从订单转用药计划」的线索查询使用
-- （advice_type='MEDICATION' 优先于服务小结）。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `aftercare_advice` (
  `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `checklist_id`   BIGINT       NOT NULL                COMMENT '所属清单 ID',
  `order_id`       BIGINT       NOT NULL                COMMENT '订单 ID（冗余）',
  `elder_id`       BIGINT       NOT NULL                COMMENT '就诊老人档案 ID（冗余）',
  `advice_type`    VARCHAR(20)  NOT NULL                COMMENT '类型：MEDICATION-用药 / RECHECK-复查 / PRECAUTION-注意事项 / OTHER-其他',
  `medicine_name`  VARCHAR(100)          DEFAULT NULL   COMMENT '药名（用药类可填；用户录入）',
  `frequency`      VARCHAR(50)           DEFAULT NULL   COMMENT '频次（用户照抄医生交代，平台不生成）',
  `time_points`    VARCHAR(100)          DEFAULT NULL   COMMENT '时间点（逗号分隔，如 08:00,20:00）',
  `content`        VARCHAR(500) NOT NULL                COMMENT '要点正文（用户转述；**只过敏感词**）',
  `sort_no`        INT          NOT NULL DEFAULT 0      COMMENT '展示排序（升序）',
  `operator_id`    BIGINT                DEFAULT NULL   COMMENT '录入人用户 ID',
  `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`        TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0-未删除 1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_advice_checklist` (`checklist_id`, `deleted`),
  KEY `idx_advice_medication` (`order_id`, `advice_type`),
  CONSTRAINT `ck_aftercare_advice_type` CHECK (`advice_type` IN ('MEDICATION', 'RECHECK', 'PRECAUTION', 'OTHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
  COMMENT='诊后清单 · 医嘱要点条目（用户转述，ADR-0027）';

-- -----------------------------------------------------------------------------
-- 4. aftercare_followup —— 复诊条目
--
-- idx_followup_scan 是提醒扫描的驱动索引：
--   WHERE deleted = 0 AND status = 'PENDING' AND followup_date IN (今天, 明天)
-- 顺序刻意是 (followup_date, status, deleted) —— 先按日期收窄到两天，
-- 再按状态与删除标记过滤，避免扫全表。
--
-- status 只有三个取值，且 DONE / CANCELLED 是**终态**（不可改回 PENDING）。
-- 提醒发出**不改** status（提醒 ≠ 已复诊，见 ADR-0027 §六）。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `aftercare_followup` (
  `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `checklist_id`   BIGINT       NOT NULL                COMMENT '所属清单 ID',
  `order_id`       BIGINT       NOT NULL                COMMENT '订单 ID（冗余）',
  `elder_id`       BIGINT       NOT NULL                COMMENT '就诊老人档案 ID（冗余）',
  `followup_date`  DATE         NOT NULL                COMMENT '复诊日期（不得早于今天，否则 13005）',
  `period`         VARCHAR(10)           DEFAULT NULL   COMMENT '时段：AM-上午 / PM-下午 / ANY-不限',
  `hospital`       VARCHAR(100)          DEFAULT NULL   COMMENT '复诊医院（可与原订单不同）',
  `department`     VARCHAR(100)          DEFAULT NULL   COMMENT '复诊科室',
  `status`         VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING-待复诊 / DONE-已复诊 / CANCELLED-已取消（后两者为终态）',
  `done_time`      DATETIME              DEFAULT NULL   COMMENT '标记已复诊 / 已取消的时间',
  `remark`         VARCHAR(255)          DEFAULT NULL   COMMENT '备注（用户录入，只过敏感词）',
  `sort_no`        INT          NOT NULL DEFAULT 0      COMMENT '展示排序（升序）',
  `operator_id`    BIGINT                DEFAULT NULL   COMMENT '录入人用户 ID',
  `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`        TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0-未删除 1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_followup_scan` (`followup_date`, `status`, `deleted`),
  KEY `idx_followup_checklist` (`checklist_id`, `deleted`),
  CONSTRAINT `ck_aftercare_followup_status` CHECK (`status` IN ('PENDING', 'DONE', 'CANCELLED')),
  CONSTRAINT `ck_aftercare_followup_period` CHECK (`period` IS NULL OR `period` IN ('AM', 'PM', 'ANY'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
  COMMENT='诊后清单 · 复诊条目（两档提醒的数据源，ADR-0027）';

-- -----------------------------------------------------------------------------
-- sys_file.biz_type 列注释同步：新增 AFTERCARE_REPORT-检查报告附件。
-- 只改注释元数据，类型与既有数据一字不动；重复执行结果相同（幂等）。
-- 列注释是「取值集合」的第二处真源（第一处是 constant/FileBizType），
-- 注释过期会让后来的人以为 AFTERCARE_REPORT 是脏数据。
-- -----------------------------------------------------------------------------
ALTER TABLE `sys_file` MODIFY COLUMN `biz_type` VARCHAR(20) DEFAULT NULL
  COMMENT '业务类型：COMPANION_CERT-资质证件 / CHECKIN-打卡照片 / COMPLAINT-投诉证据 / AVATAR-头像 / REVIEW-评价图片 / CHAT-订单聊天媒体 / FEEDBACK-产品反馈截图 / AFTERCARE_REPORT-检查报告附件（ADR-0027）';
