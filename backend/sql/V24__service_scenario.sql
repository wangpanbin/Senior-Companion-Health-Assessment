-- =============================================================================
-- 银龄伴诊 —— 细分人群场景包（V8 · 异地就医 / 孕产 / 术后复查）
-- -----------------------------------------------------------------------------
-- 版本      : V24
-- 覆盖模块  : 场景包（docs/api/17-service-scenario.md）
-- 变更内容  : 1) 新建 service_scenario（场景）与 scenario_prep_item（准备事项）；
--             2) 种子三个场景及其准备 / 提醒项；
--             3) companion_order 增加可空 scenario_code。
--
-- 合规红线：模板文案只讲**流程与事务**（带什么材料、几点出发、找谁对接），
--   不含任何医疗建议。不得出现「建议服用 / 推荐剂量 / 诊断为 / 可能是 XX 病」，
--   也不得给用药调整、检查频次等医学判断。改文案前先过同一套词表校验。
--
-- 为什么不新增订单类型：
--   新增类型会让状态机、结算、履约、匹配都为场景分叉；而场景只影响
--   「给用户看什么、提醒什么」。所以做成「可选标签 + 模板内容」，
--   订单主流程零改动。一旦场景开始影响价格或流转，它就变成第二套业务模型了。
--
-- 为什么准备(PREP)与提醒(REMIND)同表：
--   两者结构完全相同（标题 + 说明 + 顺序），页面通常一起展示（出门前 / 路上）。
--   拆两张表会让增删改各写两遍。用 kind 区分，前端按 kind 分两组渲染。
--
-- 为什么 scenario_code 可空且**不回填历史订单**：
--   历史订单当时确实没有场景，补一个「默认场景」等于伪造业务事实。
--
-- 回滚：
--   ALTER TABLE `companion_order` DROP COLUMN `scenario_code`;
--   DROP TABLE IF EXISTS `scenario_prep_item`;
--   DROP TABLE IF EXISTS `service_scenario`;
-- 回滚影响面：仅本次新增的表与列；既有订单数据不受影响。
--
-- @since V8 · 场景包
-- =============================================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `service_scenario` (
  `code`     VARCHAR(32)  NOT NULL                COMMENT '场景编码，如 LONG_DISTANCE',
  `name`     VARCHAR(50)  NOT NULL                COMMENT '场景名，如「异地就医协助」',
  `summary`  VARCHAR(200) NOT NULL                COMMENT '一句话说明，选择器上展示',
  `audience` VARCHAR(100)          DEFAULT NULL   COMMENT '适配人群，如「子女不在本地 / 跨市转诊」',
  `sort`     INT          NOT NULL DEFAULT 0      COMMENT '展示顺序',
  `enabled`  TINYINT      NOT NULL DEFAULT 1      COMMENT '1-启用 0-停用（停用后不出现在列表，历史订单仍可解释自己）',
  PRIMARY KEY (`code`),
  KEY `idx_enabled_sort` (`enabled`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='服务场景模板（细分人群的专属准备与提醒）';

CREATE TABLE IF NOT EXISTS `scenario_prep_item` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '事项 ID',
  `scenario_code` VARCHAR(32)  NOT NULL                COMMENT '所属场景编码',
  `kind`          VARCHAR(16)  NOT NULL                COMMENT 'PREP-准备事项 / REMIND-提醒项',
  `title`         VARCHAR(100) NOT NULL                COMMENT '事项标题',
  `detail`        VARCHAR(500)          DEFAULT NULL   COMMENT '展开说明；可空',
  `sort`          INT          NOT NULL DEFAULT 0      COMMENT '组内顺序',
  PRIMARY KEY (`id`),
  KEY `idx_scenario_kind_sort` (`scenario_code`, `kind`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='场景准备事项与提醒项（结构相同，用 kind 区分）';

-- -----------------------------------------------------------------------------
-- 种子：三个细分人群场景。文案只讲流程与事务，不含任何医学判断。
-- -----------------------------------------------------------------------------
INSERT INTO `service_scenario` (`code`, `name`, `summary`, `audience`, `sort`, `enabled`) VALUES
('LONG_DISTANCE', '异地就医协助',
 '子女不在本地时，由陪诊员代为跑通挂号、就诊、取药与回程衔接',
 '子女不在本地 / 跨市转诊', 10, 1),
('MATERNITY', '孕产陪诊',
 '按产检与产后复查的节奏安排陪同，减少孕产妇独自排队与往返',
 '孕期产检 / 产后复查', 20, 1),
('POST_OP', '术后复查随访',
 '针对术后复诊的固定动线（取号、拆线或换药、复查开单）安排陪同与回程',
 '术后随访 / 复诊拆线', 30, 1)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `summary` = VALUES(`summary`),
  `audience` = VALUES(`audience`), `sort` = VALUES(`sort`), `enabled` = VALUES(`enabled`);

-- 异地就医协助
INSERT INTO `scenario_prep_item` (`scenario_code`, `kind`, `title`, `detail`, `sort`) VALUES
('LONG_DISTANCE', 'PREP', '带齐既往检查报告与医保卡',
 '纸质报告与影像片一并带上；电子版可提前存进手机相册，方便医生调阅', 1),
('LONG_DISTANCE', 'PREP', '确认异地医保备案是否办妥',
 '跨市就医通常需要先办异地备案，未办时可在医院窗口咨询具体办理方式', 2),
('LONG_DISTANCE', 'PREP', '把回程车次与出发时间留给陪诊员',
 '便于陪诊员按回程时间倒推取药与离院节奏，避免误车', 3),
('LONG_DISTANCE', 'PREP', '准备少量现金与充电宝',
 '部分医院窗口缴费仍需现金；跨市行程较长，手机电量要留有余量', 4),
('LONG_DISTANCE', 'REMIND', '提前一天与陪诊员确认接站地点',
 '异地就诊多在陌生院区，提前约定具体门口或地铁口，比到现场再找快得多', 1),
('LONG_DISTANCE', 'REMIND', '就诊当天早 30 分钟到院',
 '异地首次到院需现场办卡或建档，留出排队时间', 2),
('LONG_DISTANCE', 'REMIND', '离院前核对取药单与发票',
 '异地往返成本高，遗漏单据补办需要再跑一趟', 3);

-- 孕产陪诊
INSERT INTO `scenario_prep_item` (`scenario_code`, `kind`, `title`, `detail`, `sort`) VALUES
('MATERNITY', 'PREP', '带齐产检本与既往检查单',
 '产检本记录了历次检查与孕周，医生每次都要看，建议固定放在一个文件袋里', 1),
('MATERNITY', 'PREP', '穿宽松好穿脱的衣物与平底鞋',
 '产检包含多次上下检查床，宽松衣物能明显缩短检查时间', 2),
('MATERNITY', 'PREP', '准备少量零食与饮用水',
 '候诊与抽血排队可能较长，避免空腹过久', 3),
('MATERNITY', 'PREP', '把需要问医生的问题提前写在手机备忘',
 '现场容易忘；写下来能一次问清，减少二次挂号', 4),
('MATERNITY', 'REMIND', '提前确认当天是否有空腹项目',
 '若有空腹要求，出门前不要进食；具体以医院告知为准', 1),
('MATERNITY', 'REMIND', '安排好往返方式，避免长时间站立候车',
 '孕中晚期久站易疲劳，建议提前叫车或由家属接送', 2),
('MATERNITY', 'REMIND', '陪诊员全程在候诊区可见范围内等候',
 '孕产妇独自排队时如需临时离开，应告知陪诊员位置', 3);

-- 术后复查随访
INSERT INTO `scenario_prep_item` (`scenario_code`, `kind`, `title`, `detail`, `sort`) VALUES
('POST_OP', 'PREP', '带齐出院小结与手术记录',
 '复查医生需要对照出院时的记录判断恢复情况，这两份是关键材料', 1),
('POST_OP', 'PREP', '带上正在使用的药品清单或药盒',
 '复查常需核对当前用药，实物或清单比口述准确', 2),
('POST_OP', 'PREP', '穿便于暴露伤口部位的衣物',
 '便于现场查看或换药，减少来回穿脱', 3),
('POST_OP', 'PREP', '整理近期不适的时间与频次',
 '把「什么时候、多久一次、什么情况下加重」记下来，比临场回忆清楚', 4),
('POST_OP', 'REMIND', '确认本次是否需要拆线或换药',
 '需要时通常会排在复诊之后，提前问清可避免二次往返', 1),
('POST_OP', 'REMIND', '安排轮椅或陪同上下楼',
 '术后行动可能受限，提前确认院区无障碍通道与电梯位置', 2),
('POST_OP', 'REMIND', '把复查单据与下次预约时间记录好',
 '离院前核对下次复诊时间，并写进日历提醒', 3);

-- -----------------------------------------------------------------------------
-- 订单侧：可空场景编码。不回填历史订单（当时确实没选场景）。
-- -----------------------------------------------------------------------------
ALTER TABLE `companion_order`
  ADD COLUMN `scenario_code` VARCHAR(32) DEFAULT NULL COMMENT '所选场景编码（可空；为空表示未选场景）' AFTER `service_sku_id`,
  ADD KEY `idx_scenario_code` (`scenario_code`);
