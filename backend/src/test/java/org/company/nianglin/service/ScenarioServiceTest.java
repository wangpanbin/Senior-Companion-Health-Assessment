package org.company.nianglin.service;

import org.company.nianglin.common.ResultCode;
import org.company.nianglin.entity.ScenarioPrepItem;
import org.company.nianglin.entity.ServiceScenario;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.ScenarioPrepItemMapper;
import org.company.nianglin.mapper.ServiceScenarioMapper;
import org.company.nianglin.service.impl.ScenarioServiceImpl;
import org.company.nianglin.support.MybatisLambdaCache;
import org.company.nianglin.vo.ScenarioVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

/**
 * 场景包业务单测（V8 · docs/api/17-service-scenario.md）。
 *
 * <p>钉住四条容易回退的性质：</p>
 *
 * <ol>
 *   <li><b>停用 = 不存在</b>：详情给 404 而不是 200，避免探测未上线内容；</li>
 *   <li><b>不选场景是合法的</b>：{@code validateSelectable(null/blank)} 必须静默通过 ——
 *       历史订单大多没有场景，把「没选」当错误会直接卡住下单；</li>
 *   <li><b>不锁定模板内容</b>：{@code validateSelectable} 只校验存在且启用，
 *       不读取事项、不做快照 —— 模板是知识，不是合同；</li>
 *   <li><b>list 只有一次事项查询</b>（不是每个场景一次），否则场景一多就是 N+1。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("场景包 · 只读规则与校验边界")
class ScenarioServiceTest {

    private static final String CODE = "LONG_DISTANCE";

    @Mock
    private ServiceScenarioMapper serviceScenarioMapper;
    @Mock
    private ScenarioPrepItemMapper scenarioPrepItemMapper;

    private ScenarioServiceImpl service;

    @BeforeEach
    void setUp() {
        MybatisLambdaCache.warmUp();
        service = new ScenarioServiceImpl(serviceScenarioMapper, scenarioPrepItemMapper);
    }

    // ================================================================ list

    @Test
    @DisplayName("列表：无启用场景时返回空，且不再查事项")
    void list_whenNoneEnabled_returnsEmpty() {
        given(serviceScenarioMapper.selectList(any())).willReturn(List.of());

        assertTrue(service.list().isEmpty());
        verify(scenarioPrepItemMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("列表：按场景分组带出事项，且事项只查一次（非 N+1）")
    void list_groupsItemsAndQueriesOnce() {
        given(serviceScenarioMapper.selectList(any()))
                .willReturn(List.of(scenario(CODE, 1), scenario("MATERNITY", 1)));
        given(scenarioPrepItemMapper.selectList(any())).willReturn(List.of(
                item(CODE, "PREP", "带齐既往检查报告", 1),
                item(CODE, "REMIND", "提前一天确认接站地点", 1),
                item("MATERNITY", "PREP", "带齐产检本", 1)
        ));

        List<ScenarioVO> list = service.list();

        assertEquals(2, list.size());
        assertEquals(2, list.get(0).getPrepItems().size(), "LONG_DISTANCE 应带 2 条");
        assertEquals(1, list.get(1).getPrepItems().size(), "MATERNITY 应带 1 条");
        // 关键：两个场景共 3 条事项，只允许一次查询
        verify(scenarioPrepItemMapper).selectList(any());
    }

    @Test
    @DisplayName("列表：某场景没有事项时给空列表而不是 null")
    void list_scenarioWithoutItems_returnsEmptyList() {
        given(serviceScenarioMapper.selectList(any())).willReturn(List.of(scenario(CODE, 1)));
        given(scenarioPrepItemMapper.selectList(any())).willReturn(List.of());

        assertTrue(service.list().get(0).getPrepItems().isEmpty());
    }

    // ================================================================ detail

    @Test
    @DisplayName("详情：不存在 → 404")
    void detail_notFound_throws404() {
        given(serviceScenarioMapper.selectById(CODE)).willReturn(null);

        BusinessException e = assertThrows(BusinessException.class, () -> service.detail(CODE));
        assertEquals(ResultCode.NOT_FOUND.getCode(), e.getCode());
    }

    @Test
    @DisplayName("详情：已停用 → 404（与不存在同口径，避免探测未上线场景）")
    void detail_disabled_throws404() {
        given(serviceScenarioMapper.selectById(CODE)).willReturn(scenario(CODE, 0));

        BusinessException e = assertThrows(BusinessException.class, () -> service.detail(CODE));
        assertEquals(ResultCode.NOT_FOUND.getCode(), e.getCode());
        verify(scenarioPrepItemMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("详情：空编码 → 404，不查库")
    void detail_blankCode_throws404() {
        assertThrows(BusinessException.class, () -> service.detail("  "));
        verify(serviceScenarioMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("详情：启用 → 返回场景与事项")
    void detail_enabled_ok() {
        given(serviceScenarioMapper.selectById(CODE)).willReturn(scenario(CODE, 1));
        given(scenarioPrepItemMapper.selectList(any()))
                .willReturn(List.of(item(CODE, "PREP", "带齐既往检查报告", 1)));

        ScenarioVO vo = service.detail(CODE);

        assertEquals("异地就医协助", vo.getName());
        assertEquals(1, vo.getPrepItems().size());
        assertEquals("PREP", vo.getPrepItems().get(0).getKind());
    }

    // ================================================================ validateSelectable

    @Test
    @DisplayName("下单校验：不选场景（null / 空白）必须放行")
    void validateSelectable_blank_passes() {
        service.validateSelectable(null);
        service.validateSelectable("");
        service.validateSelectable("   ");
        // 不选场景是主流用法，一次库都不该查
        verify(serviceScenarioMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("下单校验：编码不存在 → 400")
    void validateSelectable_unknown_throws400() {
        given(serviceScenarioMapper.selectById("NOPE")).willReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.validateSelectable("NOPE"));
        assertEquals(ResultCode.PARAM_ERROR.getCode(), e.getCode());
    }

    @Test
    @DisplayName("下单校验：已停用 → 400")
    void validateSelectable_disabled_throws400() {
        given(serviceScenarioMapper.selectById(CODE)).willReturn(scenario(CODE, 0));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.validateSelectable(CODE));
        assertEquals(ResultCode.PARAM_ERROR.getCode(), e.getCode());
    }

    @Test
    @DisplayName("下单校验：启用 → 通过，且不读事项（只校验不锁定内容）")
    void validateSelectable_enabled_okWithoutReadingItems() {
        given(serviceScenarioMapper.selectById(CODE)).willReturn(scenario(CODE, 1));

        service.validateSelectable(CODE);

        // 模板是知识不是合同：校验阶段不该把事项快照下来
        verify(scenarioPrepItemMapper, never()).selectList(any());
    }

    // ================================================================ 工具

    private ServiceScenario scenario(String code, int enabled) {
        ServiceScenario s = new ServiceScenario();
        s.setCode(code);
        s.setName("LONG_DISTANCE".equals(code) ? "异地就医协助" : "孕产陪诊");
        s.setSummary("一句话说明");
        s.setAudience("适配人群");
        s.setSort(10);
        s.setEnabled(enabled);
        return s;
    }

    private ScenarioPrepItem item(String code, String kind, String title, int sort) {
        ScenarioPrepItem i = new ScenarioPrepItem();
        i.setScenarioCode(code);
        i.setKind(kind);
        i.setTitle(title);
        i.setSort(sort);
        return i;
    }
}
