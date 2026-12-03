package org.company.nianglin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 复诊条目入参（新增 / 编辑同构）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} §6。</p>
 *
 * <p>{@code followupDate} 必填且<b>不得早于今天</b>（Service 校验，回 13005）：
 * 补录历史复诊请走「已复诊」标记，而不是把日期改成过去 ——
 * 后者会让提醒扫描把它当成一条待办。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "复诊条目入参")
public class AftercareFollowupDTO {

    @Schema(description = "复诊日期（yyyy-MM-dd，不得早于今天）", example = "2026-12-17",
            requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "复诊日期不能为空")
    private LocalDate followupDate;

    @Schema(description = "时段：AM / PM / ANY（可空）", example = "AM")
    @Size(max = 10, message = "时段不能超过 10 个字符")
    private String period;

    @Schema(description = "复诊医院（≤100，可与原订单不同）", example = "示例医院")
    @Size(max = 100, message = "复诊医院不能超过 100 个字符")
    private String hospital;

    @Schema(description = "复诊科室（≤100）", example = "内科")
    @Size(max = 100, message = "复诊科室不能超过 100 个字符")
    private String department;

    @Schema(description = "备注（≤255）", example = "带上次的检查报告")
    @Size(max = 255, message = "复诊备注不能超过 255 个字符")
    private String remark;
}
