package org.company.nianglin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.common.ResultCode;
import org.company.nianglin.entity.ScenarioPrepItem;
import org.company.nianglin.entity.ServiceScenario;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.ScenarioPrepItemMapper;
import org.company.nianglin.mapper.ServiceScenarioMapper;
import org.company.nianglin.service.ScenarioService;
import org.company.nianglin.vo.ScenarioVO;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 场景包实现（V8）。
 *
 * <p>契约见 {@code docs/api/17-service-scenario.md}。</p>
 *
 * <h3>为什么所有查询都不分页、且一次性带出准备事项</h3>
 *
 * <p>场景是产品内置的个位数条目，准备事项每个场景最多七八条。分页或懒加载
 * 只会让前端多写一轮聚合，而真正使用时（下单选场景、订单详情看清单）
 * 都是一次性要全量。总量小到不值得为它做任何分页优化。</p>
 *
 * <h3>为什么停用的场景在详情里给 404 而不是 200</h3>
 *
 * <p>停用通常意味着「还没准备好给人看」或「内容有问题」，这时返回 200 等于
 * 让人提前看到未上线内容。用 404 与「不存在」同口径，避免按编码探测。</p>
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScenarioServiceImpl implements ScenarioService {

    private static final int ENABLED = 1;

    private final ServiceScenarioMapper serviceScenarioMapper;
    private final ScenarioPrepItemMapper scenarioPrepItemMapper;

    @Override
    public List<ScenarioVO> list() {
        List<ServiceScenario> scenarios = serviceScenarioMapper.selectList(
                new LambdaQueryWrapper<ServiceScenario>()
                        .eq(ServiceScenario::getEnabled, ENABLED)
                        .orderByAsc(ServiceScenario::getSort)
                        .orderByAsc(ServiceScenario::getCode));
        if (scenarios.isEmpty()) {
            return List.of();
        }

        // 一次查完所有场景的事项，再按场景分组 —— 避免每个场景一次查询（N+1）
        List<String> codes = scenarios.stream().map(ServiceScenario::getCode).toList();
        Map<String, List<ScenarioPrepItem>> grouped = scenarioPrepItemMapper
                .selectList(new LambdaQueryWrapper<ScenarioPrepItem>()
                        .in(ScenarioPrepItem::getScenarioCode, codes)
                        .orderByAsc(ScenarioPrepItem::getSort)
                        .orderByAsc(ScenarioPrepItem::getId))
                .stream()
                .collect(Collectors.groupingBy(ScenarioPrepItem::getScenarioCode,
                        LinkedHashMap::new, Collectors.toList()));

        return scenarios.stream()
                .map(s -> ScenarioVO.of(s, grouped.getOrDefault(s.getCode(), Collections.emptyList())))
                .toList();
    }

    @Override
    public ScenarioVO detail(String code) {
        ServiceScenario scenario = requireEnabled(code);
        List<ScenarioPrepItem> items = scenarioPrepItemMapper.selectList(
                new LambdaQueryWrapper<ScenarioPrepItem>()
                        .eq(ScenarioPrepItem::getScenarioCode, scenario.getCode())
                        .orderByAsc(ScenarioPrepItem::getSort)
                        .orderByAsc(ScenarioPrepItem::getId));
        return ScenarioVO.of(scenario, items);
    }

    @Override
    public void validateSelectable(String code) {
        if (code == null || code.isBlank()) {
            // 不选场景是合法的，历史订单也大多如此
            return;
        }
        // 与 detail 的区别：这里给 400，因为它是「下单入参不合法」，
        // 而 404 是「你要看的东西不存在」—— 对调用方的排查含义完全不同
        ServiceScenario scenario = serviceScenarioMapper.selectById(code.trim());
        if (scenario == null || !Integer.valueOf(ENABLED).equals(scenario.getEnabled())) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "场景不存在或已停用");
        }
    }

    /** 存在且启用才算「可展示」；否则统一 404 */
    private ServiceScenario requireEnabled(String code) {
        if (code == null || code.isBlank()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "场景不存在");
        }
        ServiceScenario scenario = serviceScenarioMapper.selectById(code.trim());
        if (scenario == null || !Integer.valueOf(ENABLED).equals(scenario.getEnabled())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "场景不存在");
        }
        return scenario;
    }
}
