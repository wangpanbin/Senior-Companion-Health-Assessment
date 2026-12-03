package org.company.nianglin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 医嘱要点条目入参（新增 / 编辑同构）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} §5。</p>
 *
 * <p><b>合规口径（ADR-0027 §四）</b>：{@code content} 是家属 / 陪诊员
 * <b>转述的医生原话</b>，属用户数据 —— 入参只过 {@code SensitiveWordUtil}，
 * <b>不过</b> {@code ComplianceCheckUtil} 医疗建议词表。
 * 平台自产文案（提醒模板、页面标注、打印件）仍过医疗词表，两套口径不可混用。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "医嘱要点条目入参")
public class AftercareAdviceDTO {

    @Schema(description = "类型：MEDICATION / RECHECK / PRECAUTION / OTHER",
            example = "MEDICATION", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "医嘱类型不能为空")
    @Size(max = 20, message = "医嘱类型不能超过 20 个字符")
    private String adviceType;

    @Schema(description = "药名（≤100，用药类可填）", example = "示例药名")
    @Size(max = 100, message = "药名不能超过 100 个字符")
    private String medicineName;

    @Schema(description = "频次（≤50，用户照抄医生交代）", example = "每日两次")
    @Size(max = 50, message = "频次不能超过 50 个字符")
    private String frequency;

    @Schema(description = "时间点（≤100，逗号分隔）", example = "08:00,20:00")
    @Size(max = 100, message = "时间点不能超过 100 个字符")
    private String timePoints;

    @Schema(description = "要点正文（必填，≤500）", example = "按就诊医院交代的用法服用",
            requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "医嘱要点正文不能为空")
    @Size(max = 500, message = "医嘱要点正文不能超过 500 个字符")
    private String content;
}
