package org.company.nianglin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 检查报告条目入参（新增 / 编辑同构）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} §4。<b>附件不在本 DTO 里</b> ——
 * 附件走专属端点 {@code POST /api/aftercare/report/{id}/attachment}，
 * 避免「编辑报告顺带改附件」这条绕过归属与格式校验的旁路。</p>
 *
 * <p>⚠️ 全部文本字段只过 {@code SensitiveWordUtil}；平台<b>不解读</b>结果、
 * <b>不判断</b>异常（红线-1）。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "检查报告条目入参")
public class AftercareReportDTO {

    @Schema(description = "检查项目名（必填，≤100）", example = "血常规", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "检查项目名不能为空")
    @Size(max = 100, message = "检查项目名不能超过 100 个字符")
    private String itemName;

    @Schema(description = "结果摘要（≤500，用户照抄报告原文）", example = "已出报告，未见明显异常项")
    @Size(max = 500, message = "结果摘要不能超过 500 个字符")
    private String resultText;

    @Schema(description = "参考范围（≤255）", example = "3.5-9.5")
    @Size(max = 255, message = "参考范围不能超过 255 个字符")
    private String referenceRange;

    @Schema(description = "检查日期（yyyy-MM-dd）", example = "2026-12-03")
    private LocalDate examDate;

    @Schema(description = "检查医院（≤100）", example = "示例医院")
    @Size(max = 100, message = "检查医院不能超过 100 个字符")
    private String hospital;

    @Schema(description = "检查科室（≤100）", example = "内科")
    @Size(max = 100, message = "检查科室不能超过 100 个字符")
    private String department;
}
