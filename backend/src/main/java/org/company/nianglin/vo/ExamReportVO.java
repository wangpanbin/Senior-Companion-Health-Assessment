package org.company.nianglin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.company.nianglin.constant.OcrStatus;
import org.company.nianglin.constant.ReportType;
import org.company.nianglin.entity.ExamReport;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 报告资料库出参（{@code docs/api/18-exam-report.md} §2.2 / §2.3）。
 *
 * <h3>两个刻意设计</h3>
 *
 * <p><b>① 不暴露原始存储 URL。</b>{@link #fileUrl} 恒为受控读取地址
 * {@code /api/exam-report/{id}/file}，而不是 {@code /uploads/yyyyMM/xxx.pdf}。
 * 原因：检查报告是个人医疗资料，静态路径不经过任何归属校验，
 * 一旦把原始 URL 交给前端，它就会出现在 DOM、浏览器历史、复制分享里，
 * 之后再也收不回来。受控端点的地址本身不含文件信息，泄露了也读不到东西。</p>
 *
 * <p><b>② 列表不给 {@code ocrText}。</b>OCR 文本动辄数千字，
 * 列表页一页 10 条就是几万字，既拖慢响应也没人会读；
 * 需要检索原文时进详情。这条是体积与用途的权衡，不是权限差异。</p>
 *
 * <h3>合规</h3>
 *
 * <p>{@link #disclaimer} 只在详情返回：列表页的免责声明由页面级
 * {@code NlComplianceBar} 常驻承担（避免每行都挂一句，反而没人看）。
 * 本 VO <b>不含</b>任何「结论 / 建议 / 异常 / 参考区间」字段 —— 见接口文档 §0。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
@Data
@Schema(description = "报告资料库出参")
public class ExamReportVO {

    /**
     * 详情页的固定免责声明。
     *
     * <p>写成常量而不是让前端硬编码：四端（家属/老人/陪诊员/管理员）都会展示这段文案，
     * 各自写一遍必然漂移；放后端还能在合规口径调整时一处生效。</p>
     */
    public static final String DISCLAIMER =
            "本资料库仅归档与展示您上传的报告原件，不提供任何解读、结论或用药建议，请以医生意见为准。";

    @Schema(description = "报告归档 ID", example = "1001")
    private Long id;

    @Schema(description = "所属老人档案 ID", example = "401")
    private Long elderId;

    @Schema(description = "报告名称", example = "血常规")
    private String title;

    @Schema(description = "报告类别：LAB / IMAGING / OTHER", example = "LAB")
    private String reportType;

    @Schema(description = "报告类别中文", example = "化验")
    private String reportTypeLabel;

    @Schema(description = "文件形态：PDF / IMAGE", example = "PDF")
    private String fileType;

    @Schema(description = "出具医院", example = "海南省人民医院")
    private String hospital;

    @Schema(description = "报告日期", example = "2026-08-20")
    private LocalDate reportDate;

    /**
     * 受控读取地址（相对路径）。
     *
     * <p>形如 {@code /api/exam-report/1001/file}，**不是** {@code /uploads/...}。
     * ⚠️ 该端点要求 Bearer 令牌，而浏览器原生 {@code <img src>} / {@code <iframe src>}
     * 带不上自定义请求头 —— 前端须用 axios 以 {@code responseType: 'blob'} 取回后
     * 转 {@code URL.createObjectURL} 再渲染，与既有 {@code /api/file/cert} 同款限制。</p>
     */
    @Schema(description = "受控读取地址（相对路径，非 /uploads 原始地址）",
            example = "/api/exam-report/1001/file")
    private String fileUrl;

    @Schema(description = "OCR 状态：NONE / PENDING / DONE / FAILED", example = "DONE")
    private String ocrStatus;

    /** OCR 原样文字；**仅详情返回**，列表恒为 null */
    @Schema(description = "OCR 原样文字（仅详情返回；不含任何解读）")
    private String ocrText;

    @Schema(description = "上传人昵称", example = "家属01")
    private String uploadByName;

    @Schema(description = "备注", example = "复查用")
    private String remark;

    @Schema(description = "归档时间", example = "2026-08-21 10:00:00")
    private LocalDateTime createTime;

    /** 免责声明；**仅详情返回**，列表恒为 null（由页面级免责条承担） */
    @Schema(description = "免责声明（仅详情返回）")
    private String disclaimer;

    /**
     * 列表用：**不带** {@code ocrText} 与 {@code disclaimer}。
     *
     * @param entity       报告实体
     * @param uploadByName 上传人昵称（由 Service 层批量查好传入，避免 N+1）
     */
    public static ExamReportVO ofList(ExamReport entity, String uploadByName) {
        return of(entity, uploadByName, false);
    }

    /**
     * 详情用：带 {@code ocrText} 与 {@code disclaimer}。
     *
     * @param entity       报告实体
     * @param uploadByName 上传人昵称
     */
    public static ExamReportVO ofDetail(ExamReport entity, String uploadByName) {
        return of(entity, uploadByName, true);
    }

    private static ExamReportVO of(ExamReport entity, String uploadByName, boolean detail) {
        ExamReportVO vo = new ExamReportVO();
        vo.setId(entity.getId());
        vo.setElderId(entity.getElderId());
        vo.setTitle(entity.getTitle());
        vo.setReportType(entity.getReportType());
        vo.setReportTypeLabel(ReportType.labelOf(entity.getReportType()));
        vo.setFileType(entity.getFileType());
        vo.setHospital(entity.getHospital());
        vo.setReportDate(entity.getReportDate());
        // 受控读取地址：不含原始存储路径，泄露了也读不到文件
        vo.setFileUrl("/api/exam-report/" + entity.getId() + "/file");
        // 历史数据里 ocr_status 可能为 null（V25 建表后手工插入的行），统一兜成 NONE
        vo.setOcrStatus(entity.getOcrStatus() == null ? OcrStatus.NONE.name() : entity.getOcrStatus());
        vo.setUploadByName(uploadByName);
        vo.setRemark(entity.getRemark());
        vo.setCreateTime(entity.getCreateTime());
        if (detail) {
            vo.setOcrText(entity.getOcrText());
            vo.setDisclaimer(DISCLAIMER);
        }
        return vo;
    }
}
