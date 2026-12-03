package org.company.nianglin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.company.nianglin.common.ResultCode;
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
import org.company.nianglin.service.impl.ExamReportServiceImpl;
import org.company.nianglin.support.MybatisLambdaCache;
import org.company.nianglin.vo.ExamReportVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 报告资料库业务单测（V7 · docs/api/18-exam-report.md）。
 *
 * <p>本模块的风险集中在**可见性**上，所以这份测试的重心不是 happy path，
 * 而是把四类角色的边界一条条钉死：</p>
 *
 * <ul>
 *   <li>家属：走绑定关系（既有 {@code requireAccessible}），无权时 2001；</li>
 *   <li>老人：同样走绑定关系（本人身份由既有守卫判定）；</li>
 *   <li>陪诊员：<b>订单驱动</b> —— 无进行中订单必须 2001，
 *       有 {@code ACCEPTED} / {@code IN_SERVICE} 订单才放行，订单结束即失效；</li>
 *   <li>管理员：只读全量，不受订单约束。</li>
 * </ul>
 *
 * <p>另外钉住两条容易回退的性质：{@code fileType} 由服务端按扩展名判定
 * （前端传什么都不算数）、以及 VO 的 {@code fileUrl} 恒为受控端点而不是
 * {@code /uploads} 原始地址。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("报告资料库 · 可见性与归档规则")
class ExamReportServiceTest {

    private static final Long ELDER_ID = 401L;
    private static final Long ME = 101L;
    private static final Long REPORT_ID = 1001L;

    @Mock
    private ExamReportMapper examReportMapper;
    @Mock
    private SysFileMapper sysFileMapper;
    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private CompanionOrderMapper companionOrderMapper;
    @Mock
    private ElderService elderService;

    private ExamReportServiceImpl service;
    private MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setUp() {
        MybatisLambdaCache.warmUp();
        service = new ExamReportServiceImpl(
                examReportMapper, sysFileMapper, sysUserMapper, companionOrderMapper, elderService);
        security = mockStatic(SecurityUtils.class);
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    // ================================================================ 建归档

    @Test
    @DisplayName("建归档：老人无权访问时 2001，且不落库")
    void create_whenElderNotAccessible_throws2001() {
        asFAMILY(ME);
        given(elderService.requireAccessible(ELDER_ID))
                .willThrow(new BusinessException(ResultCode.ELDER_NOT_FOUND));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("f1", "pdf")));

