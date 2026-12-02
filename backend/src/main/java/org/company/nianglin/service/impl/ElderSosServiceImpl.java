package org.company.nianglin.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.common.ResultCode;
import org.company.nianglin.constant.MessageType;
import org.company.nianglin.constant.OrderStatus;
import org.company.nianglin.constant.RedisKeyConstants;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.entity.ElderProfile;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.CompanionOrderMapper;
import org.company.nianglin.mapper.ElderProfileMapper;
import org.company.nianglin.security.LoginUser;
import org.company.nianglin.security.SecurityUtils;
import org.company.nianglin.service.ElderSosService;
import org.company.nianglin.service.MessageService;
import org.company.nianglin.util.MaskUtil;
import org.company.nianglin.vo.SosNotifyVO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 老人一键 SOS 紧急求助通知服务实现。
 *
 * <p>通知范围：当前登录老人档案下状态为 {@code IN_SERVICE} 或 {@code ACCEPTED} 且已分配陪诊员的订单。
 * 同一陪诊员若同时承接该老人多笔订单，按 {@code companionId} 去重，优先附带 {@code IN_SERVICE} 订单号。</p>
 *
 * <h3>为什么没有收件人也不报错</h3>
 *
 * <p>老人按下按钮的那一刻，最不能出现的反馈是「操作失败，请重试」—— 他可能已经倒在地上。
 * 「未建档 / 无在途订单 / 接口失败」三种情形一律走 {@code code=200} + {@code notifiedCount=0}，
 * 由前端把「通知到了谁」如实告知。这不是静默失败，是把已知事实陈述清楚。</p>
 *
 * <h3>频控（v1.7.1）</h3>
 *
 * <p>键 {@code sos:rate:{elderUserId}}，{@code SET NX EX cooldown-seconds}（默认 60 秒）。
 * 三条口径都不是随手写的：</p>
 * <ol>
 *   <li><b>键按老人账号</b>而不是订单 / 陪诊员 —— 要回答的是「这个人刚刚按过没有」。
 *       同一老人可能有多笔在途订单，按键分开冷却等于没冷却。</li>
 *   <li><b>失败即放行（fail-open）</b> —— Redis 不可用时不阻断求助。求助通道不允许被一次缓存故障堵死，
 *       这与「未读数缓存失败不能回滚消息」是同一取舍。</li>
 *   <li><b>发送失败立即释放键</b> —— 否则一次 DB 抖动会让老人在整个冷却窗口内失去求助能力。</li>
 * </ol>
 *
 * @author 银龄伴诊团队
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ElderSosServiceImpl implements ElderSosService {

    private final ElderProfileMapper elderProfileMapper;
    private final CompanionOrderMapper orderMapper;
    private final MessageService messageService;
    private final StringRedisTemplate redisTemplate;

    /**
     * 冷却窗口秒数（{@code nianglin.sos.cooldown-seconds}，默认 60）。
     *
     * <p>用 {@code @Value} 而不是 Properties 类：只有这一个键，且它不是一个需要启动期校验的阈值组。
     * 默认值必须与 {@code application.yml} 一致，否则两边会各自漂移。</p>
     */
    @Value("${nianglin.sos.cooldown-seconds:60}")
    private long cooldownSeconds;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SosNotifyVO triggerSos() {
        LoginUser me = SecurityUtils.currentUser();
        LocalDateTime now = LocalDateTime.now();

        ElderProfile elder = elderProfileMapper.selectOne(Wrappers.<ElderProfile>lambdaQuery()
                .eq(ElderProfile::getUserId, me.userId())
                .select(ElderProfile::getId, ElderProfile::getName)
                .last("LIMIT 1"));
        if (elder == null) {
            log.info("老人一键 SOS：未查到老人档案，仅本机响铃 | userId={}", me.userId());
            return SosNotifyVO.of(0, null, now);
        }

        // 频控放在「查到档案」之后、「查订单」之前：
        // 未建档的调用本身不产生任何写入，没必要占用冷却窗口
        String rateKey = RedisKeyConstants.sosRate(me.userId());
        boolean rateKeyOwned = acquireRateLimit(rateKey);

        List<CompanionOrder> activeOrders = orderMapper.selectList(Wrappers.<CompanionOrder>lambdaQuery()
                .eq(CompanionOrder::getElderId, elder.getId())
                .in(CompanionOrder::getStatus, OrderStatus.IN_SERVICE.name(), OrderStatus.ACCEPTED.name())
                .isNotNull(CompanionOrder::getCompanionId)
                .select(CompanionOrder::getId, CompanionOrder::getOrderNo,
                        CompanionOrder::getCompanionId, CompanionOrder::getStatus,
                        CompanionOrder::getVisitTime));

        if (activeOrders.isEmpty()) {
            // 没有任何投递发生，冷却键不该留着 —— 否则老人在 60 秒内即使有了新订单也发不出去
            releaseRateLimit(rateKey, rateKeyOwned);
            log.info("老人一键 SOS：当前无在途陪诊订单 | elderId={}", elder.getId());
            return SosNotifyVO.of(0, null, now);
        }

        // 服务中（IN_SERVICE）优先于已接单（ACCEPTED），同状态按就诊时间倒序
        List<CompanionOrder> sorted = activeOrders.stream()
                .sorted(Comparator
                        .comparingInt((CompanionOrder o) -> OrderStatus.IN_SERVICE.name().equals(o.getStatus()) ? 0 : 1)
                        .thenComparing(CompanionOrder::getVisitTime, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        String maskedElderName = MaskUtil.name(elder.getName());
        Set<Long> notifiedCompanions = new HashSet<>();
        String primaryOrderNo = null;

        try {
            for (CompanionOrder order : sorted) {
                Long companionId = order.getCompanionId();
                if (companionId == null || !notifiedCompanions.add(companionId)) {
                    continue;
                }
                Map<String, Object> params = new HashMap<>(4);
                params.put("elderName", maskedElderName);
                params.put("orderNo", order.getOrderNo());
                messageService.send(companionId, MessageType.ELDER_SOS, order.getId(), params);
                if (primaryOrderNo == null) {
                    primaryOrderNo = order.getOrderNo();
                }
            }
        } catch (RuntimeException e) {
            // 键先占后发：投递失败必须释放，否则这一轮异常会让老人在冷却窗口内彻底无法求助
            releaseRateLimit(rateKey, rateKeyOwned);
            throw e;
        }

        log.info("老人一键 SOS 已通知陪诊员 | elderId={} | notifiedCount={} | primaryOrderNo={}",
                elder.getId(), notifiedCompanions.size(), primaryOrderNo);
        return SosNotifyVO.of(notifiedCompanions.size(), primaryOrderNo, now);
    }

    /**
     * 抢占冷却键。
     *
     * @return {@code true} 表示本次请求真的写入了冷却键（后续失败时需要释放）；
     *         {@code false} 表示未写入（关掉冷却 / Redis 不可用而放行），无需释放
     * @throws BusinessException 冷却窗口内重复请求（{@link ResultCode#SOS_TOO_FREQUENT}）
     */
    private boolean acquireRateLimit(String rateKey) {
        if (cooldownSeconds <= 0) {
            // 显式关掉冷却（排障 / 演示）。刻意让它成为一条可配置的、写得出来的路径，
            // 而不是靠改代码注释掉这一段
            return false;
        }
        try {
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(rateKey, "1", Duration.ofSeconds(cooldownSeconds));
            if (Boolean.TRUE.equals(acquired)) {
                return true;
            }
            log.info("老人一键 SOS 处于冷却窗口内，已忽略 | cooldownSeconds={}", cooldownSeconds);
            throw new BusinessException(ResultCode.SOS_TOO_FREQUENT,
                    "您在 " + cooldownSeconds + " 秒内已发起过求助，已发出的提醒仍然有效");
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            // fail-open：Redis 故障不阻断求助。宁可多投递几条，也不能让老人按了没反应
            log.warn("SOS 频控键写入失败，本次放行（Redis 不可用不应阻断求助） | {}", e.getMessage());
            return false;
        }
    }

    /** 释放冷却键；未写入或 Redis 异常时静默忽略（不能因为清理失败盖掉业务流程） */
    private void releaseRateLimit(String rateKey, boolean rateKeyOwned) {
        if (!rateKeyOwned) {
            return;
        }
        try {
            redisTemplate.delete(rateKey);
        } catch (RuntimeException e) {
            log.warn("SOS 频控键释放失败（不影响业务） | key={} | {}", rateKey, e.getMessage());
        }
    }
}
