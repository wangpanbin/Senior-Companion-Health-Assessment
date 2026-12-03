package org.company.nianglin.constant;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 文件上传业务类型（通用上传端点的白名单）。
 *
 * <p>{@code sys_file.biz_type} 列注释定义了 9 个取值：
 * {@code COMPANION_CERT}(资质证件) / {@code CHECKIN}(打卡照片) /
 * {@code COMPLAINT}(投诉证据) / {@code AVATAR}(头像) / {@code REVIEW}(评价图片) /
 * {@code CHAT}(订单聊天媒体，M13 · ADR-0011) / {@code FEEDBACK}(产品反馈截图，V6) /
 * {@code AFTERCARE_REPORT}(检查报告附件，ADR-0027) / {@code EXAM_REPORT}(报告资料库归档)。</p>
 *
 * <p><b>本通用端点只放行其中 6 个</b>（{@code COMPANION_CERT} / {@code COMPLAINT} /
 * {@code AVATAR} / {@code CHAT} / {@code FEEDBACK} / {@code EXAM_REPORT}），刻意<b>不放行</b>
 * {@code CHECKIN}、{@code REVIEW} 与 {@code AFTERCARE_REPORT}（白名单真源是
 * {@link #isGenericUploadAllowed(FileBizType)}，<b>不是</b> {@code of(...) != null}）：</p>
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
     * 检查报告附件（ADR-0027 · 诊后清单）。
     *
     * <p><b>刻意不进通用上传白名单</b>（照 {@link #CHECKIN} 先例）：附件归属某一条
     * 检查报告，通用端点无从校验「谁能不能往哪条报告上挂附件」——
     * 放开等于任何人都能往任意报告里塞文件。因此只走专属端点
     * {@code POST /api/aftercare/report/{id}/attachment}。</p>
     *
     * <p><b>且必须进受控读取名单</b>：{@code UploadAccessGuardFilter} 拦掉
     * {@code /uploads/**} 直连，读取走
     * {@code GET /api/aftercare/report/{id}/attachment/{fileId}}（服务端转发字节流）。
     * 漏了这条，「ADMIN 不可见」形同虚设。</p>
     */
    AFTERCARE_REPORT("检查报告附件"),
    /**
     * 检查报告 / 化验单（V7 · 报告资料库，见 {@code docs/api/18-exam-report.md}）。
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

    /**
     * 通用上传端点（{@code POST /api/file/upload}）放行的类型。
     *
     * <p>刻意<b>不含</b> {@link #CHECKIN} / {@link #REVIEW} / {@link #AFTERCARE_REPORT}：
     * 三者都有专属入口或尚未开放，走通用端点会绕过归属校验。</p>
     */
    private static final Set<FileBizType> GENERIC_UPLOAD_ALLOWED = EnumSet.of(
            COMPANION_CERT, COMPLAINT, AVATAR, CHAT, FEEDBACK, EXAM_REPORT);

    /**
     * 按枚举名反查（忽略大小写）；未知取值返回 {@code null}。
     *
     * <p>⚠️ <b>本方法不是白名单</b>：{@link #CHECKIN} / {@link #REVIEW} /
     * {@link #AFTERCARE_REPORT} 都能查得到，但通用上传端点<b>不放行</b>。
     * 判断「能不能走通用上传」请用 {@link #isGenericUploadAllowed(FileBizType)}。</p>
     */
    public static FileBizType of(String value) {
        if (value == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(t -> t.name().equalsIgnoreCase(value))
                .findFirst()
                .orElse(null);
    }

    /** 通用上传端点是否放行该类型（白名单的唯一判据） */
    public static boolean isGenericUploadAllowed(FileBizType type) {
        return type != null && GENERIC_UPLOAD_ALLOWED.contains(type);
    }

    /** 通用上传允许取值清单（错误提示用；只列真正放行的那几个） */
    public static String genericUploadAllowedValues() {
        return GENERIC_UPLOAD_ALLOWED.stream().map(Enum::name).collect(Collectors.joining(" / "));
    }
}
