package org.company.nianglin.constant;

import java.time.LocalDate;

/**
 * Redis key 统一命名。
 *
 * <p>所有 key 一律通过本类的方法拼接，<b>禁止</b>在业务代码里手写字符串字面量，
 * 否则排查线上问题时无法一眼看出某个 key 属于哪个模块。</p>
 *
 * <p>命名规范：{@code 模块:用途:标识}，全部小写，冒号分隔。</p>
 *
 * @author 银龄伴诊团队
 */
public final class RedisKeyConstants {

    private RedisKeyConstants() {
    }

    /** 图形验证码：{@code captcha:{captchaKey}} → 验证码文本，TTL = nianglin.security.captcha-expire-seconds */
    public static final String CAPTCHA_PREFIX = "captcha:";

    /** 令牌黑名单：{@code token:blacklist:{jti}} → 1，TTL = 令牌剩余有效期 */
    public static final String TOKEN_BLACKLIST_PREFIX = "token:blacklist:";

    /** 密码版本：{@code pwd:version:{userId}} → 递增整数，与 JWT 载荷 ver 比对 */
    public static final String PASSWORD_VERSION_PREFIX = "pwd:version:";

    /** 登录失败计数：{@code login:fail:{account}} → 次数，TTL = nianglin.security.login-lock-minutes */
    public static final String LOGIN_FAIL_PREFIX = "login:fail:";

    /** 订单号当日序列：{@code order:seq:{yyyyMMdd}} → 递增整数，TTL 2 天 */
    public static final String ORDER_SEQ_PREFIX = "order:seq:";

    /**
     * 下单幂等锁：{@code order:idem:{familyId}:{key}} → 1，SET NX EX 10 分钟。
     *
     * <p>弱网下用户重试「提交订单」不该产生两笔订单（closure-2026-11 · P2-4）。
     * 键里带 familyId：同一个键值在不同家属之间不该互相冲突。</p>
     */
    public static final String ORDER_IDEMPOTENCY_PREFIX = "order:idem:";
    /**
     * 下单幂等结果：{@code order:idem:result:{familyId}:{key}} → orderId，TTL 与锁相同。
     *
     * <p>锁只回答「有没有人在处理」，这个键才回答「处理出来的是哪一笔」——
     * 没有它，重试只能回 409，用户永远拿不到自己那一笔单。</p>
     */
    public static final String ORDER_IDEMPOTENCY_RESULT_PREFIX = "order:idem:result:";
    /** 站内信未读数：{@code message:unread:{userId}} → 未读条数，短 TTL，变更即失效 */
    public static final String MESSAGE_UNREAD_PREFIX = "message:unread:";

    /** 陪诊员评分聚合：{@code companion:score:{companionId}} → JSON，评价提交后失效 */
    public static final String COMPANION_SCORE_PREFIX = "companion:score:";

    /** 定时任务分布式锁：{@code nianglin:lock:{biz}} → 持锁者 uuid，SET NX PX + Lua 释放 */
    public static final String LOCK_PREFIX = "nianglin:lock:";

    /** 封禁标记：{@code user:banned:{userId}} → 1，用于让已签发令牌立即失效（M9） */
    public static final String USER_BANNED_PREFIX = "user:banned:";

    /**
     * 助手问答限流：{@code assistant:rl:{userId}:{yyyyMMddHHmm}} → 次数，TTL 2 分钟。
     *
     * <p>按分钟分桶，所以桶自然过期，不需要额外的清理任务。</p>
     */
    public static final String ASSISTANT_RATE_LIMIT_PREFIX = "assistant:rl:";

    /**
     * 订单转用药计划草稿的判重标记：{@code medication:draft:from-order:{orderId}} → 1，TTL 30 分钟。
     *
     * <p>V4 · P1-2「一单一转」：同一订单在窗口内只允许生成一次草稿。</p>
     */
    public static final String MEDICATION_DRAFT_FROM_ORDER_PREFIX = "medication:draft:from-order:";

    /**
     * 健康证到期提醒的幂等标记：{@code cert:expire:remind:{profileId}:{expireDate}} → 1，TTL 30 天。
     *
     * <p>V5 · C1：同一份到期日只提醒一次；换证后到期日变化 → 键变化 → 允许再提醒一轮。</p>
     */
    public static final String CERT_EXPIRE_REMIND_PREFIX = "cert:expire:remind:";

