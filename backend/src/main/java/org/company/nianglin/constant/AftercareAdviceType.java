package org.company.nianglin.constant;

import lombok.Getter;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 医嘱要点类型（{@code aftercare_advice.advice_type}）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} §1.3 与 V23 的
 * {@code ck_aftercare_advice_type} 检查约束。</p>
 *
 * <h3>为什么分四类而不是只留「用药」</h3>
 *
 * <p>家属回溯时真正会问的是三个不同的问题：「吃的什么药」「要不要再去查一次」
 * 「平时注意什么」。塞进一个自由文本框，这三个问题都要靠人再读一遍才能回答；
 * 而 {@code MEDICATION} 这一类还要额外承担一个职责 —— 它是
 * 「从订单转用药计划」的<b>优先线索来源</b>（优先于服务小结），
 * 没有类型字段就挑不出该读哪几条。</p>
 *
 * <p>⚠️ 本枚举只描述「这条要点属于哪一类」，<b>不承载任何医疗判断</b>：
 * 类型由用户自己选，平台不推断、不纠正（红线-1）。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Getter
public enum AftercareAdviceType {

    /** 用药：药名 / 频次 / 时间点等医生交代的用法（用户转述） */
    MEDICATION("用药"),
    /** 复查：需要再做什么检查 */
    RECHECK("复查"),
    /** 注意事项：饮食、活动、观察要点等 */
    PRECAUTION("注意事项"),
    /** 其他：归不进上面三类 */
    OTHER("其他"),
    ;

    private final String label;

    AftercareAdviceType(String label) {
        this.label = label;
    }

    /** 按名称反查（忽略大小写），非法值返回 {@code null} */
    public static AftercareAdviceType of(String name) {
        if (name == null) {
            return null;
        }
        for (AftercareAdviceType t : values()) {
            if (t.name().equalsIgnoreCase(name)) {
                return t;
            }
        }
        return null;
    }

    /** 允许取值清单（错误提示用，与 {@code FeedbackType#allowedValues()} 同款契约） */
    public static String allowedValues() {
        return Arrays.stream(values()).map(Enum::name).collect(Collectors.joining(" / "));
    }

    /** 中文展示名；非法值原样返回，避免一条脏数据让整个清单 500 */
    public static String labelOf(String name) {
        AftercareAdviceType t = of(name);
        return t == null ? name : t.getLabel();
    }
}
