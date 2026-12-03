package org.company.nianglin.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.company.nianglin.common.BaseEntity;

import java.time.LocalDate;

/**
 * AftercareReport —— 对应表 {@code aftercare_report}。
 *
 * <p>诊后清单的**检查报告条目**。字段全部由家属 / 陪诊员人工录入，
 * 平台不做任何解读、不做异常判断（红线-1）。</p>
 *
 * <p>{@link #attachments} 是 JSON 列的原始文本（{@code [{fileId, url}]}，最多 3 个），
 * 与 {@code CompanionOrder#servicePhotos} 同一手法：解析放在 Service / VO 层，
 * 解析失败按「无附件」处理而不是让整个请求 500。</p>
 *
 * <p>⚠️ {@code attachments[].url} 仅作标识，**不可直连** ——
 * {@code AFTERCARE_REPORT} 已被 {@code UploadAccessGuardFilter} 拦截，
 * 读取须走 {@code GET /api/aftercare/report/{id}/attachment/{fileId}}。</p>
 *
 * @since ADR-0027 · 诊后清单
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("aftercare_report")
public class AftercareReport extends BaseEntity {

    @Schema(description = "所属清单 ID")
    private Long checklistId;

    @Schema(description = "订单 ID（冗余）")
    private Long orderId;

    @Schema(description = "就诊老人档案 ID（冗余）")
    private Long elderId;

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

    @Schema(description = "附件 JSON 数组原始文本 [{fileId, url}]")
    private String attachments;

    @Schema(description = "展示排序（升序）")
    private Integer sortNo;

    @Schema(description = "录入人用户 ID")
    private Long operatorId;
}
