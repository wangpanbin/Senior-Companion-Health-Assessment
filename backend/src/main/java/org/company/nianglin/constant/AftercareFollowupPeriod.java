package org.company.nianglin.constant;

import lombok.Getter;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 复诊时段（{@code aftercare_followup.period}）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} §1.4 与 V23 的
 * {@code ck_aftercare_followup_period} 检查约束。</p>
 *
 * <p>只影响<b>展示</b>与提醒文案里的「上午 / 下午」措辞，
 * 不参与任何时间窗口判定 —— 当天档提醒的发送窗口是全局配置
 * （{@code nianglin.aftercare.day-of-window-start/-end}），与本字段无关。</p>
 *
 * <p>列可空：用户没填就不填，{@code labelOf(null)} 返回 {@code null}，
 * 前端按「未填」渲染。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Getter
public enum AftercareFollowupPeriod {

    /** 上午 */
    AM("上午"),
    /** 下午 */
    PM("下午"),
    /** 不限：没约具体时段 */
    ANY("不限"),
    ;

    private final String label;

    AftercareFollowupPeriod(String label) {
        this.label = label;
    }

    /** 按名称反查（忽略大小写），非法值返回 {@code null} */
    public static AftercareFollowupPeriod of(String name) {
        if (name == null) {
            return null;
        }
        for (AftercareFollowupPeriod p : values()) {
            if (p.name().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }

    /** 允许取值清单（错误提示用） */
    public static String allowedValues() {
        return Arrays.stream(values()).map(Enum::name).collect(Collectors.joining(" / "));
    }

    /** 中文展示名；非法值原样返回 */
    public static String labelOf(String name) {
        AftercareFollowupPeriod p = of(name);
        return p == null ? name : p.getLabel();
    }
}
