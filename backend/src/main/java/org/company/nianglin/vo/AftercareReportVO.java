package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.company.nianglin.entity.AftercareReport;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 检查报告条目出参。
 *
 * <p>⚠️ 平台<b>不解读</b>结果：{@code resultText} / {@code referenceRange}
 * 都是用户照抄的报告原文，原样下发。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "诊后清单 · 检查报告条目")
public class AftercareReportVO {

    @Schema(description = "条目 ID")
    private Long id;

    @Schema(description = "所属清单 ID")
    private Long checklistId;

    @Schema(description = "订单 ID")
    private Long orderId;

    @Schema(description = "检查项目名")
    private String itemName;

    @Schema(description = "结果摘要（用户录入，平台不解读）")
    private String resultText;

    @Schema(description = "参考范围（用户照抄报告原文）")
    private String referenceRange;

    @Schema(description = "检查日期")
    private LocalDate examDate;

    @Schema(description = "检查医院")
    private String hospital;

    @Schema(description = "检查科室")
    private String department;

    @Schema(description = "附件列表（url 不可直连，读取走业务端点）")
    private List<AftercareAttachmentVO> attachments;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    /**
     * 实体 → VO。
     *
     * @param entity      条目实体
     * @param attachments 已解析的附件列表（解析失败按空列表处理）
     */
    public static AftercareReportVO of(AftercareReport entity, List<AftercareAttachmentVO> attachments) {
        AftercareReportVO vo = new AftercareReportVO();
        vo.setId(entity.getId());
        vo.setChecklistId(entity.getChecklistId());
        vo.setOrderId(entity.getOrderId());
        vo.setItemName(entity.getItemName());
        vo.setResultText(entity.getResultText());
        vo.setReferenceRange(entity.getReferenceRange());
        vo.setExamDate(entity.getExamDate());
        vo.setHospital(entity.getHospital());
        vo.setDepartment(entity.getDepartment());
        vo.setAttachments(attachments == null ? List.of() : attachments);
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }
}
