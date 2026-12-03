package org.company.nianglin.constant;

/**
 * 站内信关联的业务类型（{@code internal_message.biz_type}）。
 *
 * <p>与 {@link MessageType} 的区别：{@code type} 描述「这条消息长什么样」（决定标题模板），
 * {@code bizType} 描述「它属于哪个业务域」（决定点击后跳到哪个模块）。
 * 消息类型只落在少数几个业务域上 —— 订单类消息最多。</p>
 *
 * @author 银龄伴诊团队
 * @since M8
 */
public final class MessageBizType {

    private MessageBizType() {
    }

    /** 订单：下单 / 接单 / 进度 / 完成 / 取消 */
    public static final String ORDER = "ORDER";

    /** 资质审核 */
    public static final String AUDIT = "AUDIT";

    /** 用药提醒 */
    public static final String MEDICATION = "MEDICATION";

    /** 投诉处理 */
    public static final String COMPLAINT = "COMPLAINT";

    /**
     * 产品反馈（V6）。
     *
     * <p>与 {@link #COMPLAINT} 分开：点击「反馈处理结果」应回客户端反馈页
     * {@code /feedback}，而投诉通知回的是投诉详情。两类消息混在一个 bizType 里，
     * 就得靠占位符猜跳转目标。</p>
     */
    public static final String FEEDBACK = "FEEDBACK";

    /**
     * 诊后清单（ADR-0027）。复诊提醒落在这个域：家属侧跳订单详情（诊后清单区块就在那里），
     * 老人侧跳老人端健康页。与 {@link #FEEDBACK} 分开的理由同一套 —— 跳转目标不同。
     */
    public static final String AFTERCARE = "AFTERCARE";

    /** 系统公告 */
    public static final String SYSTEM = "SYSTEM";
}
