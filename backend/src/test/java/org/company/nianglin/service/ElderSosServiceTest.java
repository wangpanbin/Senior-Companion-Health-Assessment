package org.company.nianglin.service;

import org.company.nianglin.common.ResultCode;
import org.company.nianglin.constant.MessageType;
import org.company.nianglin.constant.OrderStatus;
import org.company.nianglin.constant.RedisKeyConstants;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.entity.ElderProfile;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.CompanionOrderMapper;
import org.company.nianglin.mapper.ElderProfileMapper;
import org.company.nianglin.security.LoginUser;
import org.company.nianglin.service.impl.ElderSosServiceImpl;
import org.company.nianglin.support.MybatisLambdaCache;
import org.company.nianglin.util.MessageTemplateUtil;
import org.company.nianglin.vo.SosNotifyVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("老人一键 SOS 通知服务单元测试")
class ElderSosServiceTest {

    private static final Long ELDER_USER_ID = 201L;
    private static final Long ELDER_PROFILE_ID = 401L;
    private static final Long COMPANION_ID = 301L;

    @Mock
    private ElderProfileMapper elderProfileMapper;

    @Mock
    private CompanionOrderMapper orderMapper;

    @Mock
    private MessageService messageService;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private ElderSosServiceImpl elderSosService;

    @BeforeEach
    void setUp() {
        MybatisLambdaCache.warmUp();

        LoginUser elderUser = new LoginUser(ELDER_USER_ID, "elder_zhang", RoleConstants.ELDER, 1, "jti-sos-test", 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(elderUser, null, List.of()));

        elderSosService = new ElderSosServiceImpl(elderProfileMapper, orderMapper, messageService, redisTemplate);
        // 与 application.yml 的 nianglin.sos.cooldown-seconds 默认值保持一致
        ReflectionTestUtils.setField(elderSosService, "cooldownSeconds", 60L);
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    /* ==================== 投递口径 ==================== */

    @Test
    @DisplayName("有在途订单：优先按 IN_SERVICE 通知陪诊员、姓名脱敏、同陪诊员去重")
    @SuppressWarnings("unchecked")
    void triggerSosShouldNotifyActiveCompanionsWithMaskAndDedup() {
        givenRateWindowAcquired();
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of(acceptedOrder(), inServiceOrder()));

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(1, vo.getNotifiedCount());
        assertEquals("NL202612020002", vo.getOrderNo());
        assertNotNull(vo.getTriggeredAt());

        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageService).send(eq(COMPANION_ID), eq(MessageType.ELDER_SOS), eq(1002L), paramsCaptor.capture());

        Map<String, Object> sentParams = paramsCaptor.getValue();
        assertEquals("张*海", sentParams.get("elderName"));
        assertEquals("NL202612020002", sentParams.get("orderNo"));

