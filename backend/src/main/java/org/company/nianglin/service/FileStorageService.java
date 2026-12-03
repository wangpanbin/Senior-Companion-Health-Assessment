package org.company.nianglin.service;

import org.company.nianglin.vo.FileUploadVO;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;

/**
 * 附件统一存储服务。
 *
 * <p>{@code sys_file} 是 M1 就建好的统一附件登记表，业务侧（打卡照片、
 * 投诉证据、资质证件、头像）都只是它的不同 {@code bizType}。
 * 把「校验文件头 → UUID 重命名 → 写入对象存储 → 登记表」这一串抽出来，
 * 是为了避免三个模块各写一遍 —— 三份实现里一定有一份忘了校验文件头。</p>
 *
 * <p>对外只暴露「存」这一个动作：{@code fileId} 是登记表自己的事，
 * 调用方要的只是「存好了，URL 在这」。</p>
 *
 * <p>⚠️ <b>存储介质从 V3.8 起可切换</b>（{@code nianglin.file.provider=local|oss}，ADR-0024）：
 * 本地磁盘与阿里云 OSS 共用同一套 {@code /uploads/{yyyyMM}/{uuid}.{ext}} 相对 URL，
 * 因此调用方、前端与历史数据都不感知后端换了存储。</p>
 *
 * @author 银龄伴诊团队
 * @since M5
 */
public interface FileStorageService {

    /**
     * 存一个上传文件。
     *
     * @param file       上传的文件（不得为空）
     * @param bizType    业务类型：{@code CHECKIN} / {@code COMPLAINT} / {@code COMPANION_CERT} / {@code AVATAR} / {@code REVIEW}
     * @param bizId      业务主键 ID，可为 {@code null}
     * @param uploaderId 上传人用户 ID
     * @return 文件标识与可访问 URL
     */
    FileUploadVO store(MultipartFile file, String bizType, Long bizId, Long uploaderId);

    /**
     * 受控读取资质证件（{@code bizType=COMPANION_CERT}）。
     *
     * <p>证件类属于刻意收紧的一类：{@code /uploads/**} 整体仍免登录（打卡照片、头像、
     * 聊天媒体继续支持 {@code <img>} 直连），但证件文件的原始 URL 一律被
     * {@link org.company.nianglin.security.UploadAccessGuardFilter} 拦截，
     * 只允许通过带鉴权的下载端点读取，避免 URL 泄露后被未认证者长期访问。</p>
     *
     * <p>授权口径：<b>上传人本人或管理员</b>（管理员需在资质审核中查看证件）。
     * 非证件类型、文件不存在、非授权人一律拒绝。</p>
     *
     * @param url         证件文件的可访问 URL（形如 {@code /uploads/202609/xxx.jpg}）
     * @param requesterId 当前请求人用户 ID
     * @param isAdmin     当前请求人是否为管理员
     * @return 内容流与响应元数据
     */
    GuardedContent loadCert(String url, Long requesterId, boolean isAdmin);

    /**
     * 按业务类型受控读取一个已登记的上传文件（<b>不做归属判断</b>）。
     *
     * <p>与 {@link #loadCert} 的区别只有授权口径：证件是「上传人本人或管理员」，
     * 而诊后报告附件（{@code AFTERCARE_REPORT}）的归属是「这一单的家属 / 陪诊员 / 老人」，
     * 那个判断依赖订单与清单，存储层无从做 —— 因此由调用方（{@code AftercareService}）
     * 先校验归属，再调本方法取字节。</p>
     *
     * <p>登记行的 {@code biz_type} 与传入类型不一致一律 403：
     * 否则「受控类型」这个参数就成了摆设。</p>
     *
     * @param url     文件的可访问 URL（形如 {@code /uploads/202609/xxx.jpg}）
     * @param bizType 期望的业务类型，如 {@code AFTERCARE_REPORT}
     * @return 内容流与响应元数据
     */
    GuardedContent loadGuarded(String url, String bizType);

    /**
     * 受控读取结果（资质证件与诊后报告附件共用）。
     *
     * <p>{@code stream} 而不是 {@code Path}：存储后端可能是对象存储，
     * 「磁盘路径」这个中间表示在 OSS 上根本不存在（ADR-0024 D3）。
     * <b>调用方负责关闭流</b>（Spring 的 {@code InputStreamResource} 会在响应写完后关闭）。</p>
     *
     * @param stream      内容流
     * @param contentType 响应内容类型（按落库的真实 MIME）
     * @param length      字节数，{@code -1} 表示未知（此时不下发 Content-Length 响应头）
     * @param originName  原始文件名（仅用于下载响应头，避免以 UUID 名示人）
     */
    record GuardedContent(InputStream stream, String contentType, long length, String originName) {
    }
}
