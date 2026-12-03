package org.company.nianglin.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.config.AftercareProperties;
import org.company.nianglin.constant.AftercareFollowupPeriod;
import org.company.nianglin.constant.AftercareFollowupStatus;
import org.company.nianglin.constant.MessageType;
import org.company.nianglin.constant.RedisKeyConstants;
import org.company.nianglin.entity.AftercareFollowup;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.entity.ElderProfile;
import org.company.nianglin.mapper.AftercareFollowupMapper;
import org.company.nianglin.mapper.CompanionOrderMapper;
import org.company.nianglin.mapper.ElderProfileMapper;
import org.company.nianglin.util.ComplianceCheckUtil;
import org.company.nianglin.util.MessageTemplateUtil;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 复诊两档提醒（ADR-0027 §六 · docs/api/16-aftercare.md §三）。
 *
 * <h3>两档与窗口</h3>
 *
 * <p>扫描口径固定为「今天 + 明天」的 {@code PENDING} 条目，每条按档位分流：</p>
 * <ul>
 *   <li>{@code D1}（复诊前一天）：{@code followup_date = 明天}，全天可发；</li>
 *   <li>{@code D0}（复诊当天）：{@code followup_date = 今天}，只在
 *       {@code nianglin.aftercare.day-of-window-*} 窗口内发（默认 08:00–10:00）——
 *       扫描是每小时一轮，不限时段就会在凌晨给老人发「今天要复诊」。</li>
 * </ul>
 *
 * <h3>收件人与渠道</h3>
 *
 * <p>下单家属 + 就诊老人本人（老人档案无登录账号时 {@code MessageService#send}
 * 对 null 静默跳过）。<b>仅站内信，不发短信</b> —— 短信目前只有漏服一个场景，
 * 复诊提醒不是高危事件，不值得为此引入第二个场景（ADR-0027 §六）。</p>
 *
 * <h3>幂等与补偿</h3>
 *
 * <p>Redis {@code SET NX}，键 {@code aftercare:remind:{followupId}:{D1|D0}:{followupDate}}，
 * TTL 48 小时；<b>键先占后发，发送失败立即释放</b> —— 否则一次 DB 抖动就让这一档
 * 在 48 小时内永久丢失。配合每小时重扫，失败后下一轮即可补发（at-least-once）。
 * 逐条 try/catch：单条失败不中断整批。</p>
 *
 * <h3>三条不会变的口径</h3>
 * <ol>
 *   <li><b>提醒不改状态</b>：本服务对 {@code aftercare_followup} 只读不写 ——
 *       「发了提醒」与「复诊做了」是两件事，只有家属标记才结束；</li>
 *   <li><b>不看订单状态</b>：清单允许在 {@code CANCELLED} 单上写（ADR-0023 取消不清理下游），
 *       订单取消后老人可能仍然去了医院，复诊日期照样成立；</li>
 *   <li><b>用户自由文本不进消息</b>：只带日期 / 时段 / 医院 / 科室，{@code remark} 不进正文；
 *       平台自产文案出站前过 {@link ComplianceCheckUtil} 词表，命中即拦（宁可不发）。</li>
 * </ol>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AftercareFollowupReminderService {

    /** 幂等键 TTL 48 小时：覆盖 D1 到 D0 的完整窗口（跨一整天） */
    private static final Duration REMIND_TTL = Duration.ofHours(48);

    private static final DateTimeFormatter DATE_LABEL = DateTimeFormatter.ofPattern("MM月dd日");

    /** 复诊前一天档 */
    private static final String TIER_D1 = "D1";

    /** 复诊当天档 */
    private static final String TIER_D0 = "D0";

    private final AftercareFollowupMapper followupMapper;
    private final CompanionOrderMapper orderMapper;
    private final ElderProfileMapper elderMapper;
    private final MessageService messageService;
    private final StringRedisTemplate redisTemplate;
    private final AftercareProperties properties;
    private final Clock clock;

    /**
     * 扫描「今天 + 明天」的待复诊条目并按档位发提醒。
     *
     * @return 本轮实际提醒的条目数（幂等键未抢到 / 窗口外 / 被合规闸拦下的不计）
     */
    public int scanDueFollowups() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        LocalDate tomorrow = today.plusDays(1);
        boolean dayOfWindowOpen = properties.inDayOfWindow(now.toLocalTime());

        List<AftercareFollowup> rows = followupMapper.selectList(
                Wrappers.<AftercareFollowup>lambdaQuery()
                        .eq(AftercareFollowup::getStatus, AftercareFollowupStatus.PENDING.name())
                        .ge(AftercareFollowup::getFollowupDate, today)
                        .le(AftercareFollowup::getFollowupDate, tomorrow)
                        .orderByAsc(AftercareFollowup::getFollowupDate)
                        .orderByAsc(AftercareFollowup::getId)
                        // 显式 LIMIT：分页插件 maxLimit=100 会把 selectPage 静默截断（MybatisPlusConfig），
                        // 而本任务每小时扫一次，截断 = 超出部分静默丢失。
                        // 参数是启动期校验过的 int，无注入面。
                        .last("LIMIT " + properties.getScanBatch()));
        if (rows.isEmpty()) {
            return 0;
        }

        int sent = 0;
        for (AftercareFollowup row : rows) {
            try {
                String tier = tierOf(row.getFollowupDate(), today, tomorrow);
                if (tier == null) {
                    // 正常不会发生（查询已收窄到两天）；留着是为了「查询条件被改坏」时不乱发
                    log.warn("复诊提醒跳过：条目日期不在扫描窗口内 | followupId={} | followupDate={}",
                            row.getId(), row.getFollowupDate());
                    continue;
                }
                if (TIER_D0.equals(tier) && !dayOfWindowOpen) {
                    // 当天档在窗口外：这一轮不发，窗口内的下一轮仍有机会
                    continue;
                }
                if (remindOnce(row, tier)) {
                    sent++;
                }
            } catch (Exception e) {
                // 单条失败不能影响整批：键没写成功 / 已释放，下一轮可补
                log.warn("复诊提醒发送失败（已隔离） | followupId={} | {}", row.getId(), e.getMessage());
            }
        }
        return sent;
    }

    /** 幂等键未抢到（这一档已提醒过 / 其他实例先发了）时返回 false */
    private boolean remindOnce(AftercareFollowup followup, String tier) {
        String key = RedisKeyConstants.aftercareRemind(followup.getId(), tier, followup.getFollowupDate());
        Boolean first = redisTemplate.opsForValue().setIfAbsent(key, "1", REMIND_TTL);
        if (!Boolean.TRUE.equals(first)) {
            return false;
        }

        CompanionOrder order = orderMapper.selectById(followup.getOrderId());
        if (order == null) {
            // 订单被物理删除 / 软删：收件人无从谈起。**不释放键** ——
            // 这个条件不会自己恢复，释放只会让每小时重扫都刷一条 warn
            log.warn("复诊提醒跳过：订单不存在 | followupId={} | orderId={}",
                    followup.getId(), followup.getOrderId());
            return false;
        }

        Map<String, Object> params = new HashMap<>(8);
        params.put("when", TIER_D1.equals(tier) ? "明天" : "今天");
        params.put("followupDate", followup.getFollowupDate().format(DATE_LABEL));
        // period 只认枚举里的三个取值：脏值不进消息正文
        AftercareFollowupPeriod period = AftercareFollowupPeriod.of(followup.getPeriod());
        params.put("periodLabel", period == null ? null : period.getLabel());
        params.put("hospital", followup.getHospital());
        params.put("department", followup.getDepartment());

        // 合规闸：两侧尾句不同，各自渲染后过词表（红线-1：平台文案不做诊断、不开药方）。
        // 命中即拦且**不释放键**：文案不会自己变好，48 小时内不重复尝试
        String familyHit = ComplianceCheckUtil.firstHit(
                MessageTemplateUtil.content(MessageType.AFTERCARE_FOLLOWUP_REMIND, params));
        String elderHit = ComplianceCheckUtil.firstHit(
                MessageTemplateUtil.content(MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER, params));
        if (familyHit != null || elderHit != null) {
            log.error("复诊提醒文案命中合规词「{}」，已拦截 | followupId={} | orderId={}",
                    familyHit != null ? familyHit : elderHit, followup.getId(), followup.getOrderId());
            return false;
        }

        try {
            Long familyMessageId = messageService.send(order.getFamilyId(),
                    MessageType.AFTERCARE_FOLLOWUP_REMIND, order.getId(), params);
            // 老人档案 ID 取订单上的（与 followup 冗余列同值）：订单是刚查出来的活数据，
            // 比赌冗余列干净更稳
            ElderProfile elder = elderMapper.selectById(order.getElderId());
            Long elderUserId = elder == null ? null : elder.getUserId();
            Long elderMessageId = messageService.send(elderUserId,
                    MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER, order.getId(), params);
            if (elderUserId == null) {
                log.info("复诊提醒：老人档案无登录账号，仅通知家属 | followupId={} | orderId={}",
                        followup.getId(), order.getId());
            }
            log.info("复诊提醒已发送 | followupId={} | tier={} | orderId={} | familyMessageId={} | elderMessageId={}",
                    followup.getId(), tier, order.getId(), familyMessageId, elderMessageId);
        } catch (Exception e) {
            // 键先占后发：失败必须释放，否则这一档在 48 小时内永久丢失
            redisTemplate.delete(key);
            throw e;
        }
        return true;
    }

    /** 按复诊日期定档：明天 → D1，今天 → D0，其余（含 null）→ 不处理 */
    private static String tierOf(LocalDate followupDate, LocalDate today, LocalDate tomorrow) {
        if (followupDate == null) {
            return null;
        }
        if (tomorrow.equals(followupDate)) {
            return TIER_D1;
        }
        return today.equals(followupDate) ? TIER_D0 : null;
    }
}