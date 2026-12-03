package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 用药计划草稿响应（{@code docs/api/05-medication.md} §10，V4 · P1-2）。
 *
 * <p><b>响应刻意不含 dosage</b>：草稿只承载药名 / 次数 / 时间点，
 * 用量字段在前端表单中保持空白且必填，由家属按医嘱自行填写。
 * 这里的 {@code matched=false} 不是错误 —— 药名未命中药品字典时原样返回，
 * 由家属自行核对并重新选择药品。</p>
 *
 * @author 银龄伴诊团队
 * @since V4 · P1-2
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "用药计划草稿")
public class MedicationPlanDraftVO {

    @Schema(description = "订单 ID", example = "1025")
    private Long orderId;

    @Schema(description = "草稿条目")
    private List<Item> items;

    @Schema(description = "草稿判重窗口（分钟）；窗口内重复调用返回 409", example = "30")
    private Integer draftTtlMinutes;

    /**
     * 预填线索是否完全缺失。
     *
     * <p>口径自 ADR-0027 起放宽为「<b>服务小结与诊后清单用药要点都空</b>」——
     * 清单优先、小结兜底。字段名沿用旧名是为了不破坏既有前端与单测，
     * 语义以本注释为准。</p>
     */
    @Schema(description = "服务小结与诊后清单用药要点都缺失；true 时前端应提示家属手动填写药名", example = "false")
    private Boolean summaryMissing;

    /**
     * 诊后清单里的用药类医嘱要点（ADR-0027 §十「清单优先、小结兜底」）。
     *
     * <p>只带三个结构化列（药名 / 频次 / 时间点），<b>不含要点正文</b> ——
     * 正文是自由文本、可能带剂量，而本响应的既有契约是「不含 dosage」。</p>
     */
    @Schema(description = "诊后清单里的用药类医嘱要点（预填线索）；没有则为空数组")
    private List<Hint> hints;

    /** 兼容旧的三参构造：小结缺失标记为 false，待 Service 显式覆盖 */
    public MedicationPlanDraftVO(Long orderId, List<Item> items, Integer draftTtlMinutes) {
        this(orderId, items, draftTtlMinutes, Boolean.FALSE);
    }

    /** 兼容旧的四参构造：清单线索为空列表 */
    public MedicationPlanDraftVO(Long orderId, List<Item> items, Integer draftTtlMinutes,
                                 Boolean summaryMissing) {
        this(orderId, items, draftTtlMinutes, summaryMissing, List.of());
    }

    /**
     * 单条草稿：匹配结果 + 家属填写的次数与时间点。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "草稿条目")
    public static class Item {

        @Schema(description = "匹配到的药品 ID；未匹配为 null", example = "801")
        private Long medicineId;

        @Schema(description = "药品名；未匹配时返回家属填写的原文", example = "苯磺酸氨氯地平片")
        private String medicineName;

        @Schema(description = "是否匹配到药品字典", example = "true")
        private Boolean matched;

        @Schema(description = "每日次数 1–4", example = "1")
        private Integer frequency;

        @Schema(description = "服药时间点 HH:mm", example = "08:00")
        private String timePoint;
    }

    /**
     * 清单线索：一条用药类医嘱要点的结构化字段。
     *
     * <p>内容是家属 / 陪诊员录入的医生原话，属用户数据（ADR-0027 §四）：
     * 后端<b>不过</b>医疗建议词表，原样回显给录入它的家属。</p>
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "诊后清单 · 用药类医嘱要点（线索）")
    public static class Hint {

        @Schema(description = "医嘱要点条目 ID", example = "9201")
        private Long adviceId;

        @Schema(description = "药名（录入的医生原话）", example = "示例药名")
        private String medicineName;

        @Schema(description = "频次原文，如「每日两次」", example = "每日两次")
        private String frequency;

        @Schema(description = "时间点原文，如「08:00,20:00」", example = "08:00,20:00")
        private String timePoints;
    }
}
