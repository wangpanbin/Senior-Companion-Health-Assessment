package org.company.nianglin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.company.nianglin.entity.ExamReport;

/**
 * ExamReport 的 MyBatis-Plus Mapper。
 *
 * <p>本模块所有查询都是「按 elderId + 可选关键字」的简单条件，
 * 用 {@code LambdaQueryWrapper} 即可，无需自定义 SQL 或 XML。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
@Mapper
public interface ExamReportMapper extends BaseMapper<ExamReport> {
}
