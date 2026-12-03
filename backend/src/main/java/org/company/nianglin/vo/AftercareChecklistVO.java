package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 诊后清单出参（容器 + 三类条目）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} §1。<b>清单尚未创建时接口返回
 * {@code data: null}</b>（不是 13001）——「这一单还没建清单」是正常状态。</p>
 *
 * <p>{@code editable} 是「当前用户能否写」：订单状态门禁 × 角色，
 * 前端据此决定是否渲染编辑入口。<b>它只是体验优化</b>，
 * 服务端仍然逐次校验（前端隐藏按钮不构成安全边界）。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "诊后清单（容器 + 三类条目）")
public class AftercareChecklistVO {

    @Schema(description = "清单 ID")
    private Long id;

    @Schema(description = "订单 ID")
    private Long orderId;

    @Schema(description = "就诊老人档案 ID")
    private Long elderId;

    @Schema(description = "整体备注")
    private String remark;

    @Schema(description = "最后修改人用户 ID")
    private Long lastOperatorId;

    @Schema(description = "最后修改时间")
    private LocalDateTime lastOperateTime;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    @Schema(description = "检查报告条数")
    private Integer reportCount;

    @Schema(description = "医嘱要点条数")
    private Integer adviceCount;

    @Schema(description = "复诊条数")
    private Integer followupCount;

    @Schema(description = "当前用户能否写（订单状态门禁 × 角色）")
    private Boolean editable;

    @Schema(description = "检查报告条目")
    private List<AftercareReportVO> reports;

    @Schema(description = "医嘱要点条目")
    private List<AftercareAdviceVO> advices;

    @Schema(description = "复诊条目")
    private List<AftercareFollowupVO> followups;
}
