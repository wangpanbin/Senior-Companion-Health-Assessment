package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.company.nianglin.entity.ScenarioPrepItem;
import org.company.nianglin.entity.ServiceScenario;

import java.util.List;

/**
 * 场景出参（V8 · {@code docs/api/17-service-scenario.md} §2.1）。
 *
 * <p>{@code prepItems} 是**平铺列表**，每条自带 {@code kind}：
 * 后端不做分组，前端按 kind 过滤成「出门前」与「路上」两组。
 * 理由是分组是展示决策 —— 以后若要改成单列混排（老人端可能是这样），
 * 不该为此改接口。</p>
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
@Data
@Schema(description = "服务场景模板")
public class ScenarioVO {

    @Schema(description = "场景编码", example = "LONG_DISTANCE")
    private String code;

    @Schema(description = "场景名", example = "异地就医协助")
    private String name;

    @Schema(description = "一句话说明")
    private String summary;

    @Schema(description = "适配人群", example = "子女不在本地 / 跨市转诊")
    private String audience;

    @Schema(description = "准备事项与提醒项（平铺，按 kind 区分）")
    private List<ScenarioPrepItemVO> prepItems;

    public static ScenarioVO of(ServiceScenario scenario, List<ScenarioPrepItem> items) {
        ScenarioVO vo = new ScenarioVO();
        vo.setCode(scenario.getCode());
        vo.setName(scenario.getName());
        vo.setSummary(scenario.getSummary());
        vo.setAudience(scenario.getAudience());
        vo.setPrepItems(items == null ? List.of()
                : items.stream().map(ScenarioPrepItemVO::of).toList());
        return vo;
    }
}
