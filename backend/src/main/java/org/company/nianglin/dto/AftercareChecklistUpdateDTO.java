package org.company.nianglin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 诊后清单备注更新入参（{@code PUT /api/aftercare/order/{orderId}}）。
 *
 * <p>{@code remark} 允许为空 —— 空值表示「把备注清掉」，
 * 因此<b>不</b>加 {@code @NotBlank}。</p>
 *
 * <p>⚠️ 入参只过 {@code SensitiveWordUtil}（辱骂 / 违规引流），
 * <b>不过</b>医疗建议词表（ADR-0027 §四）：备注是用户自己写的话，
 * 平台不对其做医疗合规判断。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "诊后清单备注更新入参")
public class AftercareChecklistUpdateDTO {

    @Schema(description = "整体备注（≤500；可为空表示清空）", example = "老人当天精神不错，全程配合")
    @Size(max = 500, message = "清单备注不能超过 500 个字符")
    private String remark;
}
