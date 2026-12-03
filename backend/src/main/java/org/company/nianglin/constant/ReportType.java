package org.company.nianglin.constant;

import java.util.Arrays;

/**
 * 检查报告类别（V7 · 报告资料库，见 {@code docs/api/16-exam-report.md}）。
 *
 * <p>刻意只有三档：{@code LAB}(化验) / {@code IMAGING}(影像) / {@code OTHER}(其他)。</p>
 *
 * <p><b>为什么不再细分</b>：类别只服务于「列表上快速认出这是哪一类单据」这一个用途，
 * 用户填的时候不该被逼着在一长串专业分类里挑选；真要看细节，
 * 报告原件与用户填的 {@code title}（如「血常规」「胸部 CT」）已经说清楚了。
 * 分类越细，用户越容易乱填，反而降低可核对性。</p>
 *
 * <p>⚠️ 本枚举**只描述单据形态**，不描述检查结果。
 * 任何形如「异常 / 正常 / 需复查」的取值都不允许出现在这里 —— 那是解读，不是归档
 * （见接口文档 §0 合规红线）。</p>
 *
 * @author 银龄伴诊团队
 * @since V7 · 报告资料库
 */
public enum ReportType {

    /** 化验单：血常规、生化、尿常规等 */
    LAB("化验"),
    /** 影像报告：CT、MRI、B 超、X 光等 */
    IMAGING("影像"),
    /** 其他：病历首页、出院小结、处方单等 */
    OTHER("其他");

    private final String label;

    ReportType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 按枚举名反查（忽略大小写）；空值或非法值返回 {@code null} —— 类别可空，不做强校验 */
    public static ReportType of(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(t -> t.name().equalsIgnoreCase(value.trim()))
                .findFirst()
                .orElse(null);
    }

    /** 取中文标签；{@code null} / 非法值返回空串，由前端决定是否展示 */
    public static String labelOf(String value) {
        ReportType type = of(value);
        return type == null ? "" : type.label;
    }
}
