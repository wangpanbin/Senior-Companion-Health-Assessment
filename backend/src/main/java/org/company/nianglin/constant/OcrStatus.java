package org.company.nianglin.constant;

/**
 * 报告 OCR 归档状态（V7 · 报告资料库）。
 *
 * <p><b>为什么要区分 {@link #NONE} 与 {@link #FAILED}</b>：
 * 两者在前端表现不同 —— {@code NONE} 是「还没做，也未必需要做」，
 * 不该给用户任何提示；{@code FAILED} 是「做过但没成」，
 * 可以在详情里给一句中性的「该报告暂未生成可检索文字」。
 * 若合并成一个值，要么到处提示一件不存在的事，要么把真实失败藏起来。</p>
 *
 * <p><b>OCR 是检索增强，不是功能前置</b>：任何状态下报告原件都能正常展示与出示。
 * 这条是刻意的降级设计 —— OCR 服务不可用时功能不残废。</p>
 *
 * <p>⚠️ {@code ocr_text} 只存原样文字。本枚举不出现「识别出异常」之类取值。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
public enum OcrStatus {

    /** 未做 OCR（默认）。不提示用户 */
    NONE,
    /** 已排队，等待处理 */
    PENDING,
    /** 已完成，{@code ocr_text} 可用 */
    DONE,
    /** 处理失败。前端给中性提示，不报错 */
    FAILED;

    /** 是否为终态（DONE / FAILED）。终态不再重复入队 */
    public boolean isTerminal() {
        return this == DONE || this == FAILED;
    }
}
