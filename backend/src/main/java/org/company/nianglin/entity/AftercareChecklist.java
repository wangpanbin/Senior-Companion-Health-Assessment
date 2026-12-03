package org.company.nianglin.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.company.nianglin.common.BaseEntity;

import java.time.LocalDateTime;

/**
 * AftercareChecklist —— 对应表 {@code aftercare_checklist}。
 *
 * <p>诊后清单的**容器**：一笔陪诊订单一份（唯一键 {@code uk_aftercare_order(order_id)}），
 * 三类条目（检查报告 / 医嘱要点 / 复诊）挂在它下面。</p>
 *
 * <p>容器存在的三个理由（ADR-0027 决策 1）：① 一单一清单的唯一约束落点；
 * ② 打印单元与健康时间线单元；③ 承载「最后修改人 / 时间」——
 * 决策 7 明确不建完整审计流。</p>
 *
 * <p>⚠️ 本类为持久化实体，禁止直接作为接口返回值；对外统一转 VO。</p>
 *
 * @since ADR-0027 · 诊后清单
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("aftercare_checklist")
public class AftercareChecklist extends BaseEntity {

    @Schema(description = "陪诊订单 ID（一单一清单）")
    private Long orderId;

    @Schema(description = "就诊老人档案 ID（冗余自订单）")
    private Long elderId;

    @Schema(description = "下单家属用户 ID（冗余自订单）")
    private Long familyId;

    @Schema(description = "接单陪诊员用户 ID（冗余自订单；未接单为 null）")
    private Long companionId;

    @Schema(description = "整体备注（用户输入，只过敏感词）")
    private String remark;

    @Schema(description = "最后修改人用户 ID")
    private Long lastOperatorId;

    @Schema(description = "最后修改时间")
    private LocalDateTime lastOperateTime;
}
