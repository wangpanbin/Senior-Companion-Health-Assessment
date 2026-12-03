package org.company.nianglin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.company.nianglin.entity.AftercareChecklist;

/**
 * AftercareChecklist 数据访问接口。
 *
 * <p>诊后清单容器（ADR-0027）。通用 CRUD 由 {@link BaseMapper} 提供。</p>
 *
 * <p>本接口<b>不声明任何自定义 SQL</b>：全部访问都能用 {@code LambdaQueryWrapper}
 * 表达（按 {@code order_id} 取唯一一条、按 {@code elder_id + update_time} 取时间线）。
 * 唯一键 {@code uk_aftercare_order} 已经把「一单一清单」钉在库里，
 * 并发创建由 {@code INSERT} 冲突兜住，不需要先查后插。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Mapper
public interface AftercareChecklistMapper extends BaseMapper<AftercareChecklist> {
}
