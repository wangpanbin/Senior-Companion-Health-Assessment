package org.company.nianglin.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.company.nianglin.common.ResultCode;
import org.company.nianglin.config.AftercareProperties;
import org.company.nianglin.constant.AftercareFollowupStatus;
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
import org.company.nianglin.service.impl.AftercareServiceImpl;
import org.company.nianglin.vo.AftercareAttachmentVO;
import org.company.nianglin.vo.FileUploadVO;
import org.company.nianglin.support.MybatisLambdaCache;
import org.company.nianglin.vo.AftercareChecklistVO;
import org.company.nianglin.vo.AftercareReportVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.io.ByteArrayInputStream;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 诊后清单核心口径单测（ADR-0027）。
 *
 * <p>纯 Mockito，不起 Spring 容器：本类盯的是**判断逻辑**（状态门禁、幂等、
 * 越权翻码、敏感词边界、条目上限、复诊状态机），这些都不需要真实数据库。</p>
 *
 * <p>登录态用 {@code SecurityContextHolder} 直接塞 {@link LoginUser}，
 * 不 mock 静态方法 —— {@code SecurityUtils} 读的就是这个上下文，
 * 这样测的仍是真实的那条读取链路。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("诊后清单：门禁 / 幂等 / 越权 / 敏感词边界 / 上限 / 复诊状态机")
class AftercareServiceTest {

    private static final Long ORDER_ID = 1025L;
    private static final Long CHECKLIST_ID = 9001L;
    private static final Long REPORT_ID = 9101L;
    private static final Long ADVICE_ID = 9201L;
    private static final Long FOLLOWUP_ID = 9301L;
    private static final Long FAMILY_ID = 125L;
    private static final Long COMPANION_ID = 301L;
    private static final Long ELDER_PROFILE_ID = 425L;

    /** 固定时钟：北京时间 2026-12-03 08:00 —— 「今天」因此恒为 2026-12-03 */
    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @Mock
    private AftercareChecklistMapper checklistMapper;
    @Mock
    private AftercareReportMapper reportMapper;
    @Mock
    private AftercareAdviceMapper adviceMapper;
    @Mock
    private AftercareFollowupMapper followupMapper;
    @Mock
    private OrderService orderService;
    @Mock
    private FileStorageService fileStorageService;

    private AftercareServiceImpl service;

    @BeforeAll
    static void warmUpMybatisLambdaCache() {
        // 不预热的话 wrapper.set(...) 会抛「can not find lambda cache for this entity」
        MybatisLambdaCache.warmUp();
    }

    @BeforeEach
    void setUp() {
        service = new AftercareServiceImpl(checklistMapper, reportMapper, adviceMapper, followupMapper,
                orderService, fileStorageService, new ObjectMapper(), FIXED_CLOCK, new AftercareProperties());
        login(FAMILY_ID, RoleConstants.FAMILY);
        // toChecklistVO 会查三类条目；不 stub 的话 Mockito 默认返回 null，VO 装配会 NPE
        when(reportMapper.selectList(any())).thenReturn(List.of());
        when(adviceMapper.selectList(any())).thenReturn(List.of());
        when(followupMapper.selectList(any())).thenReturn(List.of());
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    /* ================================================================== */
    /* 容器：状态门禁与幂等                                                */
    /* ================================================================== */

    @Test
    @DisplayName("创建清单 · 订单 PENDING → 13002（还没开始服务，谈不上诊后）")
    void createChecklistShouldRejectPendingOrder() {
        givenOrder(OrderStatus.PENDING);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.createChecklist(ORDER_ID));

        assertEquals(ResultCode.AFTERCARE_ORDER_STATUS_ILLEGAL.getCode(), ex.getCode());
        verify(checklistMapper, never()).insert(any(AftercareChecklist.class));
    }

    @Test
    @DisplayName("创建清单 · 订单 ACCEPTED → 13002")
    void createChecklistShouldRejectAcceptedOrder() {
        givenOrder(OrderStatus.ACCEPTED);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.createChecklist(ORDER_ID));

        assertEquals(ResultCode.AFTERCARE_ORDER_STATUS_ILLEGAL.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("创建清单 · 已存在 → 返回同一条，不产生第二行（幂等）")
    void createChecklistShouldBeIdempotent() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());

