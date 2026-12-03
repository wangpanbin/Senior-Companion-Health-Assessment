package org.company.nianglin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.company.nianglin.common.PageQuery;
import org.company.nianglin.entity.ExamReport;

/**
 * 报告资料库列表查询入参（{@code GET /api/exam-report}）。
 *
 * <p>契约见 {@code docs/api/16-exam-report.md} §2.2。</p>
 *
 * <p>{@code elderId} 必填：报告是「某个老人的资料」，脱离老人的全量列表
 * 既没有页面用得着，也会让权限判定失去主体。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "报告资料库列表查询入参")
public class ExamReportQuery extends PageQuery<ExamReport> {

    /** 所属老人档案 ID（必填） */
    @NotNull(message = "请选择老人")
    @Schema(description = "所属老人档案 ID", requiredMode = Schema.RequiredMode.REQUIRED, example = "401")
    private Long elderId;

    /** 关键字：模糊匹配报告名称 / 医院 */
    @Schema(description = "关键字：模糊匹配报告名称 / 医院", example = "血常规")
    private String keyword;

    /** 报告类别过滤；可空 */
    @Schema(description = "报告类别过滤：LAB / IMAGING / OTHER；可空", example = "LAB")
    private String reportType;
}
