package org.company.nianglin.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * ScenarioPrepItem —— 对应表 {@code scenario_prep_item}（Flyway {@code V24}）。
 *
 * <p>场景的「准备事项」与「提醒项」。两者结构完全相同（标题 + 说明 + 顺序），
 * 用 {@code kind} 区分，前端按 kind 分两组渲染。</p>
 *
 * <p>⚠️ 本表不继承 {@code BaseEntity}：没有 {@code create_time} / {@code deleted}，
 * 条目由迁移脚本维护。</p>
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
@Data
@TableName("scenario_prep_item")
public class ScenarioPrepItem {

    @Schema(description = "事项 ID")
    private Long id;

    /** 所属场景编码 */
    @Schema(description = "所属场景编码", example = "LONG_DISTANCE")
    private String scenarioCode;

    /** 类型：PREP 准备 / REMIND 提醒 */
    @Schema(description = "PREP-准备 / REMIND-提醒", example = "PREP")
    private String kind;

    /** 事项标题 */
    @Schema(description = "事项标题", example = "带齐既往检查报告与医保卡")
    private String title;

    /** 展开说明；可空 */
    @Schema(description = "展开说明；可空")
    private String detail;

    /** 组内顺序 */
    @Schema(description = "组内顺序")
    private Integer sort;
}
