package org.company.nianglin.constant;

/**
 * 场景准备事项的类型（V8 · {@code docs/api/17-service-scenario.md}）。
 *
 * <p>两类结构完全相同（标题 + 说明 + 顺序），共表存储、由本枚举区分。</p>
 *
 * <ul>
 *   <li>{@link #PREP}：出发前要**准备**的东西（材料、证件、物品）；</li>
 *   <li>{@link #REMIND}：过程中要**注意**的事（时间节点、对接方式、离院核对）。</li>
 * </ul>
 *
 * <p><b>为什么只分两类</b>：页面就是「出门前」与「路上」两组。
 * 再细分会让分组标题比条目还多，老人反而要读更多字才找到要带的东西。</p>
 *
 * <p>⚠️ {@link #REMIND} 的内容只允许是**流程性**提示（几点出发、找谁对接），
 * 不得写成健康建议 —— 见接口文档 §0 合规红线。</p>
 *
 * @author 银龄伴诊团队
 * @since V8 · 场景包
 */
public enum ScenarioPrepKind {

    /** 出发前的准备事项 */
    PREP,
    /** 过程中的提醒项 */
    REMIND;

    /** 按枚举名反查（忽略大小写）；空值或非法值返回 {@code null} */
    public static ScenarioPrepKind of(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (ScenarioPrepKind k : values()) {
            if (k.name().equalsIgnoreCase(value.trim())) {
                return k;
            }
        }
        return null;
    }
}
