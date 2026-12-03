package org.company.nianglin.constant;

import lombok.Getter;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 复诊条目状态（{@code aftercare_followup.status}）。
 *
 * <p>对应 {@code docs/api/16-aftercare.md} §1.4 与 V23 的
 * {@code ck_aftercare_followup_status} 检查约束。</p>
 *
 * <h3>状态机只有一条边</h3>
 *
 * <pre>
 *   待复诊(PENDING) ──► 已复诊(DONE)
 *                  └──► 已取消(CANCELLED)
 * </pre>
 *
 * <p>{@link #DONE} 与 {@link #CANCELLED} 是<b>终态</b>：既不能改内容，
 * 也不能改回 {@link #PENDING}。理由是「已复诊」本身就是一个闭环事实 ——
 * 如果它随时可以被推翻，家属回溯时就永远答不出「到底去没去」。</p>
 *
 * <p>⚠️ <b>提醒不改状态</b>（ADR-0027 §六）：定时任务只读 {@code PENDING}
 * 的行并发站内信，<b>不</b>推进状态 ——「发了提醒」与「复诊做了」是两件事。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Getter
public enum AftercareFollowupStatus {

    /** 待复诊：提醒扫描只处理这一档 */
    PENDING("待复诊"),
    /** 已复诊（终态） */
    DONE("已复诊"),
    /** 已取消（终态） */
    CANCELLED("已取消"),
    ;

    private final String label;

    AftercareFollowupStatus(String label) {
        this.label = label;
    }

    /** 是否终态（不可再改内容、不可改回 {@link #PENDING}） */
    public boolean isTerminal() {
        return this == DONE || this == CANCELLED;
    }

    /** 按名称反查（忽略大小写），非法值返回 {@code null} */
    public static AftercareFollowupStatus of(String name) {
        if (name == null) {
            return null;
        }
        for (AftercareFollowupStatus s : values()) {
            if (s.name().equalsIgnoreCase(name)) {
                return s;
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
        AftercareFollowupStatus s = of(name);
        return s == null ? name : s.getLabel();
    }
}
