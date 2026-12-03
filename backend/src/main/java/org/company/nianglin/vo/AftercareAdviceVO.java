package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.company.nianglin.constant.AftercareAdviceType;
import org.company.nianglin.entity.AftercareAdvice;

import java.time.LocalDateTime;

/**
 * 医嘱要点条目出参。
 *
 * <p>{@code adviceTypeLabel} 由后端下发中文标签，前端 {@code labels.js} 只做兜底 ——
 * 标签口径的真源在枚举里，不在两处各写一份。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "诊后清单 · 医嘱要点条目")
public class AftercareAdviceVO {

    @Schema(description = "条目 ID")
    private Long id;

    @Schema(description = "所属清单 ID")
    private Long checklistId;

    @Schema(description = "订单 ID")
    private Long orderId;

    @Schema(description = "类型：MEDICATION / RECHECK / PRECAUTION / OTHER")
    private String adviceType;

    @Schema(description = "类型中文标签")
    private String adviceTypeLabel;

    @Schema(description = "药名（用药类可填）")
    private String medicineName;

    @Schema(description = "频次（用户照抄医生交代）")
    private String frequency;

    @Schema(description = "时间点（逗号分隔）")
    private String timePoints;

    @Schema(description = "要点正文（用户转述，不构成医疗建议）")
    private String content;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    /** 实体 → VO */
    public static AftercareAdviceVO of(AftercareAdvice entity) {
        AftercareAdviceVO vo = new AftercareAdviceVO();
        vo.setId(entity.getId());
        vo.setChecklistId(entity.getChecklistId());
        vo.setOrderId(entity.getOrderId());
        vo.setAdviceType(entity.getAdviceType());
        vo.setAdviceTypeLabel(AftercareAdviceType.labelOf(entity.getAdviceType()));
        vo.setMedicineName(entity.getMedicineName());
        vo.setFrequency(entity.getFrequency());
        vo.setTimePoints(entity.getTimePoints());
        vo.setContent(entity.getContent());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }
}
