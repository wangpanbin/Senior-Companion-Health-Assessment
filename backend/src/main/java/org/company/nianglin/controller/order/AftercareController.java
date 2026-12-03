package org.company.nianglin.controller.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.common.Result;
import org.company.nianglin.dto.AftercareAdviceDTO;
import org.company.nianglin.dto.AftercareChecklistUpdateDTO;
import org.company.nianglin.dto.AftercareFollowupDTO;
import org.company.nianglin.dto.AftercareFollowupStatusDTO;
import org.company.nianglin.dto.AftercareReportDTO;
import org.company.nianglin.service.AftercareService;
import org.company.nianglin.service.FileStorageService;
import org.company.nianglin.vo.AftercareAdviceVO;
import org.company.nianglin.vo.AftercareAttachmentVO;
import org.company.nianglin.vo.AftercareChecklistVO;
import org.company.nianglin.vo.AftercareFollowupVO;
import org.company.nianglin.vo.AftercareReportVO;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * 诊后清单接口（检查报告 / 医嘱要点 / 复诊时间）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md}。</p>
 *
 * <h3>角色门槛为什么这样切</h3>
 * <ul>
 *   <li>读接口放 {@code FAMILY / COMPANION / ELDER}，<b>不含 ADMIN</b> ——
 *       清单含检查报告原件与医嘱转述，属医疗信息，管理员一律 403（读也 403）。</li>
 *   <li>写接口只放 {@code FAMILY / COMPANION}；ELDER 的写请求由
 *       {@code ElderReadOnlyInterceptor} 全局兜底（403），本模块不开豁免。</li>
 *   <li>归属与订单状态门禁在 Service 里，注解只管角色 ——
 *       「角色对但不是这一单的人」必须由归属校验拦，注解表达不了。</li>
 * </ul>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Slf4j
@RestController
@RequestMapping("/api/aftercare")
@RequiredArgsConstructor
@Tag(name = "16-诊后清单", description = "检查报告 / 医嘱要点 / 复诊时间的结构化留存与复诊提醒（ADR-0027）")
public class AftercareController {

    private final AftercareService aftercareService;

    /* ------------------------------ 容器 ------------------------------ */

    @Operation(summary = "读取诊后清单",
            description = "返回清单容器与三类条目；清单尚未创建时 data 为 null。ADMIN 403。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION','ELDER')")
    @GetMapping("/order/{orderId}")
    public Result<AftercareChecklistVO> getChecklist(@PathVariable Long orderId) {
        return Result.success(aftercareService.getChecklist(orderId));
    }

