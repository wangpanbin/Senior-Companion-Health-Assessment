package org.company.nianglin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 建报告归档记录的入参（{@code POST /api/exam-report}）。
 *
 * <p>契约见 {@code docs/api/16-exam-report.md} §2.1。</p>
 *
 * <p><b>为什么不收 {@code fileType}</b>：文件形态（PDF / IMAGE）由服务端按
 * {@code sys_file.ext} 判定。前端传什么都不能作为依据 —— 否则会出现
 * 「上传时是 jpg、归档时声称 pdf」，展示层按 pdf 去渲染就会得到一张破图。</p>
 *
 * <p><b>为什么不收 {@code uploadBy}</b>：上传人取自登录态。
 * 允许前端指定上传人等于允许伪造操作留痕。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
@Data
@Schema(description = "建报告归档记录的入参")
public class ExamReportCreateDTO {

    /** 所属老人档案 ID（权限守卫主体） */
    @NotNull(message = "请选择老人")
    @Schema(description = "所属老人档案 ID", requiredMode = Schema.RequiredMode.REQUIRED, example = "401")
    private Long elderId;

    /** 已上传文件的 fileId（须先经 bizType=EXAM_REPORT 上传） */
    @NotBlank(message = "请先上传报告文件")
    @Size(max = 64, message = "fileId 不合法")
    @Schema(description = "已上传文件的 fileId（bizType=EXAM_REPORT）",
            requiredMode = Schema.RequiredMode.REQUIRED, example = "9f2c0b7e4a1d4c5e8b3a7f6d2e1c0b9a")
    private String fileId;

    /** 报告名称 */
    @NotBlank(message = "请填写报告名称")
    @Size(max = 100, message = "报告名称不超过 100 字")
    @Schema(description = "报告名称，如「血常规」", requiredMode = Schema.RequiredMode.REQUIRED, example = "血常规")
    private String title;

    /** 报告类别：LAB / IMAGING / OTHER；可空 */
    @Size(max = 32, message = "报告类别不合法")
    @Schema(description = "报告类别：LAB-化验 / IMAGING-影像 / OTHER-其他；可空", example = "LAB")
    private String reportType;

    /** 出具医院；可空 */
    @Size(max = 100, message = "医院名称不超过 100 字")
    @Schema(description = "出具医院；可空", example = "海南省人民医院")
    private String hospital;

    /** 报告日期；可空 */
    @Schema(description = "报告日期；可空（老人常记不清，不强制）", example = "2026-08-20")
    private LocalDate reportDate;

    /** 备注；可空 */
    @Size(max = 200, message = "备注不超过 200 字")
    @Schema(description = "备注；可空", example = "复查用")
    private String remark;
}
