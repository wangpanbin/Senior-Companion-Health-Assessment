package org.company.nianglin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * ServiceScenario —— 对应表 {@code service_scenario}（Flyway {@code V24}）。
 *
 * <p>细分人群场景模板（V8）：异地就医 / 孕产 / 术后复查。
 * 契约见 {@code docs/api/17-service-scenario.md}。</p>
 *
 * <p>⚠️ <b>本表不继承 {@code BaseEntity}</b>：主键是业务编码 {@code code}（varchar），
 * 且没有 {@code create_time} / {@code update_time} / {@code deleted} 列 ——
 * 场景是产品内置的知识条目，由迁移脚本维护，不存在「用户删除」。
 * 与 {@code service_sku} 同例。</p>
 *
 * <p>⚠️ 场景<b>不影响</b>订单价格、状态流转与结算规则；它只决定给用户看什么、提醒什么。
 * 一旦场景开始影响这些，就会变成第二套业务模型。</p>
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
@Data
@TableName("service_scenario")
public class ServiceScenario {

    /** 场景编码，如 {@code LONG_DISTANCE}；业务主键，由脚本指定（非自增） */
    @TableId(value = "code", type = IdType.INPUT)
    @Schema(description = "场景编码，如 LONG_DISTANCE", example = "LONG_DISTANCE")
    private String code;

    /** 场景名，如「异地就医协助」 */
    @Schema(description = "场景名", example = "异地就医协助")
    private String name;

    /** 一句话说明 */
    @Schema(description = "一句话说明")
    private String summary;

    /** 适配人群，如「子女不在本地 / 跨市转诊」 */
    @Schema(description = "适配人群")
    private String audience;

    /** 展示顺序 */
    @Schema(description = "展示顺序")
    private Integer sort;

    /** 1 启用 / 0 停用 */
    @Schema(description = "1-启用 0-停用")
    private Integer enabled;
}
