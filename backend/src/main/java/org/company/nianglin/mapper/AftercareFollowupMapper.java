package org.company.nianglin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.company.nianglin.entity.AftercareFollowup;

/**
 * AftercareFollowup 数据访问接口。
 *
 * <p>诊后清单的复诊条目（ADR-0027）。通用 CRUD 由 {@link BaseMapper} 提供。</p>
 *
 * <p>本接口<b>不声明任何自定义 SQL</b>。提醒扫描走 {@code idx_followup_scan}
 * （{@code followup_date + status + deleted}）—— 先按日期收窄到两天，
 * 再按状态与删除标记过滤，避免全表扫；清单内列表走 {@code idx_followup_checklist}。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Mapper
public interface AftercareFollowupMapper extends BaseMapper<AftercareFollowup> {
}
