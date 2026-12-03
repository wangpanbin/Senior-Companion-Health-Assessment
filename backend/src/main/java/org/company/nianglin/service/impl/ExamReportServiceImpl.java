package org.company.nianglin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.common.PageResult;
import org.company.nianglin.common.ResultCode;
import org.company.nianglin.constant.FileBizType;
import org.company.nianglin.constant.OcrStatus;
import org.company.nianglin.constant.OrderStatus;
import org.company.nianglin.constant.ReportType;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.dto.ExamReportCreateDTO;
import org.company.nianglin.dto.ExamReportQuery;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.entity.ExamReport;
import org.company.nianglin.entity.SysFile;
import org.company.nianglin.entity.SysUser;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.CompanionOrderMapper;
import org.company.nianglin.mapper.ExamReportMapper;
import org.company.nianglin.mapper.SysFileMapper;
import org.company.nianglin.mapper.SysUserMapper;
import org.company.nianglin.security.SecurityUtils;
import org.company.nianglin.service.ElderService;
import org.company.nianglin.service.ExamReportService;
import org.company.nianglin.vo.ExamReportVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 报告资料库实现（V7）。
 *
 * <p>契约见 {@code docs/api/18-exam-report.md}。</p>
 *
 * <h3>权限为什么在 Service 层而不是注解层</h3>
 *
 * <p>「是不是陪诊员」注解能表达，「这个陪诊员此刻能不能看<b>这位老人</b>的报告」表达不了 ——
 * 后者要查订单。同理家属侧要查绑定关系。所以角色注解只做粗筛，
 * 真正的可见性由 {@link #requireVisible} 统一判定，所有读入口（列表 / 详情 / 受控读取）
 * 都必须过这一关。</p>
 *
 * <h3>陪诊员为什么是「订单驱动」而不是「曾服务过」</h3>
 *
 * <p>报告里有化验值与影像结论，比订单地址更敏感。给陪诊员永久访问权，
 * 等于让他们长期留存老人病历；而「到院出示」这个场景天然有起止 ——
 * 订单就是那个边界。订单一旦 COMPLETED / REVIEWED / CANCELLED，访问立即失效。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExamReportServiceImpl implements ExamReportService {

    /** 允许归档的扩展名 → 文件形态。PDF 是电子版，其余是翻拍件 */
    private static final Map<String, String> EXT_TO_TYPE = Map.of(
            "pdf", "PDF",
            "jpg", "IMAGE",
            "jpeg", "IMAGE",
            "png", "IMAGE"
    );

    /** 陪诊员可见的订单状态：接单后、服务结束前 */
    private static final Set<String> COMPANION_VISIBLE_STATUS = Set.of(
            OrderStatus.ACCEPTED.name(),
            OrderStatus.IN_SERVICE.name()
    );

    private static final int MAX_KEYWORD_LENGTH = 100;

    private final ExamReportMapper examReportMapper;
    private final SysFileMapper sysFileMapper;
    private final SysUserMapper sysUserMapper;
    private final CompanionOrderMapper companionOrderMapper;
    private final ElderService elderService;

    // ==================================================================== 写

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ExamReportVO create(ExamReportCreateDTO dto) {
        Long userId = SecurityUtils.currentUserId();
        // ① 老人必须存在且当前用户有权访问（家属走绑定关系，管理员放行，陪诊员在此被挡）
        elderService.requireAccessible(dto.getElderId());

        // ② 文件必须是本人在本次会话里按 EXAM_REPORT 上传的
        SysFile file = sysFileMapper.selectOne(new LambdaQueryWrapper<SysFile>()
                .eq(SysFile::getFileId, dto.getFileId())
                .last("limit 1"));
        if (file == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "报告文件不存在，请重新上传");
        }
        if (!FileBizType.EXAM_REPORT.name().equals(file.getBizType())) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "该文件不是报告文件（bizType 须为 EXAM_REPORT）");
        }
        if (!Objects.equals(userId, file.getUploaderId())) {
            // 不允许拿别人上传的文件来建档：那等于替他人"归档"一份自己没看过的资料
            throw new BusinessException(ResultCode.PARAM_ERROR, "该文件不属于当前用户");
        }

        // ③ 文件形态由服务端按扩展名判定，不接受前端传入
        String ext = file.getExt() == null ? "" : file.getExt().toLowerCase();
        String fileType = EXT_TO_TYPE.get(ext);
        if (fileType == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "报告仅支持 pdf / jpg / png，当前文件类型为 " + ext);
        }

        // ④ 一份文件只归一次档（uk_file 是最终防线，这里先给出可读的错误）
        Long dup = examReportMapper.selectCount(new LambdaQueryWrapper<ExamReport>()
                .eq(ExamReport::getFileId, dto.getFileId()));
        if (dup != null && dup > 0) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "该文件已归档过，请勿重复提交");
        }

        // ⑤ 类别可空，但传了就必须合法
        String reportType = dto.getReportType();
        if (reportType != null && !reportType.isBlank() && ReportType.of(reportType) == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "报告类别取值不合法");
        }

        ExamReport entity = new ExamReport();
        entity.setElderId(dto.getElderId());
        entity.setFileId(dto.getFileId());
        entity.setFileType(fileType);
        entity.setTitle(dto.getTitle().trim());
        entity.setReportType(reportType == null || reportType.isBlank() ? null : ReportType.of(reportType).name());
        entity.setHospital(trimToNull(dto.getHospital()));
        entity.setReportDate(dto.getReportDate());
        entity.setRemark(trimToNull(dto.getRemark()));
        entity.setUploadBy(userId);
        // OCR 默认不做：功能不依赖它，列表与详情照常展示原件
        entity.setOcrStatus(OcrStatus.NONE.name());
        examReportMapper.insert(entity);

        log.info("报告归档完成 | id={} | elderId={} | fileType={} | uploadBy={}",
                entity.getId(), entity.getElderId(), fileType, userId);
        return ExamReportVO.ofDetail(entity, nicknameOf(userId));
    }

    // ==================================================================== 读

    @Override
    public PageResult<ExamReportVO> page(ExamReportQuery query) {
        // 列表与详情、受控读取同一把尺子：ADMIN 放行 → 陪诊员订单驱动 → 其余走绑定关系。
        // 早先这里直接 requireAccessible，会把陪诊员整段挡在 2001 ——
        // 而「到院出示」正是列表最需要工作的角色。
        requireElderVisible(query.getElderId());

        LambdaQueryWrapper<ExamReport> wrapper = new LambdaQueryWrapper<ExamReport>()
                .eq(ExamReport::getElderId, query.getElderId());

        String keyword = trimToNull(query.getKeyword());
        if (keyword != null) {
            if (keyword.length() > MAX_KEYWORD_LENGTH) {
                throw new BusinessException(ResultCode.PARAM_ERROR, "关键字过长");
            }
            // 只搜报告名与医院：ocrText 不参与检索 ——
            // 正文检索要等 OCR 铺开后再做，现在放开会让"搜不到"变成误解
            wrapper.and(w -> w.like(ExamReport::getTitle, keyword)
                    .or().like(ExamReport::getHospital, keyword));
        }
        String reportType = trimToNull(query.getReportType());
        if (reportType != null) {
            if (ReportType.of(reportType) == null) {
                throw new BusinessException(ResultCode.PARAM_ERROR, "报告类别取值不合法");
            }
            wrapper.eq(ExamReport::getReportType, ReportType.of(reportType).name());
        }
        wrapper.orderByDesc(ExamReport::getCreateTime).orderByDesc(ExamReport::getId);

        IPage<ExamReport> page = examReportMapper.selectPage(query.toPage(), wrapper);
        List<ExamReport> records = page.getRecords();
        Map<Long, String> nameMap = nameMapOf(records.stream().map(ExamReport::getUploadBy).toList());

        PageResult<ExamReportVO> result = new PageResult<>();
        result.setTotal(page.getTotal());
        result.setPage(page.getCurrent());
        result.setSize(page.getSize());
        result.setPages(page.getPages());
        result.setRecords(records.stream()
                .map(e -> ExamReportVO.ofList(e, nameMap.get(e.getUploadBy())))
                .toList());
        return result;
    }

    @Override
    public ExamReportVO detail(Long id) {
        ExamReport entity = requireExisting(id);
        requireVisible(entity);
        return ExamReportVO.ofDetail(entity, nicknameOf(entity.getUploadBy()));
    }

    // ==================================================================== 删

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        ExamReport entity = requireExisting(id);
        Long userId = SecurityUtils.currentUserId();
        boolean admin = RoleConstants.ADMIN.equals(SecurityUtils.currentRole());
        boolean uploader = Objects.equals(userId, entity.getUploadBy());

        if (!admin && !uploader) {
            // 非上传人：只有该老人的绑定家属可以删（家属能管自己家人的资料）
            if (!RoleConstants.FAMILY.equals(SecurityUtils.currentRole())) {
                throw new BusinessException(ResultCode.FORBIDDEN, "无权删除该报告");
            }
            elderService.requireAccessible(entity.getElderId());
        }

        // 逻辑删除：只删归档记录，物理文件仍可能被其它记录或聊天引用
        examReportMapper.deleteById(id);
        log.info("报告归档已删除 | id={} | operatorId={} | admin={}", id, userId, admin);
    }

    // ==================================================================== 受控读取

    @Override
    public ReportContent openFile(Long id) {
        ExamReport entity = requireExisting(id);
        requireVisible(entity);

        SysFile file = sysFileMapper.selectOne(new LambdaQueryWrapper<SysFile>()
                .eq(SysFile::getFileId, entity.getFileId())
                .last("limit 1"));
        if (file == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "报告文件已不存在");
        }
        // 纵深防御：归档记录与文件类型必须自洽，避免脏数据把别的用途的文件当作报告吐出
        if (!FileBizType.EXAM_REPORT.name().equals(file.getBizType())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "该文件不属于报告资料");
        }

        Path path = file.getStorePath() == null ? null : Paths.get(file.getStorePath());
        if (path == null || !Files.exists(path)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "报告文件已不存在");
        }
        String contentType = file.getContentType() == null
                ? "application/octet-stream" : file.getContentType();
        String originName = file.getOriginName() == null ? file.getStoredName() : file.getOriginName();
        log.info("受控读取报告 | id={} | requesterId={} | role={}",
                id, SecurityUtils.currentUserId(), SecurityUtils.currentRole());
        return new ReportContent(path, contentType, originName);
    }

    // ==================================================================== 可见性

    /**
     * 统一可见性判定：所有读入口都必须过这里。
     *
     * @throws BusinessException 不可见时抛 2001（与 {@code ElderService#requireAccessible} 同口径，
     *                           刻意不区分「不存在」与「无权」，避免按 ID 枚举他人报告）
     */
    private void requireVisible(ExamReport entity) {
        String role = SecurityUtils.currentRole();
        if (RoleConstants.ADMIN.equals(role)) {
            return;
        }
        if (RoleConstants.COMPANION.equals(role)) {
            requireCompanionOrder(entity.getElderId());
            return;
        }
        // FAMILY / ELDER：绑定关系与本人身份都由既有守卫判定
        elderService.requireAccessible(entity.getElderId());
    }

    /**
     * 列表入口的老人可见性：与 {@link #requireVisible(ExamReport)} 同口径，
     * 只是列表还拿不到实体，先按 {@code elderId} 判角色。
     */
    private void requireElderVisible(Long elderId) {
        String role = SecurityUtils.currentRole();
        if (RoleConstants.ADMIN.equals(role)) {
            return;
        }
        if (RoleConstants.COMPANION.equals(role)) {
            requireCompanionOrder(elderId);
            return;
        }
        elderService.requireAccessible(elderId);
    }

    /**
     * 陪诊员可见性：当前必须有一条本人接单、且处于接单后 / 服务中的订单。
     *
     * <p>订单结束即失效 —— 这是刻意的时限，不是遗漏。</p>
     */
    private void requireCompanionOrder(Long elderId) {
        Long companionId = SecurityUtils.currentUserId();
        Long count = companionOrderMapper.selectCount(new LambdaQueryWrapper<CompanionOrder>()
                .eq(CompanionOrder::getElderId, elderId)
                .eq(CompanionOrder::getCompanionId, companionId)
                .in(CompanionOrder::getStatus, COMPANION_VISIBLE_STATUS));
        if (count == null || count == 0) {
            throw new BusinessException(ResultCode.ELDER_NOT_FOUND);
        }
    }

    // ==================================================================== 工具

    private ExamReport requireExisting(Long id) {
        ExamReport entity = id == null ? null : examReportMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "报告不存在或已删除");
        }
        return entity;
    }

    private String nicknameOf(Long userId) {
        if (userId == null) {
            return null;
        }
        SysUser user = sysUserMapper.selectById(userId);
        return user == null ? null : user.getNickname();
    }

    /** 批量取昵称，避免列表 N+1 */
    private Map<Long, String> nameMapOf(Collection<Long> ids) {
        List<Long> distinct = ids == null ? Collections.emptyList()
                : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Collections.emptyMap();
        }
        return sysUserMapper.selectBatchIds(distinct).stream()
                .collect(Collectors.toMap(SysUser::getId, SysUser::getNickname, (a, b) -> a));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
