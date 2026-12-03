package org.company.nianglin.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 诊后清单配置（前缀 {@code nianglin.aftercare}，ADR-0027）。
 *
 * <p>与 {@link FulfillmentProperties} / {@link FileStorageProperties} 同一套做法：
 * 业务阈值统一挂在 {@code nianglin.*} 下，不散落到 {@code spring.*}。</p>
 *
 * <h3>为什么上限要可配</h3>
 *
 * <p>条目上限的作用是「防误操作与防刷爆」，不是产品硬口径 —— 真实家庭一次就诊
 * 录 3 条报告、2 条医嘱、1 条复诊就满了。默认 20 / 20 / 10 留了充足余量，
 * 真正需要收紧时改配置即可，不必改代码 + 发版。</p>
 *
 * <p>⚠️ 全部阈值必须 ≥ 1：配成 0 等于「一条都不许录」，那不是限流而是功能下线，
 * 因此启动即失败，不静默生效。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@Slf4j
@Data
@Component
@ConfigurationProperties(prefix = "nianglin.aftercare")
public class AftercareProperties {

    /** 检查报告条目上限（默认 20，超出回 13008） */
    private int maxReports = 20;

    /** 医嘱要点条目上限（默认 20，超出回 13008） */
    private int maxAdvices = 20;

    /** 复诊条目上限（默认 10，超出回 13008） */
    private int maxFollowups = 10;

    /** 每条检查报告的附件数上限（默认 3，超出回 13007） */
    private int maxAttachmentsPerReport = 3;

    /** 单个附件字节上限（默认 10 MB，超出回 13007） */
    private long maxAttachmentBytes = 10L * 1024 * 1024;

    /**
     * D0（复诊当天）允许发送的窗口起点，{@code HH:mm}，<b>含</b>（默认 08:00）。
     *
     * <p>扫描是每小时一轮，不限时段的话凌晨 3 点就会给老人发「今天要复诊」。</p>
     */
    private String dayOfWindowStart = "08:00";

    /** D0 允许发送的窗口终点，{@code HH:mm}，<b>不含</b>（默认 10:00） */
    private String dayOfWindowEnd = "10:00";

    /** 解析后的窗口起点 / 终点，不参与配置绑定（由 {@link #validate()} 填充） */
    private LocalTime dayOfWindowStartTime;

    /** 解析后的窗口终点，不参与配置绑定（由 {@link #validate()} 填充） */
    private LocalTime dayOfWindowEndTime;

    /**
     * 单轮提醒扫描的条数上限（默认 500）。
     *
     * <p>⚠️ 扫描走 {@code selectList + last("LIMIT n")} 而不是 {@code selectPage}：
     * 分页插件的 {@code maxLimit=100} 会把后者静默截断，超出部分直接丢失。</p>
     */
    private int scanBatch = 500;

    /*
     * ⚠️ 这里**刻意不绑** scheduler-enabled 与 remind-cron：
     * 两者只被 {@code AftercareFollowupScheduler} 上的 @ConditionalOnProperty / @Scheduled
     * 占位符从 Environment 读取（与 nianglin.exam-prep 同一套）。在这里再绑一份字段，
     * 就等于给同一个开关开了两个真源 —— 改了一边忘了另一边时，
     * 表现是「配置写了却不生效」这种最难查的故障。
     */

    @PostConstruct
    public void validate() {
        requirePositive(maxReports, "nianglin.aftercare.max-reports");
        requirePositive(maxAdvices, "nianglin.aftercare.max-advices");
        requirePositive(maxFollowups, "nianglin.aftercare.max-followups");
        requirePositive(maxAttachmentsPerReport, "nianglin.aftercare.max-attachments-per-report");
        if (maxAttachmentBytes < 1L) {
            throw new IllegalStateException("nianglin.aftercare.max-attachment-bytes 必须 ≥ 1，当前为："
                    + maxAttachmentBytes);
        }
        validateDayOfWindow();
        requirePositive(scanBatch, "nianglin.aftercare.scan-batch");
        log.info("诊后清单配置已加载 | maxReports={} | maxAdvices={} | maxFollowups={} | maxAttachments={}"
                        + " | dayOfWindow={}~{} | scanBatch={}",
                maxReports, maxAdvices, maxFollowups, maxAttachmentsPerReport,
                dayOfWindowStart, dayOfWindowEnd, scanBatch);
    }

    /**
     * D0 发送窗口判定：闭开区间 {@code [start, end)}。
     *
     * <p>窗口时刻未初始化（{@link #validate()} 没跑过）时**直接抛错**而不是
     * 「按关闭处理」—— 后者会让当天档安静地永不发送，而这类故障不会报错。</p>
     */
    public boolean inDayOfWindow(LocalTime now) {
        if (dayOfWindowStartTime == null || dayOfWindowEndTime == null) {
            throw new IllegalStateException(
                    "nianglin.aftercare 提醒窗口未初始化（validate() 未执行），拒绝判定");
        }
        return !now.isBefore(dayOfWindowStartTime) && now.isBefore(dayOfWindowEndTime);
    }

    private void validateDayOfWindow() {
        LocalTime start = parseTime(dayOfWindowStart, "nianglin.aftercare.day-of-window-start");
        LocalTime end = parseTime(dayOfWindowEnd, "nianglin.aftercare.day-of-window-end");
        if (!start.isBefore(end)) {
            throw new IllegalStateException(
                    "nianglin.aftercare.day-of-window-start 必须早于 -end"
                            + "（零长度或反向窗口等于当天档永不发送）：" + start + " ~ " + end);
        }
        this.dayOfWindowStartTime = start;
        this.dayOfWindowEndTime = end;
    }

    private static LocalTime parseTime(String value, String name) {
        try {
            return LocalTime.parse(value, DateTimeFormatter.ofPattern("HH:mm"));
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalStateException(name + " 必须为 HH:mm 格式，当前为：" + value);
        }
    }

    private static void requirePositive(int value, String name) {
        if (value < 1) {
            throw new IllegalStateException(name + " 必须 ≥ 1，当前为：" + value);
        }
    }
}
