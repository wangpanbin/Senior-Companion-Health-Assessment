package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.company.nianglin.entity.ScenarioPrepItem;

/**
 * 场景准备事项出参（V8 · {@code docs/api/17-service-scenario.md} §2.1）。
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
@Data
@Schema(description = "场景准备事项 / 提醒项")
public class ScenarioPrepItemVO {

    @Schema(description = "PREP-准备 / REMIND-提醒", example = "PREP")
    private String kind;

    @Schema(description = "事项标题", example = "带齐既往检查报告与医保卡")
    private String title;

    @Schema(description = "展开说明；可空")
    private String detail;

    @Schema(description = "组内顺序")
    private Integer sort;

    public static ScenarioPrepItemVO of(ScenarioPrepItem entity) {
        ScenarioPrepItemVO vo = new ScenarioPrepItemVO();
        vo.setKind(entity.getKind());
        vo.setTitle(entity.getTitle());
        vo.setDetail(entity.getDetail());
        vo.setSort(entity.getSort());
        return vo;
    }
}
