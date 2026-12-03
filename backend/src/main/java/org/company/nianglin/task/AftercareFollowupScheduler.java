package org.company.nianglin.task;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.service.AftercareFollowupReminderService;
import org.company.nianglin.util.RedisLockUtil;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 复诊提醒定时任务（ADR-0027 §六）。
 *
 * <p>沿用 {@link ExamPrepScheduler} 的四件套：{@code @ConditionalOnProperty} 开关 +
 * cron + {@link RedisLockUtil} 保证多实例只有一个真执行 + 异常在方法内吞掉
 * （{@code @Scheduled} 抛异常会打断当前调度轮次）。</p>
 *
 * <p><b>为什么是每小时而不是每天固定时刻</b>：D1 档全天可发，扫描得越密，
 * 家属新增一条复诊条目后拿到提醒的延迟越短；发送失败的补发也需要同日重试机会。
 * 幂等键按「条目 + 档位 + 日期」三元组保证高频重扫不重发，
 * 扫描本身走 {@code idx_followup_scan}（日期收窄到两天），成本可忽略。</p>
 *
 * <p>当天档的时段限制在 {@code AftercareFollowupReminderService} 里按
 * {@code Clock} 判定（默认 08:00–10:00），不在本类。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "nianglin.aftercare", name = "scheduler-enabled",
        havingValue = "true", matchIfMissing = true)
public class AftercareFollowupScheduler {

    /** 锁 TTL 10 分钟：扫描本身是秒级，留足余量又不至于卡住下一轮 */
    private static final String LOCK_AFTERCARE_REMIND = "aftercare:followup-remind-scan";

    private final AftercareFollowupReminderService reminderService;
    private final StringRedisTemplate redisTemplate;

    /** 每小时重扫「今天 + 明天」的待复诊条目（NX 键保证同档同日期只提醒一次） */
    @Scheduled(cron = "${nianglin.aftercare.remind-cron:0 0 * * * ?}")
    public void scanDueFollowups() {
        try (RedisLockUtil.Lock lock = RedisLockUtil.tryLock(
                redisTemplate, LOCK_AFTERCARE_REMIND, Duration.ofMinutes(10))) {
            if (!lock.acquired()) {
                return;
            }
            int sent = reminderService.scanDueFollowups();
            if (sent > 0) {
                log.info("复诊提醒任务结束 | 本轮提醒={} 条", sent);
            }
        } catch (Exception e) {
            log.error("复诊提醒扫描失败 | {}", e.getMessage(), e);
        }
    }
}