        String rendered = MessageTemplateUtil.content(MessageType.ELDER_SOS, sentParams);
        assertTrue(rendered.contains("张*海"));
        assertTrue(rendered.contains("NL202612020002"));
        assertEquals("/companion/execute/1002", MessageTemplateUtil.linkUrl(MessageType.ELDER_SOS, 1002L));
    }

    @Test
    @DisplayName("无在途订单：返回 notifiedCount=0、不发送站内信、并释放冷却键")
    void triggerSosWithoutActiveOrdersShouldReturnZeroAndReleaseRateKey() {
        givenRateWindowAcquired();
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of());

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(0, vo.getNotifiedCount());
        assertNull(vo.getOrderNo());
        verify(messageService, never()).send(any(), any(), any(), any());
        // 没有投递发生就不该占用冷却窗口，否则老人 60 秒内有新订单也发不出去
        verify(redisTemplate).delete(RedisKeyConstants.sosRate(ELDER_USER_ID));
    }

    @Test
    @DisplayName("老人未建档：返回 notifiedCount=0、不查订单、不占用冷却键")
    void triggerSosWithoutProfileShouldReturnZero() {
        when(elderProfileMapper.selectOne(any())).thenReturn(null);

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(0, vo.getNotifiedCount());
        assertNull(vo.getOrderNo());
        verify(orderMapper, never()).selectList(any());
        verify(messageService, never()).send(any(), any(), any(), any());
        // 未建档分支在频控之前返回，不应写也不应删冷却键
        verify(redisTemplate, never()).delete(anyString());
    }

    /* ==================== 频控（v1.7.1） ==================== */

    @Test
    @DisplayName("冷却窗口内重复请求：回 7010，且不新增站内信")
    void triggerSosShouldRejectWithinCooldownWindow() {
        givenElderProfile();
        given(valueOperations.setIfAbsent(eq(RedisKeyConstants.sosRate(ELDER_USER_ID)), eq("1"), any(Duration.class)))
                .willReturn(false);
        given(redisTemplate.opsForValue()).willReturn(valueOperations);

        BusinessException e = assertThrows(BusinessException.class, () -> elderSosService.triggerSos());

        assertEquals(ResultCode.SOS_TOO_FREQUENT.getCode(), e.getCode());
        assertEquals(7010, e.getCode());
        verify(orderMapper, never()).selectList(any());
        verify(messageService, never()).send(any(), any(), any(), any());
    }

    @Test
    @DisplayName("投递过程中抛异常：释放冷却键，不让老人在窗口内彻底失去求助能力")
    void triggerSosShouldReleaseRateKeyWhenDeliveryFails() {
        givenRateWindowAcquired();
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of(inServiceOrder()));
        given(messageService.send(any(), any(), any(), any())).willThrow(new IllegalStateException("db down"));

        assertThrows(IllegalStateException.class, () -> elderSosService.triggerSos());

        verify(redisTemplate).delete(RedisKeyConstants.sosRate(ELDER_USER_ID));
    }

    @Test
    @DisplayName("Redis 不可用：fail-open 放行求助，不因缓存故障阻断求助通道")
    void triggerSosShouldFailOpenWhenRedisIsUnavailable() {
        given(redisTemplate.opsForValue()).willThrow(new IllegalStateException("redis down"));
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of(inServiceOrder()));

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(1, vo.getNotifiedCount());
        verify(messageService).send(eq(COMPANION_ID), eq(MessageType.ELDER_SOS), eq(1002L), any());
        // 没抢到键就不该删（删不存在 / 别人的键属于越界）
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("cooldown-seconds<=0：显式关掉冷却，既不写键也不拒绝")
    void triggerSosShouldSkipRateLimitWhenCooldownDisabled() {
        ReflectionTestUtils.setField(elderSosService, "cooldownSeconds", 0L);
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of(inServiceOrder()));

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(1, vo.getNotifiedCount());
        verify(redisTemplate, never()).opsForValue();
        verify(redisTemplate, never()).delete(anyString());
    }

    /* ==================== 夹具 ==================== */

    private void givenRateWindowAcquired() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.setIfAbsent(eq(RedisKeyConstants.sosRate(ELDER_USER_ID)), eq("1"), any(Duration.class)))
                .willReturn(true);
    }

    private void givenElderProfile() {
        ElderProfile profile = new ElderProfile();
        profile.setId(ELDER_PROFILE_ID);
        profile.setUserId(ELDER_USER_ID);
        profile.setName("张德海");
        given(elderProfileMapper.selectOne(any())).willReturn(profile);
    }

    /** 已接单，就诊时间更晚：排序在服务中之后 */
    private CompanionOrder acceptedOrder() {
        CompanionOrder order = new CompanionOrder();
        order.setId(1001L);
        order.setOrderNo("NL202612020001");
        order.setCompanionId(COMPANION_ID);
        order.setStatus(OrderStatus.ACCEPTED.name());
        order.setVisitTime(LocalDateTime.of(2026, 12, 2, 14, 0));
        return order;
    }

    /** 服务中，与 acceptedOrder 同一陪诊员：验证去重 + IN_SERVICE 优先 */
    private CompanionOrder inServiceOrder() {
        CompanionOrder order = new CompanionOrder();
        order.setId(1002L);
        order.setOrderNo("NL202612020002");
        order.setCompanionId(COMPANION_ID);
        order.setStatus(OrderStatus.IN_SERVICE.name());
        order.setVisitTime(LocalDateTime.of(2026, 12, 2, 10, 0));
        return order;
    }
}
