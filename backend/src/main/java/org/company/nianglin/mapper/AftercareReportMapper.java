package org.company.nianglin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.company.nianglin.entity.AftercareReport;

/**
 * AftercareReport 数据访问接口。
 *
 * <p>诊后清单的检查报告条目（ADR-0027）。通用 CRUD 由 {@link BaseMapper} 提供。</p>
 *
 * <p>本接口<b>不声明任何自定义 SQL</b>：读取一律走 {@code idx_report_checklist}
 * （{@code checklist_id + deleted}），单条按主键取。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Mapper
public interface AftercareReportMapper extends BaseMapper<AftercareReport> {
}
