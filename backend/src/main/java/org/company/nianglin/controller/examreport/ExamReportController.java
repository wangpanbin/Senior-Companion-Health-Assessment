package org.company.nianglin.controller.examreport;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.common.PageResult;
import org.company.nianglin.common.Result;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.dto.ExamReportCreateDTO;
import org.company.nianglin.dto.ExamReportQuery;
import org.company.nianglin.service.ExamReportService;
import org.company.nianglin.vo.ExamReportVO;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * 报告资料库接口（V7）。
 *
 * <p>契约见 {@code docs/api/16-exam-report.md} §2。</p>
 *
 * <h3>为什么类级注解放开四端、写接口再单独收紧</h3>
 *
 * <p>四端都要<b>看</b>报告：家属管理、老人自己的档案、陪诊员到院出示、管理员仲裁核对。
 * 但「能看」不等于「能建」—— 建档是家属的动作（老人账号全局只读，
 * 陪诊员只出示不归档，管理员仲裁只读）。所以类级放开四端，
 * {@code create} 用方法级注解收紧到 FAMILY，语义比"靠拦截器兜底"清楚。</p>
 *
 * <h3>为什么受控读取单独一个端点</h3>
 *
 * <p>报告原件是个人医疗资料，{@code /uploads/...} 静态路径不经过任何归属校验。
 * 所以 {@code UploadAccessGuardFilter} 会拦掉该类型的直连，
 * 前端只能经本端点取；本端点先过 {@code requireVisible}，
 * 再按落库的真实 MIME 内联流式输出（与 {@code /api/file/cert} 同一套做法）。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
@Slf4j
@RestController
@RequestMapping("/api/exam-report")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('" + RoleConstants.FAMILY + "','" + RoleConstants.ELDER + "','"
        + RoleConstants.COMPANION + "','" + RoleConstants.ADMIN + "')")
@Tag(name = "16-报告资料库", description = "既往检查报告 / 化验单的归档与出示（只归档与展示，不做解读）")
public class ExamReportController {

    private final ExamReportService examReportService;

    @Operation(summary = "建报告归档记录",
            description = "须先经 POST /api/file/upload（bizType=EXAM_REPORT）拿到 fileId。"
                    + "文件形态（PDF/IMAGE）由服务端按扩展名判定，不接受传入；"
                    + "一份文件只能归一次档。仅 FAMILY 可建（老人账号全局只读）。"
                    + "**本接口只归档，不产生任何解读结论**")
    @PreAuthorize("hasAnyRole('" + RoleConstants.FAMILY + "')")
    @PostMapping
    public Result<ExamReportVO> create(@Valid @RequestBody ExamReportCreateDTO dto) {
        return Result.success("已归档", examReportService.create(dto));
    }

    @Operation(summary = "报告列表",
            description = "按老人分页；可见范围见接口文档 §3（陪诊员为订单驱动）。"
                    + "列表**不返回** OCR 文本与免责声明 —— 前者体积大，后者由页面级免责条常驻承担")
    @GetMapping
    public Result<PageResult<ExamReportVO>> page(@Valid ExamReportQuery query) {
        return Result.success(examReportService.page(query));
    }

    @Operation(summary = "报告详情",
            description = "含 OCR 原样文字与固定免责声明；不存在与无权访问统一返回 2001/404，"
                    + "刻意不区分，避免按 ID 枚举他人报告")
    @GetMapping("/{id}")
    public Result<ExamReportVO> detail(
            @Parameter(description = "报告归档 ID", example = "1001") @PathVariable("id") Long id) {
        return Result.success(examReportService.detail(id));
    }

    @Operation(summary = "删除归档记录",
            description = "逻辑删除，**不删物理文件**（文件可能被其它记录或聊天引用）。"
                    + "仅上传人本人 / 该老人的绑定家属 / ADMIN 可删")
    @PreAuthorize("hasAnyRole('" + RoleConstants.FAMILY + "','" + RoleConstants.ADMIN + "')")
    @DeleteMapping("/{id}")
    public Result<Void> delete(
            @Parameter(description = "报告归档 ID", example = "1001") @PathVariable("id") Long id) {
        examReportService.delete(id);
        return Result.success("已删除", null);
    }

    @Operation(summary = "受控读取报告原件",
            description = "先校验可见性再流式返回；响应为内联展示（Content-Disposition: inline）。"
                    + "前端须用 axios 以 blob 方式取回再转 objectURL —— "
                    + "`<img src>` / `<iframe src>` 带不上 Bearer 令牌，与 /api/file/cert 同款限制")
    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> file(
            @Parameter(description = "报告归档 ID", example = "1001") @PathVariable("id") Long id) {
        ExamReportService.ReportContent content = examReportService.openFile(id);
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(content.originName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(resolveMediaType(content.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                // 与 /api/file/cert 一致：禁止浏览器嗅探 MIME，避免把内容当成别的类型执行
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(content.path()));
    }

    /** 按落库的真实 MIME 构造响应类型，非法值兜底为二进制流 */
    private static MediaType resolveMediaType(String contentType) {
        try {
            return MediaType.parseMediaType(contentType);
        } catch (Exception e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