    /**
     * 检查准备提醒的幂等标记：{@code exam-prep:remind:{orderId}:{visitDate}} → 1，TTL 48 小时。
     *
     * <p>V5 · B：同订单同就诊日只提醒一次；改期后 visitDate 变化 → 键变化 → 允许再提醒。</p>
     */
    public static final String EXAM_PREP_REMIND_PREFIX = "exam-prep:remind:";

    /**
     * 复诊提醒的幂等标记：{@code aftercare:remind:{followupId}:{D1|D0}:{followupDate}} → 1，TTL 48 小时。
     *
     * <p>ADR-0027 §六：键按「条目 + 档位 + 复诊日」三元组，两档天然不互相干扰；
     * 改期后 followupDate 变化 → 键变化 → 允许按新日期再提醒一轮。</p>
     */
    public static final String AFTERCARE_REMIND_PREFIX = "aftercare:remind:";

    /* ---------- V4 · P1-1 自助找回密码短信 ---------- */

    /** 找回密码验证码：{@code sms:reset:{phone}} → 6 位数字，TTL 5 分钟 */
    public static final String SMS_RESET_CODE_PREFIX = "sms:reset:";

    /** 验证码连续输错计数：{@code sms:reset:fail:{phone}} → 次数，TTL 5 分钟 */
    public static final String SMS_RESET_FAIL_PREFIX = "sms:reset:fail:";

    /** 同手机号 60 秒发送标记：{@code sms:sent:{phone}} → 1，SET NX EX 60 */
    public static final String SMS_SEND_MARKER_PREFIX = "sms:sent:";

    /** 同手机号自然日发送计数：{@code sms:daily:{phone}:{yyyyMMdd}} → 次数，TTL 1 天 */
    public static final String SMS_DAILY_PREFIX = "sms:daily:";

    /** 同 IP 小时发送计数：{@code sms:ip:{ip}:{yyyyMMddHH}} → 次数，TTL 1 小时 */
    public static final String SMS_IP_PREFIX = "sms:ip:";

    /* ---------- ADR-0022 实时位置（家属端地图 / 陪诊员打卡） ---------- */

    /**
     * 订单最新的位置点：{@code track:latest:{orderId}} → 坐标 JSON，TTL = 5 分钟（{@code nianglin.tracking.latest-ttl-seconds}）。
     *
     * <p><b>每次上报都覆盖</b>，不受落库抽稀影响 —— 家属看到的永远是最后一次上报的位置，
     * 而不是「上一条位移足够的点」。</p>
     */
    public static final String TRACK_LATEST_PREFIX = "track:latest:";

    /**
     * 位置共享开关：{@code track:share:{orderId}} → {@code on} / {@code off}，<b>不设 TTL</b>。
     *
     * <p>共享状态应与订单同寿，而不是 5 分钟后「自己又打开了」。
     * 订单终态后由 {@code ExecutionServiceImpl} 主动清理。</p>
     */
    public static final String TRACK_SHARE_PREFIX = "track:share:";

    /**
     * 上报限流标记：{@code track:rate:{orderId}} → 1，SET NX EX = {@code nianglin.tracking.min-report-interval-seconds}。
     *
     * <p>已存在即回 {@code 4004}。<b>刻意不静默忽略</b>，否则「为何位置不动」无从排查。</p>
     */
    public static final String TRACK_RATE_PREFIX = "track:rate:";

    /**
     * 老人一键 SOS 冷却标记：{@code sos:rate:{elderUserId}} → 1，SET NX EX = {@code nianglin.sos.cooldown-seconds}。
     *
     * <p>已存在即回 {@code 7010}。<b>与 track:rate 的区别</b>：那里是「同一个订单的位置不要上报得太密」，
     * 这里是「同一个人不要重复按求助」—— 所以键里放 userId 而不是 orderId。</p>
     */
    public static final String SOS_RATE_PREFIX = "sos:rate:";

    public static String captcha(String captchaKey) {
        return CAPTCHA_PREFIX + captchaKey;
    }

    public static String tokenBlacklist(String jti) {
        return TOKEN_BLACKLIST_PREFIX + jti;
    }

    public static String passwordVersion(Long userId) {
        return PASSWORD_VERSION_PREFIX + userId;
    }

    public static String loginFail(String account) {
        return LOGIN_FAIL_PREFIX + account;
    }

    /** 按日期分桶的订单号序列；每天从 1 重新开始，所以订单号里的日期与序号永远成对出现 */
    public static String orderSeq(String yyyyMMdd) {
        return ORDER_SEQ_PREFIX + yyyyMMdd;
    }

