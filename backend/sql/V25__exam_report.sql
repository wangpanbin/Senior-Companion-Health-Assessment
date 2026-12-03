-- =============================================================================
-- 银龄伴诊 —— 报告资料库（V7 · 既往检查报告 / 化验单集中归档）
-- -----------------------------------------------------------------------------
-- 版本      : V25
-- 覆盖模块  : 报告资料库（docs/api/18-exam-report.md）
-- 变更内容  : 1) 新建 exam_report 表；
--             2) 更新 sys_file.biz_type 的**列注释**，纳入新增取值 EXAM_REPORT
--                （只改元数据，不动类型与数据，幂等）。
--
-- 合规红线（见接口文档 §0）：
--   **只做归档与展示，不做解读**。故本表刻意**不设**任何
--   「结论 / 建议 / 异常判定 / 参考区间」列；ocr_text 只存 OCR 原样文字，
--   服务端不得据此生成任何判断，前端必须与原件并列展示并保留免责声明。
--
-- 为什么新表而不复用 sys_file：
--   sys_file 只回答「文件落在哪」，回答不了「这份报告属于谁、叫什么、
--   哪天的、哪家医院的」。把它塞进 sys_file 会让文件表承载业务语义，
--   也会与 CHAT / AVATAR / COMPLAINT 等其它用途混在一张表里，
--   每次查询与权限判定都要额外过滤 biz_type。
--
-- 为什么 file_type 不由前端传入：
--   前端传什么都不能作为白名单依据。这里由后端按扩展名判定后落库，
--   与上传侧（FileBizType + UploadPathLayout）保持同一套判定，避免出现
--   「上传时是 jpg、归档时声称 pdf」的错配。
--
-- 为什么 file_id 唯一：
--   同一份物理文件重复归档只会在列表里出现两条一模一样的记录，
--   对老人是噪音、对核对是干扰。唯一索引把这件事挡在数据库层。
--
-- 回滚（仓库无独立 rollback 目录，按本文件头部注释手工执行）：
--   DROP TABLE IF EXISTS `exam_report`;
--   并把 sys_file.biz_type 的列注释改回 V13 的取值串：
--   '业务类型：COMPANION_CERT-资质证件 / CHECKIN-打卡照片 / COMPLAINT-投诉证据 /
--    AVATAR-头像 / REVIEW-评价图片 / CHAT-订单聊天媒体 / FEEDBACK-产品反馈截图'
--
-- 回滚影响面：仅本表；**不删物理文件** —— 同一文件可能被其它记录或聊天引用，
--   物理清理交由独立的文件生命周期任务（本期不做）。
--
-- 种子数据  : **无**。报告由用户上传产出，预置假数据会混进真实健康档案。
--
-- @since V7 · 报告资料库
-- =============================================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `exam_report` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '报告归档 ID',
  `elder_id`     BIGINT       NOT NULL                COMMENT '所属老人档案 ID（权限守卫主体）',
  `file_id`      VARCHAR(64)  NOT NULL                COMMENT '指向 sys_file.file_id；一份文件只归一次档',
  `file_type`    VARCHAR(16)  NOT NULL                COMMENT '文件形态：PDF / IMAGE（服务端按扩展名判定，不接受前端传入）',
  `title`        VARCHAR(100) NOT NULL                COMMENT '报告名称，如「血常规」「胸部 CT」',
  `report_type`  VARCHAR(32)           DEFAULT NULL   COMMENT '报告类别：LAB-化验 / IMAGING-影像 / OTHER-其他；可空',
  `hospital`     VARCHAR(100)          DEFAULT NULL   COMMENT '出具医院；可空（老人常记不清，不强制）',
  `report_date`  DATE                  DEFAULT NULL   COMMENT '报告日期；可空（同上，不强制）',
  `ocr_text`     MEDIUMTEXT            DEFAULT NULL   COMMENT 'OCR 原样文字归档，**仅供检索与出示，不含任何解读**',
  `ocr_status`   VARCHAR(16)  NOT NULL DEFAULT 'NONE' COMMENT 'OCR 状态：NONE-未做 / PENDING-排队中 / DONE-已完成 / FAILED-失败；未做 OCR 不影响展示',
  `upload_by`    BIGINT       NOT NULL                COMMENT '上传人用户 ID',
  `remark`       VARCHAR(200)          DEFAULT NULL   COMMENT '备注；可空',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '归档时间',
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`      TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0-未删除 1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_file` (`file_id`),
  KEY `idx_elder_date` (`elder_id`, `report_date`),
  KEY `idx_elder_type` (`elder_id`, `report_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='报告资料库（既往检查报告与化验单的集中归档，只归档与展示、不做解读）';

-- -----------------------------------------------------------------------------
-- sys_file.biz_type 列注释同步：新增 EXAM_REPORT-检查报告。
-- 只改注释元数据，类型与既有数据一字不动；重复执行结果相同（幂等）。
-- 为什么值得单独写一条：列注释是本仓库「取值集合」的第二处真源
-- （第一处是 constant/FileBizType），注释过期会让后来的人以为 EXAM_REPORT 是脏数据。
-- -----------------------------------------------------------------------------
ALTER TABLE `sys_file` MODIFY COLUMN `biz_type` VARCHAR(20) DEFAULT NULL
  COMMENT '业务类型：COMPANION_CERT-资质证件 / CHECKIN-打卡照片 / COMPLAINT-投诉证据 / AVATAR-头像 / REVIEW-评价图片 / CHAT-订单聊天媒体 / FEEDBACK-产品反馈截图 / AFTERCARE_REPORT-检查报告附件（ADR-0027） / EXAM_REPORT-检查报告';
