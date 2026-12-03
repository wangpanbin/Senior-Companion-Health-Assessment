package org.company.nianglin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 复诊状态标记入参（{@code PUT /api/aftercare/followup/{id}/status}）。
 *
 * <p>只接受 {@code DONE} / {@code CANCELLED}；传 {@code PENDING}（改回待复诊）
 * 或对已终态条目再次标记，一律回 13006。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "复诊状态标记入参")
public class AftercareFollowupStatusDTO {

    @Schema(description = "目标状态：DONE / CANCELLED", example = "DONE",
            requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "复诊状态不能为空")
    @Size(max = 20, message = "复诊状态不能超过 20 个字符")
    private String status;
}
