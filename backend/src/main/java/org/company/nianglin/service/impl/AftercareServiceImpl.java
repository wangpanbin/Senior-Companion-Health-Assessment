package org.company.nianglin.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.common.ResultCode;
import org.company.nianglin.config.AftercareProperties;
import org.company.nianglin.constant.AftercareAdviceType;
import org.company.nianglin.constant.AftercareFollowupPeriod;
import org.company.nianglin.constant.AftercareFollowupStatus;
import org.company.nianglin.constant.FileBizType;
import org.company.nianglin.constant.OrderStatus;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.dto.AftercareAdviceDTO;
import org.company.nianglin.dto.AftercareChecklistUpdateDTO;
import org.company.nianglin.dto.AftercareFollowupDTO;
import org.company.nianglin.dto.AftercareFollowupStatusDTO;
import org.company.nianglin.dto.AftercareReportDTO;
import org.company.nianglin.entity.AftercareAdvice;
import org.company.nianglin.entity.AftercareChecklist;
import org.company.nianglin.entity.AftercareFollowup;
import org.company.nianglin.entity.AftercareReport;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.AftercareAdviceMapper;
import org.company.nianglin.mapper.AftercareChecklistMapper;
import org.company.nianglin.mapper.AftercareFollowupMapper;
import org.company.nianglin.mapper.AftercareReportMapper;
import org.company.nianglin.security.LoginUser;
import org.company.nianglin.security.SecurityUtils;
import org.company.nianglin.service.AftercareService;
import org.company.nianglin.service.FileStorageService;
import org.company.nianglin.service.OrderService;
import org.company.nianglin.util.SensitiveWordUtil;
import org.company.nianglin.vo.AftercareAdviceVO;
import org.company.nianglin.vo.AftercareAttachmentVO;
import org.company.nianglin.vo.AftercareChecklistVO;
import org.company.nianglin.vo.AftercareFollowupVO;
import org.company.nianglin.vo.AftercareReportVO;
import org.company.nianglin.vo.FileUploadVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 诊后清单实现（ADR-0027）。
 *
 * <h3>归属校验为什么仍复用 {@code OrderService#requireInvolved}</h3>
 *
 * <p>{@code OrderService} 的 javadoc 写得很直白：跨模块判断「这一单跟我有没有关系」
 * <b>一律复用那一个方法</b>，不要各写一套 ——「三套归属判断里最松的那一套就是漏洞」。
 * 本模块只在它外面加两件事：</p>
 * <ol>
 *   <li><b>先拦 ADMIN</b>：{@code requireInvolved} 对管理员是直通放行的，
 *       而诊后清单要求 ADMIN 完全不可见（读也拒），所以必须先判角色；</li>
 *   <li><b>把 3004 翻成 13004</b>：无关方的语义不变，但错误码归本模块，
 *       前端与文档只需要认一个码。其余异常（如 3001 订单不存在）原样透出。</li>
 * </ol>
 *
 * <h3>为什么写路径一律用 {@code lambdaUpdate().set(...)} 而不是 {@code updateById}</h3>
 *
 * <p>MyBatis-Plus 的 {@code updateById} 默认跳过 {@code null} 字段，
 * 于是「把备注清空」「把结果摘要删掉」这类操作会静默不生效 ——
 * 接口返回成功、库里还是旧值。本模块的可空字段都是用户可清空的，
 * 因此逐字段显式 {@code set}（含 {@code null}）。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AftercareServiceImpl implements AftercareService {

    /**
     * 允许维护诊后清单的订单状态（docs/api/16-aftercare.md §〇）。
     *
     * <p>{@code PENDING} / {@code ACCEPTED} 一律 13002：还没开始服务的单子
     * 谈不上「诊后」，此时录入只会得到一条与实际就诊无关的记录。</p>
     */
    private static final Set<String> WRITABLE_ORDER_STATUS = Set.of(
            OrderStatus.IN_SERVICE.name(),
            OrderStatus.COMPLETED.name(),
            OrderStatus.REVIEWED.name(),
            OrderStatus.CANCELLED.name());

    private final AftercareChecklistMapper checklistMapper;
    private final AftercareReportMapper reportMapper;
    private final AftercareAdviceMapper adviceMapper;
    private final AftercareFollowupMapper followupMapper;
    private final OrderService orderService;
    private final FileStorageService fileStorageService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AftercareProperties properties;

    /* ================================================================== */
    /* 容器                                                                */
    /* ================================================================== */

    @Override
    @Transactional(readOnly = true)
    public AftercareChecklistVO getChecklist(Long orderId) {
        CompanionOrder order = requireReadableOrder(orderId);
        AftercareChecklist checklist = findChecklist(orderId);
        return checklist == null ? null : toChecklistVO(checklist, order);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareChecklistVO createChecklist(Long orderId) {
        CompanionOrder order = requireWritableOrder(orderId);
        AftercareChecklist existing = findChecklist(orderId);
        if (existing != null) {
            return toChecklistVO(existing, order);
        }

        AftercareChecklist checklist = new AftercareChecklist();
        checklist.setOrderId(orderId);
        checklist.setElderId(order.getElderId());
        checklist.setFamilyId(order.getFamilyId());
        checklist.setCompanionId(order.getCompanionId());
        checklist.setLastOperatorId(SecurityUtils.currentUserId());
        checklist.setLastOperateTime(LocalDateTime.now(clock));
        try {
            checklistMapper.insert(checklist);
        } catch (DuplicateKeyException ex) {
            // 唯一键 uk_aftercare_order 兜住并发：另一个请求已经建好，
            // 一单一清单是硬口径，因此不报错，返回已存在的那一条。
            AftercareChecklist raced = findChecklist(orderId);
            if (raced == null) {
                throw ex;
            }
            log.info("诊后清单并发创建命中唯一键，返回已存在清单 | orderId={}", orderId);
            return toChecklistVO(raced, order);
        }
        log.info("诊后清单创建 | orderId={} | checklistId={} | operatorId={}",
                orderId, checklist.getId(), checklist.getLastOperatorId());
        return toChecklistVO(checklist, order);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareChecklistVO updateRemark(Long orderId, AftercareChecklistUpdateDTO dto) {
        CompanionOrder order = requireWritableOrder(orderId);
        AftercareChecklist checklist = requireChecklist(orderId);
        String remark = trimToNull(dto.getRemark());
        requireNoSensitiveWord(remark, "清单备注");

        checklistMapper.update(null, Wrappers.<AftercareChecklist>lambdaUpdate()
                .eq(AftercareChecklist::getId, checklist.getId())
                .set(AftercareChecklist::getRemark, remark)
                .set(AftercareChecklist::getLastOperatorId, SecurityUtils.currentUserId())
                .set(AftercareChecklist::getLastOperateTime, LocalDateTime.now(clock)));
        checklist.setRemark(remark);
        checklist.setLastOperatorId(SecurityUtils.currentUserId());
        checklist.setLastOperateTime(LocalDateTime.now(clock));
        log.info("诊后清单备注更新 | orderId={} | checklistId={}", orderId, checklist.getId());
        return toChecklistVO(checklist, order);
    }

    /* ================================================================== */
    /* 检查报告                                                            */
    /* ================================================================== */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareReportVO createReport(Long orderId, AftercareReportDTO dto) {
        CompanionOrder order = requireWritableOrder(orderId);
        AftercareChecklist checklist = requireChecklist(orderId);
        long count = countReports(checklist.getId());
        if (count >= properties.getMaxReports()) {
            throw new BusinessException(ResultCode.AFTERCARE_ITEM_LIMIT_EXCEEDED,
                    "检查报告最多 " + properties.getMaxReports() + " 条");
        }

        String itemName = requireText(dto.getItemName(), "检查项目名");
        String resultText = trimToNull(dto.getResultText());
        String referenceRange = trimToNull(dto.getReferenceRange());
        String hospital = trimToNull(dto.getHospital());
        String department = trimToNull(dto.getDepartment());
        requireNoSensitiveWord(itemName, "检查项目名");
        requireNoSensitiveWord(resultText, "结果摘要");
        requireNoSensitiveWord(referenceRange, "参考范围");
        requireNoSensitiveWord(hospital, "检查医院");
        requireNoSensitiveWord(department, "检查科室");

        AftercareReport entity = new AftercareReport();
        entity.setChecklistId(checklist.getId());
        entity.setOrderId(orderId);
        entity.setElderId(order.getElderId());
        entity.setItemName(itemName);
        entity.setResultText(resultText);
        entity.setReferenceRange(referenceRange);
        entity.setExamDate(dto.getExamDate());
        entity.setHospital(hospital);
        entity.setDepartment(department);
        entity.setSortNo((int) count);
        entity.setOperatorId(SecurityUtils.currentUserId());
        reportMapper.insert(entity);
        touchChecklist(checklist.getId());

        log.info("诊后检查报告录入 | orderId={} | reportId={} | operatorId={}",
                orderId, entity.getId(), entity.getOperatorId());
        return AftercareReportVO.of(entity, List.of());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareReportVO updateReport(Long reportId, AftercareReportDTO dto) {
        AftercareReport report = requireReport(reportId);
        requireWritableOrder(report.getOrderId());

        String itemName = requireText(dto.getItemName(), "检查项目名");
        String resultText = trimToNull(dto.getResultText());
        String referenceRange = trimToNull(dto.getReferenceRange());
        String hospital = trimToNull(dto.getHospital());
        String department = trimToNull(dto.getDepartment());
        requireNoSensitiveWord(itemName, "检查项目名");
        requireNoSensitiveWord(resultText, "结果摘要");
        requireNoSensitiveWord(referenceRange, "参考范围");
        requireNoSensitiveWord(hospital, "检查医院");
        requireNoSensitiveWord(department, "检查科室");

        // 刻意不碰 attachments 列：附件只能通过专属端点增删，
        // 否则「编辑报告」就成了绕过附件格式与数量校验的旁路。
        reportMapper.update(null, Wrappers.<AftercareReport>lambdaUpdate()
                .eq(AftercareReport::getId, reportId)
                .set(AftercareReport::getItemName, itemName)
                .set(AftercareReport::getResultText, resultText)
                .set(AftercareReport::getReferenceRange, referenceRange)
                .set(AftercareReport::getExamDate, dto.getExamDate())
                .set(AftercareReport::getHospital, hospital)
                .set(AftercareReport::getDepartment, department));
        report.setItemName(itemName);
        report.setResultText(resultText);
        report.setReferenceRange(referenceRange);
        report.setExamDate(dto.getExamDate());
        report.setHospital(hospital);
        report.setDepartment(department);
        touchChecklist(report.getChecklistId());

        log.info("诊后检查报告编辑 | orderId={} | reportId={}", report.getOrderId(), reportId);
        return AftercareReportVO.of(report, readAttachments(report.getAttachments()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteReport(Long reportId) {
        AftercareReport report = requireReport(reportId);
        requireWritableOrder(report.getOrderId());
        reportMapper.deleteById(reportId);
        touchChecklist(report.getChecklistId());
        log.info("诊后检查报告删除 | orderId={} | reportId={}", report.getOrderId(), reportId);
    }

    /* ================================================================== */
    /* 医嘱要点                                                            */
    /* ================================================================== */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareAdviceVO createAdvice(Long orderId, AftercareAdviceDTO dto) {
        CompanionOrder order = requireWritableOrder(orderId);
        AftercareChecklist checklist = requireChecklist(orderId);
        long count = countAdvices(checklist.getId());
        if (count >= properties.getMaxAdvices()) {
            throw new BusinessException(ResultCode.AFTERCARE_ITEM_LIMIT_EXCEEDED,
                    "医嘱要点最多 " + properties.getMaxAdvices() + " 条");
        }

        AftercareAdviceType type = requireAdviceType(dto.getAdviceType());
        String content = requireText(dto.getContent(), "医嘱要点正文");
        String medicineName = trimToNull(dto.getMedicineName());
        String frequency = trimToNull(dto.getFrequency());
        String timePoints = trimToNull(dto.getTimePoints());
        // 只过敏感词，**不过**医疗建议词表：医嘱转述是用户数据（ADR-0027 §四）。
        requireNoSensitiveWord(content, "医嘱要点正文");
        requireNoSensitiveWord(medicineName, "药名");
        requireNoSensitiveWord(frequency, "频次");
        requireNoSensitiveWord(timePoints, "时间点");

        AftercareAdvice entity = new AftercareAdvice();
        entity.setChecklistId(checklist.getId());
        entity.setOrderId(orderId);
        entity.setElderId(order.getElderId());
        entity.setAdviceType(type.name());
        entity.setMedicineName(medicineName);
        entity.setFrequency(frequency);
        entity.setTimePoints(timePoints);
        entity.setContent(content);
        entity.setSortNo((int) count);
        entity.setOperatorId(SecurityUtils.currentUserId());
        adviceMapper.insert(entity);
        touchChecklist(checklist.getId());

        log.info("诊后医嘱要点录入 | orderId={} | adviceId={} | type={} | operatorId={}",
                orderId, entity.getId(), type.name(), entity.getOperatorId());
        return AftercareAdviceVO.of(entity);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareAdviceVO updateAdvice(Long adviceId, AftercareAdviceDTO dto) {
        AftercareAdvice advice = requireAdvice(adviceId);
        requireWritableOrder(advice.getOrderId());

        AftercareAdviceType type = requireAdviceType(dto.getAdviceType());
        String content = requireText(dto.getContent(), "医嘱要点正文");
        String medicineName = trimToNull(dto.getMedicineName());
        String frequency = trimToNull(dto.getFrequency());
        String timePoints = trimToNull(dto.getTimePoints());
        requireNoSensitiveWord(content, "医嘱要点正文");
        requireNoSensitiveWord(medicineName, "药名");
        requireNoSensitiveWord(frequency, "频次");
        requireNoSensitiveWord(timePoints, "时间点");

        adviceMapper.update(null, Wrappers.<AftercareAdvice>lambdaUpdate()
                .eq(AftercareAdvice::getId, adviceId)
                .set(AftercareAdvice::getAdviceType, type.name())
                .set(AftercareAdvice::getMedicineName, medicineName)
                .set(AftercareAdvice::getFrequency, frequency)
                .set(AftercareAdvice::getTimePoints, timePoints)
                .set(AftercareAdvice::getContent, content));
        advice.setAdviceType(type.name());
        advice.setMedicineName(medicineName);
        advice.setFrequency(frequency);
        advice.setTimePoints(timePoints);
        advice.setContent(content);
        touchChecklist(advice.getChecklistId());

        log.info("诊后医嘱要点编辑 | orderId={} | adviceId={}", advice.getOrderId(), adviceId);
        return AftercareAdviceVO.of(advice);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteAdvice(Long adviceId) {
        AftercareAdvice advice = requireAdvice(adviceId);
        requireWritableOrder(advice.getOrderId());
        adviceMapper.deleteById(adviceId);
        touchChecklist(advice.getChecklistId());
        log.info("诊后医嘱要点删除 | orderId={} | adviceId={}", advice.getOrderId(), adviceId);
    }

    /* ================================================================== */
    /* 复诊                                                                */
    /* ================================================================== */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareFollowupVO createFollowup(Long orderId, AftercareFollowupDTO dto) {
        CompanionOrder order = requireWritableOrder(orderId);
        AftercareChecklist checklist = requireChecklist(orderId);
        long count = countFollowups(checklist.getId());
        if (count >= properties.getMaxFollowups()) {
            throw new BusinessException(ResultCode.AFTERCARE_ITEM_LIMIT_EXCEEDED,
                    "复诊安排最多 " + properties.getMaxFollowups() + " 条");
        }

        LocalDate followupDate = requireFollowupDate(dto.getFollowupDate(), null);
        String period = requirePeriod(dto.getPeriod());
        String hospital = trimToNull(dto.getHospital());
        String department = trimToNull(dto.getDepartment());
        String remark = trimToNull(dto.getRemark());
        requireNoSensitiveWord(hospital, "复诊医院");
        requireNoSensitiveWord(department, "复诊科室");
        requireNoSensitiveWord(remark, "复诊备注");

        AftercareFollowup entity = new AftercareFollowup();
        entity.setChecklistId(checklist.getId());
        entity.setOrderId(orderId);
        entity.setElderId(order.getElderId());
        entity.setFollowupDate(followupDate);
        entity.setPeriod(period);
        entity.setHospital(hospital);
        entity.setDepartment(department);
        entity.setStatus(AftercareFollowupStatus.PENDING.name());
        entity.setRemark(remark);
        entity.setSortNo((int) count);
        entity.setOperatorId(SecurityUtils.currentUserId());
        followupMapper.insert(entity);
        touchChecklist(checklist.getId());

        log.info("诊后复诊录入 | orderId={} | followupId={} | followupDate={} | operatorId={}",
                orderId, entity.getId(), followupDate, entity.getOperatorId());
        return AftercareFollowupVO.of(entity);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareFollowupVO updateFollowup(Long followupId, AftercareFollowupDTO dto) {
        AftercareFollowup followup = requireFollowup(followupId);
        requireWritableOrder(followup.getOrderId());
        requireNotTerminal(followup);

        LocalDate followupDate = requireFollowupDate(dto.getFollowupDate(), followup.getFollowupDate());
        String period = requirePeriod(dto.getPeriod());
        String hospital = trimToNull(dto.getHospital());
        String department = trimToNull(dto.getDepartment());
        String remark = trimToNull(dto.getRemark());
        requireNoSensitiveWord(hospital, "复诊医院");
        requireNoSensitiveWord(department, "复诊科室");
        requireNoSensitiveWord(remark, "复诊备注");

        followupMapper.update(null, Wrappers.<AftercareFollowup>lambdaUpdate()
                .eq(AftercareFollowup::getId, followupId)
                .set(AftercareFollowup::getFollowupDate, followupDate)
                .set(AftercareFollowup::getPeriod, period)
                .set(AftercareFollowup::getHospital, hospital)
                .set(AftercareFollowup::getDepartment, department)
                .set(AftercareFollowup::getRemark, remark));
        followup.setFollowupDate(followupDate);
        followup.setPeriod(period);
        followup.setHospital(hospital);
        followup.setDepartment(department);
        followup.setRemark(remark);
        touchChecklist(followup.getChecklistId());

        log.info("诊后复诊编辑 | orderId={} | followupId={}", followup.getOrderId(), followupId);
        return AftercareFollowupVO.of(followup);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteFollowup(Long followupId) {
        AftercareFollowup followup = requireFollowup(followupId);
        requireWritableOrder(followup.getOrderId());
        // 终态条目允许删除：删除是「这条记录不要了」，与「改内容」是两件事。
        followupMapper.deleteById(followupId);
        touchChecklist(followup.getChecklistId());
        log.info("诊后复诊删除 | orderId={} | followupId={}", followup.getOrderId(), followupId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareFollowupVO updateFollowupStatus(Long followupId, AftercareFollowupStatusDTO dto) {
        AftercareFollowup followup = requireFollowup(followupId);
        requireWritableOrder(followup.getOrderId());
        requireNotTerminal(followup);

        AftercareFollowupStatus target = AftercareFollowupStatus.of(dto.getStatus());
        if (target == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "复诊状态取值不合法：" + dto.getStatus() + "，允许取值：" + AftercareFollowupStatus.allowedValues());
        }
        if (target == AftercareFollowupStatus.PENDING) {
            throw new BusinessException(ResultCode.AFTERCARE_FOLLOWUP_STATUS_ILLEGAL,
                    "复诊条目不能改回待复诊");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        followupMapper.update(null, Wrappers.<AftercareFollowup>lambdaUpdate()
                .eq(AftercareFollowup::getId, followupId)
                .set(AftercareFollowup::getStatus, target.name())
                .set(AftercareFollowup::getDoneTime, now)
                .set(AftercareFollowup::getOperatorId, SecurityUtils.currentUserId()));
        followup.setStatus(target.name());
        followup.setDoneTime(now);
        touchChecklist(followup.getChecklistId());

        log.info("诊后复诊状态标记 | orderId={} | followupId={} | status={}",
                followup.getOrderId(), followupId, target.name());
        return AftercareFollowupVO.of(followup);
    }

    /* ================================================================== */
    /* 检查报告附件                                                        */
    /* ================================================================== */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AftercareAttachmentVO uploadAttachment(Long reportId, MultipartFile file) {
        AftercareReport report = requireReport(reportId);
        requireWritableOrder(report.getOrderId());

        // readAttachments 可能返回不可变的 List.of()，这里统一拷成可变列表再追加
        List<AftercareAttachmentVO> attachments = new ArrayList<>(readAttachments(report.getAttachments()));
        if (attachments.size() >= properties.getMaxAttachmentsPerReport()) {
            throw new BusinessException(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL,
                    "每条检查报告最多 " + properties.getMaxAttachmentsPerReport() + " 个附件");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL, "请选择要上传的文件");
        }
        if (file.getSize() > properties.getMaxAttachmentBytes()) {
            throw new BusinessException(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL,
                    "附件超过大小上限（" + (properties.getMaxAttachmentBytes() / 1024 / 1024) + "MB）");
        }

        FileUploadVO stored = storeAttachment(file, reportId);

        AftercareAttachmentVO attachment = new AftercareAttachmentVO();
        attachment.setFileId(stored.getFileId());
        attachment.setUrl(stored.getUrl());
        attachment.setSize(stored.getSize());
        attachments.add(attachment);

        String json = writeAttachments(attachments);
        reportMapper.update(null, Wrappers.<AftercareReport>lambdaUpdate()
                .eq(AftercareReport::getId, reportId)
                .set(AftercareReport::getAttachments, json));
        report.setAttachments(json);
        touchChecklist(report.getChecklistId());

        // 只打 ID 与 bizType：**不打原始文件名与任何内容** —— 清单属医疗信息（契约 §五·4）
        log.info("诊后检查报告附件上传 | orderId={} | reportId={} | fileId={} | bizType={} | operatorId={}",
                report.getOrderId(), reportId, stored.getFileId(), FileBizType.AFTERCARE_REPORT.name(),
                SecurityUtils.currentUserId());
        return attachment;
    }

    @Override
    @Transactional(readOnly = true)
    public FileStorageService.GuardedContent openAttachment(Long reportId, String fileId) {
        // 先拦 ADMIN 再碰任何数据：否则「条目不存在(13003) / 无权(13004)」的差别
        // 等于给了管理员一个逐个 ID 探测条目是否存在的旁路。
        requireNotAdmin();
        AftercareReport report = requireReport(reportId);
        requireInvolved(report.getOrderId());
        AftercareAttachmentVO attachment = readAttachments(report.getAttachments()).stream()
                .filter(item -> item.getFileId() != null && item.getFileId().equals(fileId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL,
                        "该附件不属于此检查报告"));
        log.info("诊后检查报告附件读取 | orderId={} | reportId={} | fileId={}",
                report.getOrderId(), reportId, fileId);
        return fileStorageService.loadGuarded(attachment.getUrl(), FileBizType.AFTERCARE_REPORT.name());
    }

    /**
     * 交给存储层落盘，并把存储层的 400 统一收成 13007。
     *
     * <p>存储层用 {@code PARAM_ERROR} 表达「类型不允许 / 超过大小上限」，
     * 那两个语义在本模块都属于「附件不合法」，对外只给一个码，前端与文档都只认一个。</p>
     */
    private FileUploadVO storeAttachment(MultipartFile file, Long reportId) {
        try {
            return fileStorageService.store(file, FileBizType.AFTERCARE_REPORT.name(), reportId,
                    SecurityUtils.currentUserId());
        } catch (BusinessException ex) {
            if (ResultCode.PARAM_ERROR.getCode().equals(ex.getCode())) {
                throw new BusinessException(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL, ex.getMessage());
            }
            throw ex;
        }
    }

    /* ================================================================== */
    /* 权限与状态门禁                                                      */
    /* ================================================================== */

    /**
     * 读路径：必须是本单相关方，且<b>不能是 ADMIN</b>。
     *
     * <p>ADMIN 这一层是防御性兜底 —— 控制器注解已经把他挡在业务层之外（HTTP 403），
     * 这里再判一次是为了「将来有人放开注解」时不至于静默变成可读。</p>
     */
    private CompanionOrder requireReadableOrder(Long orderId) {
        requireNotAdmin();
        return requireInvolved(orderId);
    }

    /**
     * 只判角色：ADMIN 一律不可见（读也拒）。
     *
     * <p>与归属校验刻意分开：归属要查库，而这一条不查库 ——
     * 在碰任何业务数据之前先把管理员挡掉，他就没有「用错误码探测数据」的余地。</p>
     */
    private static void requireNotAdmin() {
        if (SecurityUtils.currentUser().isAdmin()) {
            throw new BusinessException(ResultCode.AFTERCARE_NO_PERMISSION, "管理员不可查看诊后清单");
        }
    }

    /** 写路径：仅 FAMILY / COMPANION，且订单状态须已离开「待接单 / 已接单」 */
    private CompanionOrder requireWritableOrder(Long orderId) {
        LoginUser me = SecurityUtils.currentUser();
        if (!RoleConstants.FAMILY.equals(me.role()) && !RoleConstants.COMPANION.equals(me.role())) {
            throw new BusinessException(ResultCode.AFTERCARE_NO_PERMISSION,
                    "仅下单家属与本单陪诊员可维护诊后清单");
        }
        CompanionOrder order = requireInvolved(orderId);
        if (!WRITABLE_ORDER_STATUS.contains(order.getStatus())) {
            throw new BusinessException(ResultCode.AFTERCARE_ORDER_STATUS_ILLEGAL);
        }
        return order;
    }

    /**
     * 复用订单模块的唯一归属判定，并把 3004 翻成本模块的 13004。
     *
     * <p>其余异常（典型是 3001 订单不存在）原样透出 —— 订单不存在不是本模块的语义，
     * 换码只会让排查多绕一步。</p>
     */
    private CompanionOrder requireInvolved(Long orderId) {
        try {
            return orderService.requireInvolved(orderId);
        } catch (BusinessException ex) {
            if (ResultCode.ORDER_NO_PERMISSION.getCode().equals(ex.getCode())) {
                throw new BusinessException(ResultCode.AFTERCARE_NO_PERMISSION);
            }
            throw ex;
        }
    }

    /** 当前用户能否写（订单状态门禁 × 角色），仅用于 VO 的 {@code editable} */
    private boolean isEditable(CompanionOrder order) {
        LoginUser me = SecurityUtils.currentUserOrNull();
        if (me == null) {
            return false;
        }
        boolean writer = RoleConstants.FAMILY.equals(me.role()) || RoleConstants.COMPANION.equals(me.role());
        return writer && WRITABLE_ORDER_STATUS.contains(order.getStatus());
    }

    /* ================================================================== */
    /* 内部工具                                                            */
    /* ================================================================== */

    private AftercareChecklist findChecklist(Long orderId) {
        return checklistMapper.selectOne(Wrappers.<AftercareChecklist>lambdaQuery()
                .eq(AftercareChecklist::getOrderId, orderId)
                .last("LIMIT 1"));
    }

    private AftercareChecklist requireChecklist(Long orderId) {
        AftercareChecklist checklist = findChecklist(orderId);
        if (checklist == null) {
            throw new BusinessException(ResultCode.AFTERCARE_NOT_FOUND);
        }
        return checklist;
    }

    private AftercareReport requireReport(Long reportId) {
        AftercareReport report = reportMapper.selectById(reportId);
        if (report == null) {
            throw new BusinessException(ResultCode.AFTERCARE_ITEM_NOT_FOUND);
        }
        return report;
    }

    private AftercareAdvice requireAdvice(Long adviceId) {
        AftercareAdvice advice = adviceMapper.selectById(adviceId);
        if (advice == null) {
            throw new BusinessException(ResultCode.AFTERCARE_ITEM_NOT_FOUND);
        }
        return advice;
    }

    private AftercareFollowup requireFollowup(Long followupId) {
        AftercareFollowup followup = followupMapper.selectById(followupId);
        if (followup == null) {
            throw new BusinessException(ResultCode.AFTERCARE_ITEM_NOT_FOUND);
        }
        return followup;
    }

    /** 终态条目不可再改内容，也不可改状态（13006） */
    private static void requireNotTerminal(AftercareFollowup followup) {
        AftercareFollowupStatus current = AftercareFollowupStatus.of(followup.getStatus());
        if (current != null && current.isTerminal()) {
            throw new BusinessException(ResultCode.AFTERCARE_FOLLOWUP_STATUS_ILLEGAL);
        }
    }

    private long countReports(Long checklistId) {
        return reportMapper.selectCount(Wrappers.<AftercareReport>lambdaQuery()
                .eq(AftercareReport::getChecklistId, checklistId));
    }

    private long countAdvices(Long checklistId) {
        return adviceMapper.selectCount(Wrappers.<AftercareAdvice>lambdaQuery()
                .eq(AftercareAdvice::getChecklistId, checklistId));
    }

    private long countFollowups(Long checklistId) {
        return followupMapper.selectCount(Wrappers.<AftercareFollowup>lambdaQuery()
                .eq(AftercareFollowup::getChecklistId, checklistId));
    }

    /** 刷新容器的「最后修改人 / 时间」（不建完整审计流，ADR-0027 决策 7） */
    private void touchChecklist(Long checklistId) {
        checklistMapper.update(null, Wrappers.<AftercareChecklist>lambdaUpdate()
                .eq(AftercareChecklist::getId, checklistId)
                .set(AftercareChecklist::getLastOperatorId, SecurityUtils.currentUserId())
                .set(AftercareChecklist::getLastOperateTime, LocalDateTime.now(clock)));
    }

    private static AftercareAdviceType requireAdviceType(String raw) {
        AftercareAdviceType type = AftercareAdviceType.of(raw);
        if (type == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "医嘱类型取值不合法：" + raw + "，允许取值：" + AftercareAdviceType.allowedValues());
        }
        return type;
    }

    private static String requirePeriod(String raw) {
        String period = trimToNull(raw);
        if (period == null) {
            return null;
        }
        if (AftercareFollowupPeriod.of(period) == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "复诊时段取值不合法：" + period + "，允许取值：" + AftercareFollowupPeriod.allowedValues());
        }
        return AftercareFollowupPeriod.of(period).name();
    }

    /**
     * 复诊日期校验：不得早于今天（13005）。
     *
     * <p>编辑时若日期<b>没变</b>则放行 —— 一条昨天录入、今天已过期的待复诊条目，
     * 用户仍然有权把备注补上；只有「主动把日期改到过去」才拦。</p>
     *
     * @param raw      入参日期
     * @param existing 库里原日期（新增时传 {@code null}）
     */
    private LocalDate requireFollowupDate(LocalDate raw, LocalDate existing) {
        if (raw == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "复诊日期不能为空");
        }
        boolean unchanged = existing != null && existing.equals(raw);
        if (!unchanged && raw.isBefore(LocalDate.now(clock))) {
            throw new BusinessException(ResultCode.AFTERCARE_FOLLOWUP_DATE_ILLEGAL);
        }
        return raw;
    }

    private static String requireText(String raw, String fieldLabel) {
        String text = trimToNull(raw);
        if (text == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, fieldLabel + "不能为空");
        }
        return text;
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * 用户录入内容只过敏感词（辱骂 / 违规引流）。
     *
     * <p><b>刻意不调用 {@code ComplianceCheckUtil}</b>：医嘱转述里的「剂量」「处方」
     * 是医生原话，套医疗建议词表会把用户如实记录医生交代的内容当成违规 ——
     * 那样这个功能会从「不敢写」变成「没人写」（ADR-0027 §四）。</p>
     */
    private static void requireNoSensitiveWord(String text, String fieldLabel) {
        String hit = SensitiveWordUtil.firstHit(text);
        if (hit != null) {
            // 只打字段名与命中的词，不打原文：清单内容属医疗信息，不进日志
            log.info("诊后清单命中敏感词，已拒绝 | field={} | hit={}", fieldLabel, hit);
            throw new BusinessException(ResultCode.CONTENT_SENSITIVE, fieldLabel + "包含敏感词：" + hit);
        }
    }

    private AftercareChecklistVO toChecklistVO(AftercareChecklist checklist, CompanionOrder order) {
        List<AftercareReport> reports = reportMapper.selectList(Wrappers.<AftercareReport>lambdaQuery()
                .eq(AftercareReport::getChecklistId, checklist.getId())
                .orderByAsc(AftercareReport::getSortNo)
                .orderByAsc(AftercareReport::getId));
        List<AftercareAdvice> advices = adviceMapper.selectList(Wrappers.<AftercareAdvice>lambdaQuery()
                .eq(AftercareAdvice::getChecklistId, checklist.getId())
                .orderByAsc(AftercareAdvice::getSortNo)
                .orderByAsc(AftercareAdvice::getId));
        List<AftercareFollowup> followups = followupMapper.selectList(Wrappers.<AftercareFollowup>lambdaQuery()
                .eq(AftercareFollowup::getChecklistId, checklist.getId())
                .orderByAsc(AftercareFollowup::getSortNo)
                .orderByAsc(AftercareFollowup::getId));

        AftercareChecklistVO vo = new AftercareChecklistVO();
        vo.setId(checklist.getId());
        vo.setOrderId(checklist.getOrderId());
        vo.setElderId(checklist.getElderId());
        vo.setRemark(checklist.getRemark());
        vo.setLastOperatorId(checklist.getLastOperatorId());
        vo.setLastOperateTime(checklist.getLastOperateTime());
        vo.setCreateTime(checklist.getCreateTime());
        vo.setUpdateTime(checklist.getUpdateTime());
        vo.setReportCount(reports.size());
        vo.setAdviceCount(advices.size());
        vo.setFollowupCount(followups.size());
        vo.setEditable(isEditable(order));
        vo.setReports(reports.stream()
                .map(report -> AftercareReportVO.of(report, readAttachments(report.getAttachments())))
                .toList());
        vo.setAdvices(advices.stream().map(AftercareAdviceVO::of).toList());
        vo.setFollowups(followups.stream().map(AftercareFollowupVO::of).toList());
        return vo;
    }

    /** JSON 列 → 附件列表；脏数据不抛异常，只降级为「没有附件」（一条脏数据不该让清单打不开） */
    private List<AftercareAttachmentVO> readAttachments(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<AftercareAttachmentVO>>() {
            });
        } catch (JsonProcessingException ex) {
            log.warn("检查报告附件 JSON 解析失败，已按空处理 | len={}", json.length());
            return List.of();
        }
    }

    /** 附件列表 → JSON 列；空列表按「没附件」处理（存 {@code null} 而不是 {@code []}） */
    private String writeAttachments(List<AftercareAttachmentVO> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(attachments);
        } catch (JsonProcessingException ex) {
            // 不打内容，只打条数
            log.warn("检查报告附件序列化失败 | size={}", attachments.size());
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "附件保存失败，请稍后重试");
        }
    }
}
