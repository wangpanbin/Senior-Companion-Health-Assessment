package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.company.nianglin.constant.AftercareFollowupPeriod;
import org.company.nianglin.constant.AftercareFollowupStatus;
import org.company.nianglin.entity.AftercareFollowup;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 复诊条目出参。
 *
 * <p>{@code status} 只有三个取值，{@code DONE} / {@code CANCELLED} 为终态；
 * 提醒发出<b>不改</b>状态（ADR-0027 §六）。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "诊后清单 · 复诊条目")
public class AftercareFollowupVO {

    @Schema(description = "条目 ID")
    private Long id;

    @Schema(description = "所属清单 ID")
    private Long checklistId;

    @Schema(description = "订单 ID")
    private Long orderId;

    @Schema(description = "复诊日期")
    private LocalDate followupDate;

    @Schema(description = "时段：AM / PM / ANY")
    private String period;

    @Schema(description = "时段中文标签")
    private String periodLabel;

    @Schema(description = "复诊医院")
    private String hospital;

    @Schema(description = "复诊科室")
    private String department;

    @Schema(description = "状态：PENDING / DONE / CANCELLED")
    private String status;

    @Schema(description = "状态中文标签")
    private String statusLabel;

    @Schema(description = "标记已复诊 / 已取消的时间")
    private LocalDateTime doneTime;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    /** 实体 → VO */
    public static AftercareFollowupVO of(AftercareFollowup entity) {
        AftercareFollowupVO vo = new AftercareFollowupVO();
        vo.setId(entity.getId());
        vo.setChecklistId(entity.getChecklistId());
        vo.setOrderId(entity.getOrderId());
        vo.setFollowupDate(entity.getFollowupDate());
        vo.setPeriod(entity.getPeriod());
        vo.setPeriodLabel(AftercareFollowupPeriod.labelOf(entity.getPeriod()));
        vo.setHospital(entity.getHospital());
        vo.setDepartment(entity.getDepartment());
        vo.setStatus(entity.getStatus());
        vo.setStatusLabel(AftercareFollowupStatus.labelOf(entity.getStatus()));
        vo.setDoneTime(entity.getDoneTime());
        vo.setRemark(entity.getRemark());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }
}
