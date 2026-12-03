package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 检查报告附件（{@code aftercare_report.attachments} 的元素）。
 *
 * <p><b>{@code url} 仅作标识，不可直连</b>：{@code AFTERCARE_REPORT} 已被
 * {@code UploadAccessGuardFilter} 拦在 {@code /uploads/**} 之外，
 * 前端必须走 {@code GET /api/aftercare/report/{id}/attachment/{fileId}}
 * 取字节流（服务端转发，不产生可外泄的直链）。</p>
 *
 * <p>{@code size} 只在上传响应里下发；读路径从 JSON 列反序列化时为空，
 * 由 {@code default-property-inclusion: non_null} 自动省略。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Data
@Schema(description = "检查报告附件")
public class AftercareAttachmentVO {

    @Schema(description = "文件 ID（sys_file 主键的字符串形态）", example = "f_8001")
    private String fileId;

    @Schema(description = "存储路径，仅作标识，不可直连", example = "/uploads/202612/abc.pdf")
    private String url;

    @Schema(description = "字节数（仅上传响应下发）", example = "204800")
    private Long size;
}
