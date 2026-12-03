package org.company.nianglin.service;

import org.company.nianglin.vo.ScenarioVO;

import java.util.List;

/**
 * 场景包服务（V8 · {@code docs/api/17-service-scenario.md}）。
 *
 * <p>只读：场景是产品内置的知识条目，由 Flyway 迁移维护，没有增删改接口。</p>
 *
 * <p><b>合规红线</b>：本服务只把准备好的文案原样返回，
 * 不生成任何提示语、不根据老人情况做推荐 —— 那会变成医疗建议与画像推荐两件事。</p>
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
public interface ScenarioService {

    /**
     * 已启用的场景列表（含准备事项）。
     *
     * <p>一次性返回、不分页：总量在个位数量级，分页只会让前端多写一轮聚合。</p>
     */
    List<ScenarioVO> list();

    /**
     * 单个场景详情。
     *
     * @throws org.company.nianglin.exception.BusinessException 编码不存在**或已停用**时抛 404 ——
     *         两者同口径，避免探测未上线的场景
     */
    ScenarioVO detail(String code);

    /**
     * 校验下单时传入的场景编码可用（供订单创建调用）。
     *
     * <p>只校验「存在且启用」，**不锁定内容**：模板文案日后会改，
     * 订单应记录「当时选了哪个场景」，而不是快照整份清单 —— 模板是知识，不是合同。</p>
     *
     * @param code 场景编码；{@code null} / 空串视为「不选场景」，直接通过
     * @throws org.company.nianglin.exception.BusinessException 编码非法或场景已停用时抛 400
     */
    void validateSelectable(String code);
}
