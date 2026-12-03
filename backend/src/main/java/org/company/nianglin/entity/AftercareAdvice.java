package org.company.nianglin.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.company.nianglin.common.BaseEntity;

/**
 * AftercareAdvice —— 对应表 {@code aftercare_advice}。
 *
 * <p>诊后清单的**医嘱要点条目**。</p>
 *
 * <p><b>合规口径（ADR-0027 §四）</b>：{@link #content} 是家属 / 陪诊员
 * <b>转述的医生原话</b>，属用户数据 —— 入参<b>只过</b> {@code SensitiveWordUtil}
 * （辱骂 / 违规引流），<b>不过</b> {@code ComplianceCheckUtil}（医疗建议词表）。
 * 平台自产文案（提醒模板、页面标注、打印件）仍过医疗词表，两套口径不可混用。</p>
 *
 * <p>{@code adviceType = MEDICATION} 的行是「从订单转用药计划」的**优先线索来源**
 * （优先于 {@code companion_order.service_summary}）。</p>
 *
 * @since ADR-0027 · 诊后清单
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("aftercare_advice")
public class AftercareAdvice extends BaseEntity {

    @Schema(description = "所属清单 ID")
    private Long checklistId;

    @Schema(description = "订单 ID（冗余）")
    private Long orderId;

    @Schema(description = "就诊老人档案 ID（冗余）")
    private Long elderId;

    @Schema(description = "类型：MEDICATION / RECHECK / PRECAUTION / OTHER")
    private String adviceType;

    @Schema(description = "药名（用药类可填）")
    private String medicineName;

    @Schema(description = "频次（用户照抄医生交代，平台不生成）")
    private String frequency;

    @Schema(description = "时间点（逗号分隔）")
    private String timePoints;

    @Schema(description = "要点正文（用户转述，只过敏感词）")
    private String content;

    @Schema(description = "展示排序（升序）")
    private Integer sortNo;

    @Schema(description = "录入人用户 ID")
    private Long operatorId;
}
