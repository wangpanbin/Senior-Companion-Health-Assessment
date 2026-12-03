package org.company.nianglin.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.company.nianglin.common.BaseEntity;

import java.time.LocalDate;

/**
 * ExamReport —— 对应表 {@code exam_report}（Flyway {@code V23}）。
 *
 * <p>报告资料库：既往检查报告 / 化验单的集中归档（V7）。
 * 契约见 {@code docs/api/16-exam-report.md}。</p>
 *
 * <p><b>合规红线</b>：本实体刻意**没有任何「结论 / 建议 / 异常判定」字段**。
 * {@code ocrText} 只存 OCR 原样文字，不得据此生成判断 ——
 * 「不给自己留解读的口子」是设计约束，不是遗漏。</p>
 *
 * <p>主键与审计字段（id / createTime / updateTime / deleted）继承自 {@link BaseEntity}。</p>
 *
 * <p>⚠️ 本类为持久化实体，禁止直接作为接口返回值；对外统一转
 * {@link org.company.nianglin.vo.ExamReportVO}。理由：{@code fileId} 属内部句柄，
 * 对外只应给受控读取地址，不应把原始句柄散出去。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("exam_report")
public class ExamReport extends BaseEntity {

    /** 所属老人档案 ID（权限守卫主体） */
    @Schema(description = "所属老人档案 ID")
    private Long elderId;

    /** 指向 {@code sys_file.file_id}；一份文件只归一次档 */
    @Schema(description = "指向 sys_file.file_id，全局唯一")
    private String fileId;

    /** 文件形态：PDF / IMAGE（服务端按扩展名判定，不接受前端传入） */
    @Schema(description = "文件形态：PDF / IMAGE")
    private String fileType;

    /** 报告名称，如「血常规」「胸部 CT」 */
    @Schema(description = "报告名称，如「血常规」「胸部 CT」")
    private String title;

    /** 报告类别：LAB / IMAGING / OTHER；可空 */
    @Schema(description = "报告类别：LAB / IMAGING / OTHER；可空")
    private String reportType;

    /** 出具医院；可空 */
    @Schema(description = "出具医院；可空")
    private String hospital;

    /** 报告日期；可空（老人常记不清，不强制） */
    @Schema(description = "报告日期；可空")
    private LocalDate reportDate;

    /** OCR 原样文字（不含任何解读） */
    @Schema(description = "OCR 原样文字，仅供检索与出示")
    private String ocrText;

    /** OCR 状态：NONE / PENDING / DONE / FAILED，默认 NONE */
    @Schema(description = "OCR 状态：NONE / PENDING / DONE / FAILED")
    private String ocrStatus;

    /** 上传人用户 ID */
    @Schema(description = "上传人用户 ID")
    private Long uploadBy;

    /** 备注；可空 */
    @Schema(description = "备注；可空")
    private String remark;
}