        AftercareChecklistVO vo = service.createChecklist(ORDER_ID);

        assertEquals(CHECKLIST_ID, vo.getId());
        verify(checklistMapper, never()).insert(any(AftercareChecklist.class));
    }

    @Test
    @DisplayName("创建清单 · 不存在 → 插入并冗余订单上的三方 ID")
    void createChecklistShouldInsertWithOrderSnapshot() {
        givenOrder(OrderStatus.IN_SERVICE);
        when(checklistMapper.selectOne(any())).thenReturn(null);

        AftercareChecklistVO vo = service.createChecklist(ORDER_ID);

        ArgumentCaptor<AftercareChecklist> captor = ArgumentCaptor.forClass(AftercareChecklist.class);
        verify(checklistMapper).insert(captor.capture());
        AftercareChecklist saved = captor.getValue();
        assertEquals(ORDER_ID, saved.getOrderId());
        assertEquals(ELDER_PROFILE_ID, saved.getElderId());
        assertEquals(FAMILY_ID, saved.getFamilyId());
        assertEquals(COMPANION_ID, saved.getCompanionId());
        assertEquals(FAMILY_ID, saved.getLastOperatorId());
        assertNotNull(saved.getLastOperateTime());
        assertNotNull(vo);
    }

    @Test
    @DisplayName("读取清单 · 尚未创建 → 返回 null（不是 13001）")
    void getChecklistShouldReturnNullWhenAbsent() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(null);

        assertNull(service.getChecklist(ORDER_ID));
    }

    @Test
    @DisplayName("读取清单 · ADMIN → 13004，且根本不进订单归属校验（ADMIN 在那里是直通放行的）")
    void getChecklistShouldRejectAdminBeforeInvolvement() {
        login(1L, RoleConstants.ADMIN);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.getChecklist(ORDER_ID));

        assertEquals(ResultCode.AFTERCARE_NO_PERMISSION.getCode(), ex.getCode());
        verify(orderService, never()).requireInvolved(any(Long.class));
    }

    @Test
    @DisplayName("读取清单 · 无关方（3004）→ 翻成本模块的 13004")
    void getChecklistShouldMapOrderNoPermissionTo13004() {
        when(orderService.requireInvolved(ORDER_ID))
                .thenThrow(new BusinessException(ResultCode.ORDER_NO_PERMISSION));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.getChecklist(ORDER_ID));

        assertEquals(ResultCode.AFTERCARE_NO_PERMISSION.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("读取清单 · 订单不存在（3001）→ 原样透出，不换码")
    void getChecklistShouldPropagateOrderNotFound() {
        when(orderService.requireInvolved(ORDER_ID))
                .thenThrow(new BusinessException(ResultCode.ORDER_NOT_FOUND));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.getChecklist(ORDER_ID));

        assertEquals(ResultCode.ORDER_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("读取清单 · editable 随角色变化：家属可写、老人只读")
    void editableShouldFollowRole() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());

        assertTrue(service.getChecklist(ORDER_ID).getEditable());

        login(225L, RoleConstants.ELDER);
        assertFalse(service.getChecklist(ORDER_ID).getEditable());
    }

    @Test
    @DisplayName("读取清单 · editable 随订单状态变化：PENDING 单不可写")
    void editableShouldFollowOrderStatus() {
        givenOrder(OrderStatus.PENDING);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());

        assertFalse(service.getChecklist(ORDER_ID).getEditable());
    }

    @Test
    @DisplayName("更新备注 · 传空串等于清空 → 走显式 set（updateById 会静默跳过 null）")
    void updateRemarkShouldClearWhenBlank() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        AftercareChecklistUpdateDTO dto = new AftercareChecklistUpdateDTO();
        dto.setRemark("   ");

        AftercareChecklistVO vo = service.updateRemark(ORDER_ID, dto);

        assertNull(vo.getRemark());
        verify(checklistMapper, times(1)).update(any(), any());
        verify(checklistMapper, never()).updateById(any(AftercareChecklist.class));
    }

    @Test
    @DisplayName("更新备注 · 清单未创建 → 13001")
    void updateRemarkShouldRejectWhenChecklistMissing() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateRemark(ORDER_ID, new AftercareChecklistUpdateDTO()));

        assertEquals(ResultCode.AFTERCARE_NOT_FOUND.getCode(), ex.getCode());
    }

    /* ================================================================== */
    /* 检查报告                                                            */
    /* ================================================================== */

    @Test
    @DisplayName("新增报告 · 清单未创建 → 13001（不自动建容器，口径见契约 §4）")
    void createReportShouldRejectWhenChecklistMissing() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createReport(ORDER_ID, reportDto("血常规")));

        assertEquals(ResultCode.AFTERCARE_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("新增报告 · 条目数已达上限 → 13008")
    void createReportShouldRejectWhenLimitReached() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        when(reportMapper.selectCount(any())).thenReturn(20L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createReport(ORDER_ID, reportDto("血常规")));

        assertEquals(ResultCode.AFTERCARE_ITEM_LIMIT_EXCEEDED.getCode(), ex.getCode());
        verify(reportMapper, never()).insert(any(AftercareReport.class));
    }

    @Test
    @DisplayName("新增报告 · 命中敏感词 → 6003")
    void createReportShouldRejectSensitiveWord() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        when(reportMapper.selectCount(any())).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createReport(ORDER_ID, reportDto("血常规，加微信发你")));

        assertEquals(ResultCode.CONTENT_SENSITIVE.getCode(), ex.getCode());
        verify(reportMapper, never()).insert(any(AftercareReport.class));
    }

    @Test
    @DisplayName("编辑报告 · 条目不存在 → 13003")
    void updateReportShouldRejectMissingItem() {
        when(reportMapper.selectById(REPORT_ID)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateReport(REPORT_ID, reportDto("血常规")));

        assertEquals(ResultCode.AFTERCARE_ITEM_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("编辑报告 · 附件列不被触碰（附件只能走专属端点）")
    void updateReportShouldNotTouchAttachments() {
        givenOrder(OrderStatus.COMPLETED);
        AftercareReport report = new AftercareReport();
        report.setId(REPORT_ID);
        report.setChecklistId(CHECKLIST_ID);
        report.setOrderId(ORDER_ID);
        report.setAttachments("[{\"fileId\":\"f_1\",\"url\":\"/uploads/x.pdf\"}]");
        when(reportMapper.selectById(REPORT_ID)).thenReturn(report);

        AftercareReportVO vo = service.updateReport(REPORT_ID, reportDto("血常规"));

        // 只更新条目自身（一次 update），且返回的 VO 仍带着原有附件 —— 证明附件列没被清掉
        verify(reportMapper, times(1)).update(any(), any());
        assertEquals(1, vo.getAttachments().size());
        assertEquals("f_1", vo.getAttachments().get(0).getFileId());
    }

    /* ================================================================== */
    /* 医嘱要点：两套词表的边界                                            */
    /* ================================================================== */

    @Test
    @DisplayName("新增医嘱 · 含「剂量」「处方」等医生原话 → 正常保存（刻意不过医疗建议词表）")
    void createAdviceShouldAllowMedicalWordsFromUser() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        when(adviceMapper.selectCount(any())).thenReturn(0L);
        AftercareAdviceDTO dto = adviceDto("MEDICATION", "按处方剂量服用，具体以就诊医院交代为准");

        service.createAdvice(ORDER_ID, dto);

        ArgumentCaptor<AftercareAdvice> captor = ArgumentCaptor.forClass(AftercareAdvice.class);
        verify(adviceMapper).insert(captor.capture());
        assertEquals("MEDICATION", captor.getValue().getAdviceType());
    }

    @Test
    @DisplayName("新增医嘱 · 含辱骂 / 违规引流词 → 6003（敏感词这一套仍然生效）")
    void createAdviceShouldRejectSensitiveWord() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        when(adviceMapper.selectCount(any())).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createAdvice(ORDER_ID, adviceDto("OTHER", "有问题加微信聊")));

        assertEquals(ResultCode.CONTENT_SENSITIVE.getCode(), ex.getCode());
        verify(adviceMapper, never()).insert(any(AftercareAdvice.class));
    }

    @Test
    @DisplayName("新增医嘱 · 类型非法 → 400 且提示带允许取值")
    void createAdviceShouldRejectUnknownType() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        when(adviceMapper.selectCount(any())).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createAdvice(ORDER_ID, adviceDto("DOSAGE", "随便写点")));

        assertEquals(ResultCode.PARAM_ERROR.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("MEDICATION"));
    }

    /* ================================================================== */
    /* 复诊：日期与状态机                                                  */
    /* ================================================================== */

    @Test
    @DisplayName("新增复诊 · 日期早于今天 → 13005")
    void createFollowupShouldRejectPastDate() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        when(followupMapper.selectCount(any())).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createFollowup(ORDER_ID, followupDto(LocalDate.of(2026, 12, 1))));

        assertEquals(ResultCode.AFTERCARE_FOLLOWUP_DATE_ILLEGAL.getCode(), ex.getCode());
        verify(followupMapper, never()).insert(any(AftercareFollowup.class));
    }

    @Test
    @DisplayName("新增复诊 · 未来日期 → 落库且状态为 PENDING（提醒只扫这一档）")
    void createFollowupShouldDefaultToPending() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(checklist());
        when(followupMapper.selectCount(any())).thenReturn(0L);

        service.createFollowup(ORDER_ID, followupDto(LocalDate.of(2026, 12, 17)));

        ArgumentCaptor<AftercareFollowup> captor = ArgumentCaptor.forClass(AftercareFollowup.class);
        verify(followupMapper).insert(captor.capture());
        assertEquals(AftercareFollowupStatus.PENDING.name(), captor.getValue().getStatus());
        assertNull(captor.getValue().getDoneTime());
    }

    @Test
    @DisplayName("编辑复诊 · 日期没变且已过期 → 放行（补备注不该被日期规则卡住）")
    void updateFollowupShouldAllowUnchangedPastDate() {
        givenOrder(OrderStatus.COMPLETED);
        AftercareFollowup followup = followup(LocalDate.of(2026, 12, 1), AftercareFollowupStatus.PENDING);
        when(followupMapper.selectById(FOLLOWUP_ID)).thenReturn(followup);

        service.updateFollowup(FOLLOWUP_ID, followupDto(LocalDate.of(2026, 12, 1)));

        verify(followupMapper, times(1)).update(any(), any());
    }

    @Test
    @DisplayName("编辑复诊 · 主动把日期改到过去 → 13005")
    void updateFollowupShouldRejectMovedToPastDate() {
        givenOrder(OrderStatus.COMPLETED);
        when(followupMapper.selectById(FOLLOWUP_ID))
                .thenReturn(followup(LocalDate.of(2026, 12, 17), AftercareFollowupStatus.PENDING));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateFollowup(FOLLOWUP_ID, followupDto(LocalDate.of(2026, 12, 1))));

        assertEquals(ResultCode.AFTERCARE_FOLLOWUP_DATE_ILLEGAL.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("编辑复诊 · 终态条目 → 13006（已复诊是闭环事实，不可推翻）")
    void updateFollowupShouldRejectTerminal() {
        givenOrder(OrderStatus.COMPLETED);
        when(followupMapper.selectById(FOLLOWUP_ID))
                .thenReturn(followup(LocalDate.of(2026, 12, 17), AftercareFollowupStatus.DONE));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateFollowup(FOLLOWUP_ID, followupDto(LocalDate.of(2026, 12, 18))));

        assertEquals(ResultCode.AFTERCARE_FOLLOWUP_STATUS_ILLEGAL.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("标记复诊 · PENDING → DONE 写入 doneTime")
    void updateFollowupStatusShouldWriteDoneTime() {
        givenOrder(OrderStatus.COMPLETED);
        when(followupMapper.selectById(FOLLOWUP_ID))
                .thenReturn(followup(LocalDate.of(2026, 12, 17), AftercareFollowupStatus.PENDING));
        AftercareFollowupStatusDTO dto = new AftercareFollowupStatusDTO();
        dto.setStatus("DONE");

        service.updateFollowupStatus(FOLLOWUP_ID, dto);

        verify(followupMapper, times(1)).update(any(), any());
    }

    @Test
    @DisplayName("标记复诊 · 改回 PENDING → 13006")
    void updateFollowupStatusShouldRejectBackToPending() {
        givenOrder(OrderStatus.COMPLETED);
        when(followupMapper.selectById(FOLLOWUP_ID))
                .thenReturn(followup(LocalDate.of(2026, 12, 17), AftercareFollowupStatus.PENDING));
        AftercareFollowupStatusDTO dto = new AftercareFollowupStatusDTO();
        dto.setStatus("PENDING");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateFollowupStatus(FOLLOWUP_ID, dto));

        assertEquals(ResultCode.AFTERCARE_FOLLOWUP_STATUS_ILLEGAL.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("标记复诊 · 终态条目再次标记 → 13006")
    void updateFollowupStatusShouldRejectTerminal() {
        givenOrder(OrderStatus.COMPLETED);
        when(followupMapper.selectById(FOLLOWUP_ID))
                .thenReturn(followup(LocalDate.of(2026, 12, 17), AftercareFollowupStatus.CANCELLED));
        AftercareFollowupStatusDTO dto = new AftercareFollowupStatusDTO();
        dto.setStatus("DONE");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateFollowupStatus(FOLLOWUP_ID, dto));

        assertEquals(ResultCode.AFTERCARE_FOLLOWUP_STATUS_ILLEGAL.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("标记复诊 · 状态取值非法 → 400")
    void updateFollowupStatusShouldRejectUnknownStatus() {
        givenOrder(OrderStatus.COMPLETED);
        when(followupMapper.selectById(FOLLOWUP_ID))
                .thenReturn(followup(LocalDate.of(2026, 12, 17), AftercareFollowupStatus.PENDING));
        AftercareFollowupStatusDTO dto = new AftercareFollowupStatusDTO();
        dto.setStatus("FINISHED");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateFollowupStatus(FOLLOWUP_ID, dto));

        assertEquals(ResultCode.PARAM_ERROR.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("删除复诊 · 终态条目可删（删除是「这条不要了」，与改内容不同）")
    void deleteFollowupShouldAllowTerminal() {
        givenOrder(OrderStatus.COMPLETED);
        when(followupMapper.selectById(FOLLOWUP_ID))
                .thenReturn(followup(LocalDate.of(2026, 12, 17), AftercareFollowupStatus.DONE));

        service.deleteFollowup(FOLLOWUP_ID);

        verify(followupMapper).deleteById(FOLLOWUP_ID);
    }

    /* ================================================================== */
    /* 检查报告附件                                                        */
    /* ================================================================== */

    @Test
    @DisplayName("上传附件 · 已有 3 个 → 13007（上限由配置控制）")
    void uploadAttachmentShouldRejectWhenLimitReached() {
        givenOrder(OrderStatus.COMPLETED);
        when(reportMapper.selectById(REPORT_ID)).thenReturn(reportWithAttachments(3));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.uploadAttachment(REPORT_ID, pngFile()));

        assertEquals(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode(), ex.getCode());
        verify(fileStorageService, never()).store(any(MultipartFile.class), anyString(), any(Long.class), any(Long.class));
    }

    @Test
    @DisplayName("上传附件 · 空文件 → 13007")
    void uploadAttachmentShouldRejectEmptyFile() {
        givenOrder(OrderStatus.COMPLETED);
        when(reportMapper.selectById(REPORT_ID)).thenReturn(reportWithAttachments(0));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.uploadAttachment(REPORT_ID,
                        new MockMultipartFile("file", "a.png", "image/png", new byte[0])));

        assertEquals(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("上传附件 · 超过大小上限 → 13007")
    void uploadAttachmentShouldRejectOversize() {
        givenOrder(OrderStatus.COMPLETED);
        when(reportMapper.selectById(REPORT_ID)).thenReturn(reportWithAttachments(0));
        // 11MB：默认上限 10MB
        MultipartFile big = new MockMultipartFile("file", "a.png", "image/png", new byte[11 * 1024 * 1024]);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.uploadAttachment(REPORT_ID, big));

        assertEquals(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode(), ex.getCode());
        verify(fileStorageService, never()).store(any(MultipartFile.class), anyString(), any(Long.class), any(Long.class));
    }

    @Test
    @DisplayName("上传附件 · 存储层按文件头拒收（400）→ 统一收成 13007")
    void uploadAttachmentShouldRemapStorageParamError() {
        givenOrder(OrderStatus.COMPLETED);
        when(reportMapper.selectById(REPORT_ID)).thenReturn(reportWithAttachments(0));
        when(fileStorageService.store(any(MultipartFile.class), anyString(), any(Long.class), any(Long.class)))
                .thenThrow(new BusinessException(ResultCode.PARAM_ERROR, "文件类型不允许"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.uploadAttachment(REPORT_ID, pngFile()));

        assertEquals(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("上传附件 · 成功 → 追加进 attachments、bizType 走专属类型、bizId 是报告 ID")
    void uploadAttachmentShouldAppendAndPersist() throws Exception {
        givenOrder(OrderStatus.COMPLETED);
        AftercareReport report = reportWithAttachments(1);
        when(reportMapper.selectById(REPORT_ID)).thenReturn(report);
        when(fileStorageService.store(any(MultipartFile.class), eq("AFTERCARE_REPORT"), eq(REPORT_ID), eq(FAMILY_ID)))
                .thenReturn(new FileUploadVO().setFileId("f_new").setUrl("/uploads/202612/new.png").setSize(16L));

        AftercareAttachmentVO vo = service.uploadAttachment(REPORT_ID, pngFile());

        assertEquals("f_new", vo.getFileId());
        assertEquals(16L, vo.getSize());
        // 落库参数：专属 bizType + bizId 是报告 ID + 上传人是当前登录人
        verify(fileStorageService).store(any(MultipartFile.class), eq("AFTERCARE_REPORT"), eq(REPORT_ID), eq(FAMILY_ID));
        // 回写：原有 1 个 + 新增 1 个 = 2 个，且新附件在列表里（解析回对象再断言，不数字符串）
        assertNotNull(report.getAttachments(), "附件列必须被回写");
        List<AftercareAttachmentVO> written = new ObjectMapper().readValue(report.getAttachments(),
                new TypeReference<List<AftercareAttachmentVO>>() {
                });
        assertEquals(2, written.size());
        assertEquals("f_new", written.get(1).getFileId());
        assertEquals("/uploads/202612/new.png", written.get(1).getUrl());
        verify(reportMapper).update(any(), any());
    }

    @Test
    @DisplayName("读取附件 · fileId 不属于该条目 → 13007")
    void openAttachmentShouldRejectForeignFileId() {
        givenOrder(OrderStatus.COMPLETED);
        when(reportMapper.selectById(REPORT_ID)).thenReturn(reportWithAttachments(1));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.openAttachment(REPORT_ID, "f_other"));

        assertEquals(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode(), ex.getCode());
        verify(fileStorageService, never()).loadGuarded(anyString(), anyString());
    }

    @Test
    @DisplayName("读取附件 · ADMIN → 13004，且不碰存储层")
    void openAttachmentShouldRejectAdmin() {
        login(1L, RoleConstants.ADMIN);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.openAttachment(REPORT_ID, "f_1"));

        assertEquals(ResultCode.AFTERCARE_NO_PERMISSION.getCode(), ex.getCode());
        // 关键：管理员连条目都没查（否则 13003/13004 的差别会泄露条目是否存在）
        verify(reportMapper, never()).selectById(any(Long.class));
        verify(fileStorageService, never()).loadGuarded(anyString(), anyString());
    }

    @Test
    @DisplayName("读取附件 · 无关方 → 13004")
    void openAttachmentShouldRejectUnrelatedParty() {
        when(orderService.requireInvolved(ORDER_ID))
                .thenThrow(new BusinessException(ResultCode.ORDER_NO_PERMISSION));
        when(reportMapper.selectById(REPORT_ID)).thenReturn(reportWithAttachments(1));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.openAttachment(REPORT_ID, "f_1"));

        assertEquals(ResultCode.AFTERCARE_NO_PERMISSION.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("读取附件 · 成功 → 委托存储层按 AFTERCARE_REPORT 取字节")
    void openAttachmentShouldDelegateToStorage() {
        givenOrder(OrderStatus.COMPLETED);
        when(reportMapper.selectById(REPORT_ID)).thenReturn(reportWithAttachments(1));
        when(fileStorageService.loadGuarded(eq("/uploads/202612/a0.png"), eq("AFTERCARE_REPORT")))
                .thenReturn(new FileStorageService.GuardedContent(
                        new ByteArrayInputStream(new byte[]{1, 2, 3}), "image/png", 3L, "a0.png"));

        FileStorageService.GuardedContent content = service.openAttachment(REPORT_ID, "f_0");

        assertEquals("image/png", content.contentType());
        assertEquals(3L, content.length());
    }

    /* ================================================================== */
    /* 夹具                                                                */
    /* ================================================================== */

    private void givenOrder(OrderStatus status) {
        CompanionOrder order = new CompanionOrder();
        order.setId(ORDER_ID);
        order.setFamilyId(FAMILY_ID);
        order.setElderId(ELDER_PROFILE_ID);
        order.setCompanionId(COMPANION_ID);
        order.setStatus(status.name());
        when(orderService.requireInvolved(ORDER_ID)).thenReturn(order);
    }

    private static AftercareChecklist checklist() {
        AftercareChecklist checklist = new AftercareChecklist();
        checklist.setId(CHECKLIST_ID);
        checklist.setOrderId(ORDER_ID);
        checklist.setElderId(ELDER_PROFILE_ID);
        checklist.setFamilyId(FAMILY_ID);
        checklist.setCompanionId(COMPANION_ID);
        return checklist;
    }

    private static AftercareFollowup followup(LocalDate date, AftercareFollowupStatus status) {
        AftercareFollowup followup = new AftercareFollowup();
        followup.setId(FOLLOWUP_ID);
        followup.setChecklistId(CHECKLIST_ID);
        followup.setOrderId(ORDER_ID);
        followup.setFollowupDate(date);
        followup.setStatus(status.name());
        return followup;
    }

    /** 带 n 个附件的报告条目（fileId 形如 f_0 / f_1 / f_2，url 形如 /uploads/202612/a0.png） */
    private static AftercareReport reportWithAttachments(int count) {
        AftercareReport report = new AftercareReport();
        report.setId(REPORT_ID);
        report.setChecklistId(CHECKLIST_ID);
        report.setOrderId(ORDER_ID);
        if (count <= 0) {
            return report;
        }
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"fileId\":\"f_").append(i).append("\",\"url\":\"/uploads/202612/a")
                    .append(i).append(".png\"}");
        }
        report.setAttachments(json.append(']').toString());
        return report;
    }

    /** 最小合法 PNG（16 字节，够判型窗口的 12 字节） */
    private static MultipartFile pngFile() {
        return new MockMultipartFile("file", "report.png", "image/png", new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44});
    }

    private static AftercareReportDTO reportDto(String itemName) {
        AftercareReportDTO dto = new AftercareReportDTO();
        dto.setItemName(itemName);
        return dto;
    }

    private static AftercareAdviceDTO adviceDto(String type, String content) {
        AftercareAdviceDTO dto = new AftercareAdviceDTO();
        dto.setAdviceType(type);
        dto.setContent(content);
        return dto;
    }

    private static AftercareFollowupDTO followupDto(LocalDate date) {
        AftercareFollowupDTO dto = new AftercareFollowupDTO();
        dto.setFollowupDate(date);
        return dto;
    }

    private static void login(long userId, String role) {
        LoginUser principal = new LoginUser(userId, "u" + userId, role, 0, "jti-" + userId,
                System.currentTimeMillis() + 3_600_000L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    /** 确认服务里确实用到了当前登录态（防止夹具漂移成「谁都没登录也能过」） */
    @Test
    @DisplayName("夹具自检 · 未登录时 SecurityUtils 抛 401，不会静默放行")
    void fixtureShouldRequireLogin() {
        SecurityContextHolder.clearContext();
        assertThrows(BusinessException.class, SecurityUtils::currentUser);
        assertEquals(ResultCode.UNAUTHORIZED.getCode(),
                assertThrows(BusinessException.class, SecurityUtils::currentUser).getCode());
    }

    @Test
    @DisplayName("夹具自检 · requireInvolved 被调用时带的是本单 ID（防止 eq/any 混用导致假绿）")
    void fixtureShouldCallInvolvementWithOrderId() {
        givenOrder(OrderStatus.COMPLETED);
        when(checklistMapper.selectOne(any())).thenReturn(null);

        service.getChecklist(ORDER_ID);

        verify(orderService).requireInvolved(eq(ORDER_ID));
    }
}