    @Operation(summary = "创建诊后清单（幂等）",
            description = "已存在则返回现有清单，不产生第二行。订单须为 IN_SERVICE / COMPLETED / REVIEWED / CANCELLED。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PostMapping("/order/{orderId}")
    public Result<AftercareChecklistVO> createChecklist(@PathVariable Long orderId) {
        return Result.success(aftercareService.createChecklist(orderId));
    }

    @Operation(summary = "更新诊后清单备注", description = "remark 可为空表示清空；只过敏感词。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PutMapping("/order/{orderId}")
    public Result<AftercareChecklistVO> updateRemark(@PathVariable Long orderId,
                                                    @Valid @RequestBody AftercareChecklistUpdateDTO dto) {
        return Result.success(aftercareService.updateRemark(orderId, dto));
    }

    /* ---------------------------- 检查报告 ---------------------------- */

    @Operation(summary = "新增检查报告条目", description = "附件不在本接口上传，走专属端点。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PostMapping("/order/{orderId}/report")
    public Result<AftercareReportVO> createReport(@PathVariable Long orderId,
                                                 @Valid @RequestBody AftercareReportDTO dto) {
        return Result.success(aftercareService.createReport(orderId, dto));
    }

    @Operation(summary = "编辑检查报告条目", description = "不改动附件列。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PutMapping("/report/{id}")
    public Result<AftercareReportVO> updateReport(@PathVariable Long id,
                                                 @Valid @RequestBody AftercareReportDTO dto) {
        return Result.success(aftercareService.updateReport(id, dto));
    }

    @Operation(summary = "删除检查报告条目", description = "软删除。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @DeleteMapping("/report/{id}")
    public Result<Void> deleteReport(@PathVariable Long id) {
        aftercareService.deleteReport(id);
        return Result.success();
    }

    /* ---------------------------- 检查报告附件 ---------------------------- */

    @Operation(summary = "上传检查报告附件",
            description = "multipart/form-data，字段名 file。单文件 ≤10MB，jpg/png/webp/pdf（按文件头判定，不信任 Content-Type）；"
                    + "每条报告最多 3 个；超出回 13007。专属端点，不走通用上传。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PostMapping(value = "/report/{id}/attachment", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<AftercareAttachmentVO> uploadAttachment(@PathVariable Long id,
                                                         @RequestParam("file") MultipartFile file) {
        return Result.success(aftercareService.uploadAttachment(id, file));
    }

    @Operation(summary = "读取检查报告附件（受控）",
            description = "/uploads/** 直连已被守卫拦掉，这是唯一读取路径；服务端转发字节流（OSS 模式也不 302），"
                    + "因此不会产生可外泄的直链。ADMIN 403。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION','ELDER')")
    @GetMapping("/report/{id}/attachment/{fileId}")
    public ResponseEntity<Resource> downloadAttachment(@PathVariable Long id, @PathVariable String fileId) {
        FileStorageService.GuardedContent content = aftercareService.openAttachment(id, fileId);
        // 存储后端可能是 OSS，拿不到磁盘 Path —— 统一走 InputStreamResource（照 FileController#downloadCert）
        Resource resource = new InputStreamResource(content.stream(), content.originName());
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(content.originName(), StandardCharsets.UTF_8)
                .build();
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(resolveMediaType(content.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff");
        if (content.length() > 0) {
            // 长度未知时不下发 Content-Length：谎报 0 会让浏览器截断响应
            builder.contentLength(content.length());
        }
        return builder.body(resource);
    }

    /** 按落库的真实 MIME 构造响应类型，非法值兜底为二进制流 */
    private static MediaType resolveMediaType(String contentType) {
        try {
            return MediaType.parseMediaType(contentType);
        } catch (InvalidMediaTypeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    /* ---------------------------- 医嘱要点 ---------------------------- */

    @Operation(summary = "新增医嘱要点条目",
            description = "入参只过敏感词、不过医疗建议词表：医嘱转述是用户数据（ADR-0027 §四）。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PostMapping("/order/{orderId}/advice")
    public Result<AftercareAdviceVO> createAdvice(@PathVariable Long orderId,
                                                 @Valid @RequestBody AftercareAdviceDTO dto) {
        return Result.success(aftercareService.createAdvice(orderId, dto));
    }

    @Operation(summary = "编辑医嘱要点条目")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PutMapping("/advice/{id}")
    public Result<AftercareAdviceVO> updateAdvice(@PathVariable Long id,
                                                 @Valid @RequestBody AftercareAdviceDTO dto) {
        return Result.success(aftercareService.updateAdvice(id, dto));
    }

    @Operation(summary = "删除医嘱要点条目", description = "软删除。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @DeleteMapping("/advice/{id}")
    public Result<Void> deleteAdvice(@PathVariable Long id) {
        aftercareService.deleteAdvice(id);
        return Result.success();
    }

    /* ------------------------------ 复诊 ------------------------------ */

    @Operation(summary = "新增复诊条目", description = "复诊日期不得早于今天（13005）。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PostMapping("/order/{orderId}/followup")
    public Result<AftercareFollowupVO> createFollowup(@PathVariable Long orderId,
                                                     @Valid @RequestBody AftercareFollowupDTO dto) {
        return Result.success(aftercareService.createFollowup(orderId, dto));
    }

    @Operation(summary = "编辑复诊条目", description = "终态条目不可改（13006）。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PutMapping("/followup/{id}")
    public Result<AftercareFollowupVO> updateFollowup(@PathVariable Long id,
                                                     @Valid @RequestBody AftercareFollowupDTO dto) {
        return Result.success(aftercareService.updateFollowup(id, dto));
    }

    @Operation(summary = "删除复诊条目", description = "软删除；终态条目同样可删。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @DeleteMapping("/followup/{id}")
    public Result<Void> deleteFollowup(@PathVariable Long id) {
        aftercareService.deleteFollowup(id);
        return Result.success();
    }

    @Operation(summary = "标记复诊状态",
            description = "只接受 DONE / CANCELLED；终态条目与改回 PENDING 一律 13006。")
    @PreAuthorize("hasAnyRole('FAMILY','COMPANION')")
    @PutMapping("/followup/{id}/status")
    public Result<AftercareFollowupVO> updateFollowupStatus(@PathVariable Long id,
                                                           @Valid @RequestBody AftercareFollowupStatusDTO dto) {
        return Result.success(aftercareService.updateFollowupStatus(id, dto));
    }
}
