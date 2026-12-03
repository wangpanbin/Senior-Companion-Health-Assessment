package org.company.nianglin.controller.scenario;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.company.nianglin.common.Result;
import org.company.nianglin.service.ScenarioService;
import org.company.nianglin.vo.ScenarioVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 场景包接口（V8 · {@code docs/api/17-service-scenario.md} §2）。
 *
 * <p>只读、四端可访问：场景是**公开的产品知识**，不含任何用户数据，
 * 因此不需要按角色收窄，也不涉及老人账号的只读拦截（只读本就允许）。</p>
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
@RestController
@RequestMapping("/api/scenario")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "17-场景包", description = "细分人群场景模板（异地就医 / 孕产 / 术后复查）的准备与提醒")
public class ScenarioController {

    private final ScenarioService scenarioService;

    @Operation(summary = "场景列表",
            description = "只返回已启用的场景；每个场景带全部准备事项与提醒项（平铺，按 kind 区分）。"
                    + "一次性返回不分页 —— 总量在个位数，分页只会让前端多写一轮聚合")
    @GetMapping
    public Result<List<ScenarioVO>> list() {
        return Result.success(scenarioService.list());
    }

    @Operation(summary = "场景详情",
            description = "编码不存在**或已停用**统一返回 404 —— 两者同口径，避免探测未上线的场景")
    @GetMapping("/{code}")
    public Result<ScenarioVO> detail(
            @Parameter(description = "场景编码，如 LONG_DISTANCE", example = "LONG_DISTANCE")
            @PathVariable("code") String code) {
        return Result.success(scenarioService.detail(code));
    }
}
