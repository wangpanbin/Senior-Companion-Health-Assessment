package org.company.nianglin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.company.nianglin.entity.AftercareAdvice;

/**
 * AftercareAdvice 数据访问接口。
 *
 * <p>诊后清单的医嘱要点条目（ADR-0027）。通用 CRUD 由 {@link BaseMapper} 提供。</p>
 *
 * <p>本接口<b>不声明任何自定义 SQL</b>。两条读取路径各有索引：
 * 清单内列表走 {@code idx_advice_checklist}；
 * 「从订单转用药计划」的线索查询走 {@code idx_advice_medication}
 * （{@code order_id + advice_type}）。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Mapper
public interface AftercareAdviceMapper extends BaseMapper<AftercareAdvice> {
}
