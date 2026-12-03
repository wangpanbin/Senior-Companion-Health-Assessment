package org.company.nianglin.service;

import org.company.nianglin.dto.AftercareAdviceDTO;
import org.company.nianglin.dto.AftercareChecklistUpdateDTO;
import org.company.nianglin.dto.AftercareFollowupDTO;
import org.company.nianglin.dto.AftercareFollowupStatusDTO;
import org.company.nianglin.dto.AftercareReportDTO;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.vo.AftercareAdviceVO;
import org.company.nianglin.vo.AftercareChecklistVO;
import org.company.nianglin.vo.AftercareFollowupVO;
import org.company.nianglin.vo.AftercareAttachmentVO;
import org.company.nianglin.vo.AftercareReportVO;
import org.springframework.web.multipart.MultipartFile;

/**
 * 诊后清单（检查报告 / 医嘱要点 / 复诊时间）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} 与 {@code docs/adr/0027-aftercare-checklist.md}。</p>
 *
 * <h3>三条贯穿全模块的口径</h3>
 * <ol>
 *   <li><b>ADMIN 完全不可见</b>（读也拒）—— 清单含检查报告原件与医嘱转述，属医疗信息；
 *       这条比 ADR-0011 的「聊天仲裁只读」更严，不要类推。</li>
 *   <li><b>ELDER 只读</b> —— 写操作由 {@code ElderReadOnlyInterceptor} 全局兜底，
 *       本模块不新增 {@code @AllowElderWrite}。</li>
 *   <li><b>用户录入内容只过敏感词</b>（{@code SensitiveWordUtil}），
 *       <b>不过</b>医疗建议词表（{@code ComplianceCheckUtil}）——
 *       医嘱转述是用户数据，平台不产生建议（ADR-0027 §四）。</li>
 * </ol>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
public interface AftercareService {

    /**
     * 读取清单（容器 + 三类条目）。
     *
     * <p><b>清单尚未创建时返回 {@code null}</b>（不是 13001）——
     * 「这一单还没建清单」是正常状态。</p>
     *
     * @param orderId 订单 ID
     * @return 清单；尚未创建时为 {@code null}
     * @throws BusinessException 3001 订单不存在 / 13004 与该订单无关
     */
    AftercareChecklistVO getChecklist(Long orderId);

    /**
     * 创建清单（<b>幂等</b>：已存在则返回现有清单，不报冲突、不产生第二行）。
     *
     * @param orderId 订单 ID
     * @return 清单
     * @throws BusinessException 13002 订单状态不允许 / 13004 无关方 / 3001 订单不存在
     */
    AftercareChecklistVO createChecklist(Long orderId);

    /**
     * 更新清单整体备注（可清空）。
     *
     * @param orderId 订单 ID
     * @param dto     备注入参
     * @return 更新后的清单
     * @throws BusinessException 13001 清单未创建 / 13002 / 13004 / 6003 含敏感词
     */
    AftercareChecklistVO updateRemark(Long orderId, AftercareChecklistUpdateDTO dto);

    /**
     * 新增检查报告条目。
     *
     * @param orderId 订单 ID
     * @param dto     条目入参（不含附件）
     * @return 新增后的条目
     * @throws BusinessException 13001 / 13002 / 13004 / 13008 超限 / 6003 含敏感词
     */
    AftercareReportVO createReport(Long orderId, AftercareReportDTO dto);

    /**
     * 编辑检查报告条目（<b>不动附件</b> —— 附件走专属端点）。
     *
     * @param reportId 条目 ID
     * @param dto      条目入参
     * @return 编辑后的条目
     * @throws BusinessException 13003 条目不存在 / 13002 / 13004 / 6003
     */
    AftercareReportVO updateReport(Long reportId, AftercareReportDTO dto);

    /**
     * 软删除检查报告条目。
     *
     * @param reportId 条目 ID
     * @throws BusinessException 13003 / 13002 / 13004
     */
    void deleteReport(Long reportId);

    /**
     * 新增医嘱要点条目。
     *
     * @param orderId 订单 ID
     * @param dto     条目入参
     * @return 新增后的条目
     * @throws BusinessException 13001 / 13002 / 13004 / 13008 / 6003 含敏感词
     */
    AftercareAdviceVO createAdvice(Long orderId, AftercareAdviceDTO dto);

    /**
     * 编辑医嘱要点条目。
     *
     * @param adviceId 条目 ID
     * @param dto      条目入参
     * @return 编辑后的条目
     * @throws BusinessException 13003 / 13002 / 13004 / 6003
     */
    AftercareAdviceVO updateAdvice(Long adviceId, AftercareAdviceDTO dto);

    /**
     * 软删除医嘱要点条目。
     *
     * @param adviceId 条目 ID
     * @throws BusinessException 13003 / 13002 / 13004
     */
    void deleteAdvice(Long adviceId);

    /**
     * 新增复诊条目。
     *
     * @param orderId 订单 ID
     * @param dto     条目入参
     * @return 新增后的条目
     * @throws BusinessException 13001 / 13002 / 13004 / 13005 日期早于今天 / 13008 / 6003
     */
    AftercareFollowupVO createFollowup(Long orderId, AftercareFollowupDTO dto);

    /**
     * 编辑复诊条目（<b>终态条目不可改</b>，回 13006）。
     *
     * @param followupId 条目 ID
     * @param dto        条目入参
     * @return 编辑后的条目
     * @throws BusinessException 13003 / 13002 / 13004 / 13005 / 13006 / 6003
     */
    AftercareFollowupVO updateFollowup(Long followupId, AftercareFollowupDTO dto);

    /**
     * 软删除复诊条目（终态条目同样可删 —— 删除是「这条记录不要了」，
     * 与「改内容」是两件事）。
     *
     * @param followupId 条目 ID
     * @throws BusinessException 13003 / 13002 / 13004
     */
    void deleteFollowup(Long followupId);

    /**
     * 标记复诊状态（{@code DONE} / {@code CANCELLED}）。
     *
     * <p>终态条目不可再标记，也不可改回 {@code PENDING}（13006）。</p>
     *
     * @param followupId 条目 ID
     * @param dto        目标状态
     * @return 标记后的条目
     * @throws BusinessException 13003 / 13002 / 13004 / 13006
     */
    AftercareFollowupVO updateFollowupStatus(Long followupId, AftercareFollowupStatusDTO dto);

    /**
     * 上传检查报告附件（专属端点，不走通用上传）。
     *
     * <p>数量上限与单文件大小由 {@code nianglin.aftercare.*} 控制，类型按<b>文件头</b>
     * 判定（jpg / png / webp / pdf），一律回 13007。成功后把 {@code {fileId, url}}
     * 追加进该条目的 {@code attachments}。</p>
     *
     * @param reportId 条目 ID
     * @param file     上传的文件
     * @return 新增的附件（含 fileId / url / size）
     * @throws BusinessException 13003 / 13002 / 13004 / 13007 数量或格式超限
     */
    AftercareAttachmentVO uploadAttachment(Long reportId, MultipartFile file);

    /**
     * 读取检查报告附件（受控，服务端转发字节流）。
     *
     * <p>{@code /uploads/**} 直连已被守卫拦掉，因此这是唯一读取路径；
     * 归属校验与读清单同口径（ADMIN 一律拒绝）。</p>
     *
     * @param reportId 条目 ID
     * @param fileId   附件文件 ID
     * @return 内容流与响应元数据
     * @throws BusinessException 13003 / 13004 / 13007（fileId 不属于该条目）
     */
    FileStorageService.GuardedContent openAttachment(Long reportId, String fileId);
}
