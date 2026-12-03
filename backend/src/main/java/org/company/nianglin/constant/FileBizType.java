package org.company.nianglin.constant;

import java.util.Arrays;

/**
 * 文件上传业务类型（通用上传端点的白名单）。
 *
 * <p>{@code sys_file.biz_type} 列注释定义了 7 个取值：
 * {@code COMPANION_CERT}(资质证件) / {@code CHECKIN}(打卡照片) /
 * {@code COMPLAINT}(投诉证据) / {@code AVATAR}(头像) / {@code REVIEW}(评价图片) /
 * {@code CHAT}(订单聊天媒体，M13 · ADR-0011) / {@code FEEDBACK}(产品反馈截图，V6)。</p>
 *
 * <p><b>本通用端点只放行其中 5 个</b>（{@code COMPANION_CERT} / {@code COMPLAINT} /
 * {@code AVATAR} / {@code CHAT} / {@code FEEDBACK}），刻意<b>不放行</b> {@code CHECKIN}
 * 与 {@code REVIEW}：</p>
 * <ul>
 *   <li>{@code CHECKIN}：打卡照片有专属入口
 *       {@code POST /api/execution/{orderId}/photo}，那里会校验「须为本单陪诊员」，
 *       否则返回 4003。若通用端点也收 CHECKIN，任何人都能往任意订单塞打卡照片，
 *       直接绕过归属校验。</li>
 *   <li>{@code REVIEW}：一期评价无图片字段，放开等于凭空造出一条无法关联的业务数据。</li>
 * </ul>
 *
 * <p>资质证件、投诉证据、头像、产品反馈截图四类没有归属校验需求，由调用方持有返回的 {@code url}
 * 自行关联到具体业务（如 {@code certificates[].url}、{@code complaint.evidence[]}、
 * {@code feedback.images[]}），因此统一走本通用端点即可。</p>
 *
 * <p>⚠️ {@code CHAT} 是唯一有<b>角色限制</b>的类型：仅 FAMILY / COMPANION 可传
 * （50MB / 允许 mp4，是聊天媒体消息的专用通道）；ADMIN 被控制器显式拒绝 ——
 * 管理员仲裁只读，不因通用端点破防（ADR-0011 决策 D4）。其附件与发送人的绑定
 * 由 {@code ChatService} 校验 {@code uploader_id}（回 7006）。</p>
 *
 * @author 银龄伴诊团队
 * @since M5
 */
public enum FileBizType {

    /** 陪诊员资质证件 */
    COMPANION_CERT("资质证件"),
    /** 投诉证据 */
    COMPLAINT("投诉证据"),
    /** 用户头像 */
    AVATAR("头像"),
    /** 订单聊天媒体（M13，仅 FAMILY/COMPANION，单文件 ≤50MB，允许 mp4） */
    CHAT("订单聊天媒体"),
    /**
     * 产品反馈截图（V6）。
     *
     * <p>与 {@link #COMPLAINT} 分开成独立取值，而不是复用投诉证据：
     * {@code sys_file.biz_type} 是文件用途的**唯一记录**，把产品截图标成「投诉证据」，
     * 将来的文件清理 / 归档任务、{@code UploadAccessGuardFilter} 的受控读取判断都会误判。</p>
     *
     * <p>约束：单文件 ≤10MB（{@code FileStorageServiceImpl} 里非 CHAT 业务统一走
     * {@link #DEFAULT_MAX_BYTES} 那道防线）；类型收窄为 jpg / png / webp ——
     * 反馈截图是「说明问题用的插图」，页面用 {@code <img>} 直连渲染，
     * pdf 收进来只会得到一张破图（其余非 CHAT 业务仍放行 pdf）。
     * 本类型**仅 FAMILY / COMPANION** 使用（ELDER 写请求被只读拦截器拦掉），
     * 落盘后与头像 / 打卡照片一样可 {@code <img>} 直连 ——
     * {@code UploadAccessGuardFilter} 只拦 {@link #COMPANION_CERT}。</p>
     */
    FEEDBACK("产品反馈截图"),
    /**
     * 检查报告 / 化验单（V7 · 报告资料库，见 {@code docs/api/16-exam-report.md}）。
     *
     * <p>允许的扩展名收窄为 <b>pdf / jpg / png</b>：报告原件只有这两种形态 ——
     * 电子版是 pdf，翻拍件是图片。刻意不收 webp / mp4 ——
     * 报告是「要出示给医生看的原件」，不是聊天媒体，格式越窄越好核对。</p>
     *
     * <p>⚠️ <b>本类型承载个人医疗资料，属最敏感的一类</b>：
     * 与 {@link #COMPANION_CERT} 同级别，必须由 {@code UploadAccessGuardFilter}
     * 兜住「直接拼 URL 读取」的路径 —— 只靠 {@code ExamReportController} 的
     * 归属校验是不够的，文件本身的静态路径不经过控制器。
     * 归档记录的访问权限见接口文档 §3（陪诊员为订单驱动、订单结束即失效）。</p>
     *
     * <p>与 {@link #AVATAR} / {@link #FEEDBACK} 的区别：那两类落盘后可
     * {@code <img>} 直连渲染；本类型不允许直连，读取须走受控通道。</p>
     */
    EXAM_REPORT("检查报告"),
    ;

    private final String label;

    FileBizType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 按枚举名反查（忽略大小写）；不在白名单内（含 CHECKIN / REVIEW 及任何非法值）返回 {@code null} */
    public static FileBizType of(String value) {
        if (value == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(t -> t.name().equalsIgnoreCase(value))
                .findFirst()
                .orElse(null);
    }
}