        assertEquals(ResultCode.ELDER_NOT_FOUND.getCode(), e.getCode());
        verify(examReportMapper, never()).insert(any(ExamReport.class));
    }

    @Test
    @DisplayName("建归档：fileId 不存在 → 400")
    void create_whenFileMissing_throws400() {
        asFAMILY(ME);
        given(sysFileMapper.selectOne(any())).willReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("nope", "pdf")));

        assertEquals(ResultCode.PARAM_ERROR.getCode(), e.getCode());
        verify(examReportMapper, never()).insert(any(ExamReport.class));
    }

    @Test
    @DisplayName("建归档：文件 bizType 不是 EXAM_REPORT → 400（不许拿别人的聊天图当报告）")
    void create_whenBizTypeMismatch_throws400() {
        asFAMILY(ME);
        given(sysFileMapper.selectOne(any())).willReturn(file("f1", "jpg", "CHAT", ME));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("f1", "jpg")));

        assertEquals(ResultCode.PARAM_ERROR.getCode(), e.getCode());
        verify(examReportMapper, never()).insert(any(ExamReport.class));
    }

    @Test
    @DisplayName("建归档：文件不属于当前用户 → 400")
    void create_whenFileOwnedByOthers_throws400() {
        asFAMILY(ME);
        given(sysFileMapper.selectOne(any())).willReturn(file("f1", "pdf", "EXAM_REPORT", 999L));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("f1", "pdf")));

        assertEquals(ResultCode.PARAM_ERROR.getCode(), e.getCode());
        verify(examReportMapper, never()).insert(any(ExamReport.class));
    }

    @Test
    @DisplayName("建归档：扩展名不在 pdf/jpg/png 内 → 400")
    void create_whenExtUnsupported_throws400() {
        asFAMILY(ME);
        given(sysFileMapper.selectOne(any())).willReturn(file("f1", "webp", "EXAM_REPORT", ME));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("f1", "webp")));

        assertEquals(ResultCode.PARAM_ERROR.getCode(), e.getCode());
        verify(examReportMapper, never()).insert(any(ExamReport.class));
    }

    @Test
    @DisplayName("建归档：同一文件重复归档 → 400")
    void create_whenDuplicate_throws400() {
        asFAMILY(ME);
        given(sysFileMapper.selectOne(any())).willReturn(file("f1", "pdf", "EXAM_REPORT", ME));
        given(examReportMapper.selectCount(any())).willReturn(1L);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.create(dto("f1", "pdf")));

        assertEquals(ResultCode.PARAM_ERROR.getCode(), e.getCode());
        verify(examReportMapper, never()).insert(any(ExamReport.class));
    }

    @Test
    @DisplayName("建归档成功：fileType 由服务端按扩展名判定，OCR 默认 NONE")
    void create_ok_derivesFileTypeAndOcrStatus() {
        asFAMILY(ME);
        given(sysFileMapper.selectOne(any())).willReturn(file("f1", "PDF", "EXAM_REPORT", ME));
        given(examReportMapper.selectCount(any())).willReturn(0L);
        given(examReportMapper.insert(any(ExamReport.class))).willAnswer(inv -> {
            ExamReport e = inv.getArgument(0);
            e.setId(REPORT_ID);
            return 1;
        });
        given(sysUserMapper.selectById(ME)).willReturn(user(ME, "家属01"));

        ExamReportVO vo = service.create(dto("f1", "PDF"));

        assertEquals("PDF", vo.getFileType(), "扩展名大写也要能判定");
        assertEquals("NONE", vo.getOcrStatus(), "OCR 默认不做，功能不依赖它");
        assertEquals("化验", vo.getReportTypeLabel());
        assertNotNull(vo.getDisclaimer(), "详情必须带免责声明");
        // 受控读取地址，绝不能是 /uploads 原始路径
        assertEquals("/api/exam-report/" + REPORT_ID + "/file", vo.getFileUrl());
        assertTrue(vo.getFileUrl().startsWith("/api/exam-report/"));
    }

    // ================================================================ 详情可见性

    @Test
    @DisplayName("详情：管理员可读全量")
    void detail_adminAllowed() {
        asADMIN(1L);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(report());
        given(sysUserMapper.selectById(ME)).willReturn(user(ME, "家属01"));

        ExamReportVO vo = service.detail(REPORT_ID);

        assertEquals("血常规", vo.getTitle());
        // 管理员不查绑定关系，也不查订单
        verify(elderService, never()).requireAccessible(any());
        verify(companionOrderMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("详情：陪诊员没有进行中订单 → 2001（不暴露「存在但无权」）")
    void detail_companionWithoutOrder_throws2001() {
        asCOMPANION(301L);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(report());
        given(companionOrderMapper.selectCount(any())).willReturn(0L);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.detail(REPORT_ID));

        assertEquals(ResultCode.ELDER_NOT_FOUND.getCode(), e.getCode());
    }

    @Test
    @DisplayName("详情：陪诊员有进行中订单 → 放行")
    void detail_companionWithActiveOrder_ok() {
        asCOMPANION(301L);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(report());
        given(companionOrderMapper.selectCount(any())).willReturn(1L);
        given(sysUserMapper.selectById(ME)).willReturn(user(ME, "家属01"));

        ExamReportVO vo = service.detail(REPORT_ID);

        assertEquals(REPORT_ID, vo.getId());
        // 陪诊员不走绑定关系，走订单 —— 两条路径不能混
        verify(elderService, never()).requireAccessible(any());
    }

    @Test
    @DisplayName("详情：家属走绑定关系，无权时 2001")
    void detail_familyWithoutRelation_throws2001() {
        asFAMILY(ME);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(report());
        given(elderService.requireAccessible(ELDER_ID))
                .willThrow(new BusinessException(ResultCode.ELDER_NOT_FOUND));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.detail(REPORT_ID));

        assertEquals(ResultCode.ELDER_NOT_FOUND.getCode(), e.getCode());
    }

    @Test
    @DisplayName("详情：不存在 → 404")
    void detail_notFound_throws404() {
        asADMIN(1L);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.detail(REPORT_ID));

        assertEquals(ResultCode.NOT_FOUND.getCode(), e.getCode());
    }

    // ================================================================ 列表

    @Test
    @DisplayName("列表：家属无权 → 2001，且不查数据库")
    void page_withoutAccess_throws2001() {
        asFAMILY(ME);
        given(elderService.requireAccessible(ELDER_ID))
                .willThrow(new BusinessException(ResultCode.ELDER_NOT_FOUND));

        ExamReportQuery q = new ExamReportQuery();
        q.setElderId(ELDER_ID);

        assertThrows(BusinessException.class, () -> service.page(q));
        verify(examReportMapper, never()).selectPage(any(), any());
    }

    @Test
    @DisplayName("列表：陪诊员无进行中订单 → 2001，且不查数据库")
    void page_byCompanion_withoutOrder_throws2001() {
        asCOMPANION(301L);
        given(companionOrderMapper.selectCount(any())).willReturn(0L);

        ExamReportQuery q = new ExamReportQuery();
        q.setElderId(ELDER_ID);

        assertThrows(BusinessException.class, () -> service.page(q));
        verify(examReportMapper, never()).selectPage(any(), any());
    }

    @Test
    @DisplayName("列表：陪诊员有进行中订单 → 可读（订单驱动，不再被 requireAccessible 挡住）")
    @SuppressWarnings("unchecked")
    void page_byCompanion_withOrder_ok() {
        asCOMPANION(301L);
        given(companionOrderMapper.selectCount(any())).willReturn(1L);
        given(examReportMapper.selectPage(any(), any(LambdaQueryWrapper.class)))
                .willAnswer(inv -> {
                    IPage<ExamReport> p = inv.getArgument(0);
                    p.setRecords(List.of(report()));
                    p.setTotal(1);
                    return p;
                });
        given(sysUserMapper.selectBatchIds(any())).willReturn(List.of(user(ME, "家属01")));

        ExamReportQuery q = new ExamReportQuery();
        q.setElderId(ELDER_ID);

        assertEquals(1, service.page(q).getRecords().size());
    }

    @Test
    @DisplayName("列表：不返回 ocrText 与 disclaimer（体积与用途分离）")
    @SuppressWarnings("unchecked")
    void page_listOmitsOcrTextAndDisclaimer() {
        asFAMILY(ME);
        given(examReportMapper.selectPage(any(), any(LambdaQueryWrapper.class)))
                .willAnswer(inv -> {
                    IPage<ExamReport> p = inv.getArgument(0);
                    ExamReport e = report();
                    e.setOcrText("很长很长的 OCR 原文");
                    p.setRecords(List.of(e));
                    p.setTotal(1);
                    return p;
                });
        given(sysUserMapper.selectBatchIds(any())).willReturn(List.of(user(ME, "家属01")));

        ExamReportQuery q = new ExamReportQuery();
        q.setElderId(ELDER_ID);

        ExamReportVO vo = service.page(q).getRecords().get(0);

        assertNull(vo.getOcrText(), "列表不该带 OCR 正文");
        assertNull(vo.getDisclaimer(), "列表的免责声明由页面级合规条承担");
        assertEquals("家属01", vo.getUploadByName(), "上传人昵称要批量查好，避免 N+1");
    }

    // ================================================================ 删除

    @Test
    @DisplayName("删除：陪诊员（非上传人）→ 403")
    void delete_byCompanion_forbidden() {
        asCOMPANION(301L);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(report());

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.delete(REPORT_ID));

        assertEquals(ResultCode.FORBIDDEN.getCode(), e.getCode());
        verify(examReportMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("删除：上传人本人可删（逻辑删除）")
    void delete_byUploader_ok() {
        asFAMILY(ME);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(report());

        service.delete(REPORT_ID);

        verify(examReportMapper).deleteById(REPORT_ID);
    }

    // ================================================================ 受控读取

    @Test
    @DisplayName("受控读取：无权时 2001，且不碰 sys_file")
    void openFile_whenNotVisible_throws2001() {
        asCOMPANION(301L);
        given(examReportMapper.selectById(REPORT_ID)).willReturn(report());
        given(companionOrderMapper.selectCount(any())).willReturn(0L);

        assertThrows(BusinessException.class, () -> service.openFile(REPORT_ID));
        verify(sysFileMapper, never()).selectOne(any());
    }

    // ================================================================ 工具

    private void asFAMILY(Long userId) {
        security.when(SecurityUtils::currentRole).thenReturn("FAMILY");
        security.when(SecurityUtils::currentUserId).thenReturn(userId);
    }

    private void asCOMPANION(Long userId) {
        security.when(SecurityUtils::currentRole).thenReturn("COMPANION");
        security.when(SecurityUtils::currentUserId).thenReturn(userId);
    }

    private void asADMIN(Long userId) {
        security.when(SecurityUtils::currentRole).thenReturn("ADMIN");
        security.when(SecurityUtils::currentUserId).thenReturn(userId);
    }

    private ExamReportCreateDTO dto(String fileId, String ext) {
        ExamReportCreateDTO dto = new ExamReportCreateDTO();
        dto.setElderId(ELDER_ID);
        dto.setFileId(fileId);
        dto.setTitle("血常规");
        dto.setReportType("LAB");
        dto.setHospital("海南省人民医院");
        return dto;
    }

    private SysFile file(String fileId, String ext, String bizType, Long uploaderId) {
        SysFile f = new SysFile();
        f.setFileId(fileId);
        f.setExt(ext);
        f.setBizType(bizType);
        f.setUploaderId(uploaderId);
        f.setContentType("application/pdf");
        f.setOriginName("report." + ext);
        f.setStoredName("stored." + ext);
        return f;
    }

    private SysUser user(Long id, String nickname) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setNickname(nickname);
        return u;
    }

    private ExamReport report() {
        ExamReport e = new ExamReport();
        e.setId(REPORT_ID);
        e.setElderId(ELDER_ID);
        e.setFileId("f1");
        e.setFileType("PDF");
        e.setTitle("血常规");
        e.setReportType("LAB");
        e.setOcrStatus("NONE");
        e.setUploadBy(ME);
        return e;
    }
}
