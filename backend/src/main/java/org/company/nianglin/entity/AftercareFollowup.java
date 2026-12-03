package org.company.nianglin.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.company.nianglin.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * AftercareFollowup —— 对应表 {@code aftercare_followup}。
 *
 * <p>诊后清单的**复诊条目**，也是两档复诊提醒的数据源。</p>
 *
 * <p><b>状态机只有三个取值</b>：{@code PENDING}（待复诊）→ {@code DONE}（已复诊）
 * 或 {@code CANCELLED}（已取消）。<b>后两者是终态</b>，既不能改内容也不能改回 {@code PENDING}
 * （否则「已复诊」这个闭环事实随时可被推翻，回溯失去意义）。</p>
 *
 * <p><b>提醒不改状态</b>（ADR-0027 §六）：扫描任务只读 {@code status = 'PENDING'}
 * 的行并发站内信，<b>不</b>把状态推进 ——「发了提醒」与「复诊做了」是两件事。</p>
 *
 * @since ADR-0027 · 诊后清单
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("aftercare_followup")
public class AftercareFollowup extends BaseEntity {

    @Schema(description = "所属清单 ID")
    private Long checklistId;

    @Schema(description = "订单 ID（冗余）")
    private Long orderId;

    @Schema(description = "就诊老人档案 ID（冗余）")
    private Long elderId;

    @Schema(description = "复诊日期（不得早于今天）")
    private LocalDate followupDate;

    @Schema(description = "时段：AM / PM / ANY")
    private String period;

    @Schema(description = "复诊医院（可与原订单不同）")
    private String hospital;

    @Schema(description = "复诊科室")
    private String department;

    @Schema(description = "状态：PENDING / DONE / CANCELLED（后两者为终态）")
    private String status;

    @Schema(description = "标记已复诊 / 已取消的时间")
    private LocalDateTime doneTime;

    @Schema(description = "备注（用户录入，只过敏感词）")
    private String remark;

    @Schema(description = "展示排序（升序）")
    private Integer sortNo;

    @Schema(description = "录入人用户 ID")
    private Long operatorId;
}