    /** 某用户的未读数缓存 */
    public static String messageUnread(Long userId) {
        return MESSAGE_UNREAD_PREFIX + userId;
    }

    /** 某陪诊员的评分聚合缓存 */
    public static String companionScore(Long companionId) {
        return COMPANION_SCORE_PREFIX + companionId;
    }

    /** 定时任务锁；{@code biz} 用业务名，如 {@code medication:daily} */
    public static String lock(String biz) {
        return LOCK_PREFIX + biz;
    }

    /** 某用户的封禁标记 */
    public static String userBanned(Long userId) {
        return USER_BANNED_PREFIX + userId;
    }

    /**
     * 某用户的助手问答限流计数。
     *
     * @param userId 用户 ID
     * @param minuteBucket 分钟桶，形如 {@code 202610211530}
     */
    public static String assistantRateLimit(Long userId, String minuteBucket) {
        return ASSISTANT_RATE_LIMIT_PREFIX + userId + ":" + minuteBucket;
    }

    /** 某订单的用药计划草稿判重标记 */
    public static String medicationDraftFromOrder(Long orderId) {
        return MEDICATION_DRAFT_FROM_ORDER_PREFIX + orderId;
    }

    /** 某手机号的找回密码短信验证码 */
    public static String smsResetCode(String phone) {
        return SMS_RESET_CODE_PREFIX + phone;
    }

    /** 某手机号验证码的连续输错计数 */
    public static String smsResetFail(String phone) {
        return SMS_RESET_FAIL_PREFIX + phone;
    }

    /** 某手机号的 60 秒发送标记 */
    public static String smsSendMarker(String phone) {
        return SMS_SEND_MARKER_PREFIX + phone;
    }

    /** 某手机号在指定自然日的发送计数 */
    public static String smsDailyCount(String phone, String yyyyMMdd) {
        return SMS_DAILY_PREFIX + phone + ":" + yyyyMMdd;
    }

    /** 某 IP 在指定小时的发送计数 */
    public static String smsIpHourlyCount(String ip, String yyyyMMddHH) {
        return SMS_IP_PREFIX + ip + ":" + yyyyMMddHH;
    }

    /** 某订单的最新位置点（Redis，TTL = latest-ttl-seconds） */
    public static String trackLatest(Long orderId) {
        return TRACK_LATEST_PREFIX + orderId;
    }

    /** 某订单的位置共享开关（{@code on} / {@code off}，无 TTL） */
    public static String trackShare(Long orderId) {
        return TRACK_SHARE_PREFIX + orderId;
    }

    /** 下单幂等锁键 */
    public static String orderIdempotency(Long familyId, String key) {
        return ORDER_IDEMPOTENCY_PREFIX + familyId + ":" + key;
    }

    /** 下单幂等结果键 */
    public static String orderIdempotencyResult(Long familyId, String key) {
        return ORDER_IDEMPOTENCY_RESULT_PREFIX + familyId + ":" + key;
    }

    /** 某订单的上报限流标记（SET NX EX，单位为秒） */
    public static String trackRate(Long orderId) {
        return TRACK_RATE_PREFIX + orderId;
    }

    /**
     * 老人一键 SOS 冷却窗口：{@code sos:rate:{elderUserId}} → 1，{@code SET NX EX cooldown-seconds}。
     *
     * <p>键粒度是<b>老人账号</b>而不是订单或陪诊员：要回答的是「这个人刚刚按过没有」，
     * 而不是「这一单刚发过没有」。同一老人可能有多笔在途订单，
     * 按订单分开冷却等于没冷却 —— 连续点五下会向每位陪诊员发五条。
     *
     * <p>见 {@code docs/api/07-message.md} §10。「频控」在这里不是防滥用，
     * 而是防重复投递：「真的有一次求助」这个信号不能被自己的噪声淹没。
     */
    public static String sosRate(Long elderUserId) {
        return SOS_RATE_PREFIX + elderUserId;
    }

    /**
     * 某条复诊条目某一档的提醒幂等键。
     *
     * @param followupId   复诊条目 ID
     * @param tier         档位：{@code D1}（前 1 天）/ {@code D0}（当天）
     * @param followupDate 复诊日期（ISO 形态进键）
     */
    public static String aftercareRemind(Long followupId, String tier, LocalDate followupDate) {
        return AFTERCARE_REMIND_PREFIX + followupId + ":" + tier + ":" + followupDate;
    }
}
