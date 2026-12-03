package org.company.nianglin.service;

import org.company.nianglin.common.PageResult;
import org.company.nianglin.dto.ExamReportCreateDTO;
import org.company.nianglin.dto.ExamReportQuery;
import org.company.nianglin.vo.ExamReportVO;

import java.nio.file.Path;

/**
 * 报告资料库服务（V7 · {@code docs/api/18-exam-report.md}）。
 *
 * <p><b>合规红线</b>：本服务只做归档与展示的编排，**不产出任何解读**。
 * {@code ocrText} 原样透传，不做解析、不做指标提取、不做异常判定。</p>
 *
 * <h3>权限模型（本模块的核心）</h3>
 *
 * <table border="1">
 *   <caption>可见性</caption>
 *   <tr><th>角色</th><th>可见范围</th></tr>
 *   <tr><td>FAMILY</td><td>仅绑定关系存在的老人（复用 {@code ElderService#requireAccessible}）</td></tr>
 *   <tr><td>ELDER</td><td>仅本人（同上）</td></tr>
 *   <tr><td>COMPANION</td><td><b>订单驱动</b>：仅当存在本人接单且处于
 *       {@code ACCEPTED} / {@code IN_SERVICE} 的订单；订单结束后立即失效</td></tr>
 *   <tr><td>ADMIN</td><td>只读全量（纠纷仲裁核对材料）</td></tr>
 * </table>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
public interface ExamReportService {

    /** 建归档记录（上传人取自登录态） */
    ExamReportVO create(ExamReportCreateDTO dto);

    /** 分页列表（不含 ocrText） */
    PageResult<ExamReportVO> page(ExamReportQuery query);

    /** 详情（含 ocrText 与免责声明） */
    ExamReportVO detail(Long id);

    /** 逻辑删除（只删归档记录，不删物理文件） */
    void delete(Long id);

    /**
     * 受控读取报告原件。
     *
     * <p>不返回 HTTP 类型，由控制器负责流转发 —— 服务层只做「校验 + 定位 + 取元信息」，
     * 保持与 {@code FileStorageService#loadCert} 同一套分层：谁能读在这层判定，
     * 怎么写给响应是控制器的事。</p>
     *
     * @param id 报告归档 ID
     * @return 磁盘路径与响应所需的 MIME / 原始文件名
     */
    ReportContent openFile(Long id);

    /**
     * 受控读取的返回载体。
     *
     * @param path        磁盘上真实存在的文件路径
     * @param contentType 落库时的 MIME（非法值由控制器兜底为二进制流）
     * @param originName  原始文件名（用于 Content-Disposition 的内联展示）
     */
    record ReportContent(Path path, String contentType, String originName) {
    }
}
