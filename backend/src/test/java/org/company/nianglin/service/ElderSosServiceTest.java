package org.company.nianglin.service;

import org.company.nianglin.common.ResultCode;
import org.company.nianglin.constant.BindStatus;
import org.company.nianglin.constant.MessageType;
import org.company.nianglin.constant.OrderStatus;
import org.company.nianglin.constant.RedisKeyConstants;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.entity.ElderProfile;
import org.company.nianglin.entity.FamilyElderRelation;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.CompanionOrderMapper;
import org.company.nianglin.mapper.ElderProfileMapper;
import org.company.nianglin.mapper.FamilyElderRelationMapper;
import org.company.nianglin.security.LoginUser;
import org.company.nianglin.service.impl.ElderSosServiceImpl;
import org.company.nianglin.support.MybatisLambdaCache;
import org.company.nianglin.util.ComplianceCheckUtil;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
    private static final Long FAMILY_A_ID = 501L;
    private static final Long FAMILY_B_ID = 502L;

    @Mock
    private ElderProfileMapper elderProfileMapper;

    @Mock
    private CompanionOrderMapper orderMapper;

    @Mock
    private FamilyElderRelationMapper relationMapper;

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

        elderSosService = new ElderSosServiceImpl(elderProfileMapper, orderMapper, relationMapper,
                messageService, redisTemplate);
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
        given(relationMapper.selectList(any())).willReturn(List.of(familyRelation(FAMILY_A_ID), familyRelation(FAMILY_B_ID)));

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(1, vo.getNotifiedCount());
        assertEquals(2, vo.getNotifiedFamilyCount());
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
    @DisplayName("无在途订单：陪诊员 0 人，但家属仍收到通知（家属是兜底接收人）")
    void triggerSosWithoutActiveOrdersShouldStillNotifyFamily() {
        givenRateWindowAcquired();
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of());
        given(relationMapper.selectList(any())).willReturn(List.of(familyRelation(FAMILY_A_ID)));

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(0, vo.getNotifiedCount());
        assertEquals(1, vo.getNotifiedFamilyCount());
        assertNull(vo.getOrderNo());

        // 无订单时 bizId 必须为 null：不拼一个指向不存在订单的路径
        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageService).send(eq(FAMILY_A_ID), eq(MessageType.ELDER_SOS_FAMILY), isNull(), paramsCaptor.capture());
        assertNull(MessageTemplateUtil.linkUrl(MessageType.ELDER_SOS_FAMILY, null));

        // 文案不能出现「订单 —」这种破折号正文
        String rendered = MessageTemplateUtil.content(MessageType.ELDER_SOS_FAMILY, paramsCaptor.getValue());
        assertTrue(rendered.contains("张*海"));
        assertFalse(rendered.contains("订单"));
        assertFalse(rendered.contains("—"));

        // 家属已收到投递，冷却键应当保留（不能因为陪诊员 0 人就被释放）
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("无在途订单且无绑定家属：彻底无人可通知时释放冷却键")
    void triggerSosWithoutAnyRecipientShouldReleaseRateKey() {
        givenRateWindowAcquired();
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of());
        given(relationMapper.selectList(any())).willReturn(List.of());

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(0, vo.getNotifiedCount());
        assertEquals(0, vo.getNotifiedFamilyCount());
        // 没有投递发生就不该占用冷却窗口，否则老人 60 秒内即使有了新订单也发不出去
        verify(redisTemplate).delete(RedisKeyConstants.sosRate(ELDER_USER_ID));
    }

    @Test
    @DisplayName("同一人既是绑定家属又是该单陪诊员：只收 1 条（ELDER_SOS），不重复发家属版")
    void triggerSosShouldNotDoubleNotifyFamilyWhoIsAlsoCompanion() {
        givenRateWindowAcquired();
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of(inServiceOrder()));
        // 家属列表里混入接单陪诊员，以及一个已解绑（不在查询结果里）的人
        given(relationMapper.selectList(any())).willReturn(List.of(
                familyRelation(COMPANION_ID), familyRelation(FAMILY_A_ID)));

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(1, vo.getNotifiedCount());
        assertEquals(1, vo.getNotifiedFamilyCount());
        verify(messageService, never()).send(eq(COMPANION_ID), eq(MessageType.ELDER_SOS_FAMILY), any(), any());
        verify(messageService).send(eq(FAMILY_A_ID), eq(MessageType.ELDER_SOS_FAMILY), eq(1002L), any());
    }

    @Test
    @DisplayName("SOS 家属侧：有在途订单时家属消息带上订单号，跳转跟诊详情页")
    void triggerSosFamilyMessageShouldCarryOrderNoWhenOrderExists() {
        givenRateWindowAcquired();
        givenElderProfile();
        given(orderMapper.selectList(any())).willReturn(List.of(inServiceOrder()));
        given(relationMapper.selectList(any())).willReturn(List.of(familyRelation(FAMILY_A_ID)));

        elderSosService.triggerSos();

        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageService).send(eq(FAMILY_A_ID), eq(MessageType.ELDER_SOS_FAMILY), eq(1002L), paramsCaptor.capture());

        String rendered = MessageTemplateUtil.content(MessageType.ELDER_SOS_FAMILY, paramsCaptor.getValue());
        assertTrue(rendered.contains("NL202612020002"));
        assertEquals("/family/order/1002", MessageTemplateUtil.linkUrl(MessageType.ELDER_SOS_FAMILY, 1002L));
    }

    @Test
    @DisplayName("家属侧文案不含诊断 / 处置建议，也不替家属决定呼救门槛（红线-1）")
    void triggerSosFamilyTemplateShouldStayCompliant() {
        Map<String, Object> params = new java.util.HashMap<>();
        params.put("elderName", "张*海");
        // 刻意用不含「120」的订单号：否则「文案里不出现 120」这条断言会被订单号误命中
        params.put("orderNo", "NL-ORDER-9999");

        String rendered = MessageTemplateUtil.content(MessageType.ELDER_SOS_FAMILY, params);

        assertNull(ComplianceCheckUtil.firstHit(rendered));
        assertFalse(rendered.contains("120"));
        assertFalse(rendered.contains("诊断"));
        assertFalse(rendered.contains("服用"));
    }

    @Test
    @DisplayName("老人未建档：返回 notifiedCount=0、不查订单、不占用冷却键")
    void triggerSosWithoutProfileShouldReturnZero() {
        when(elderProfileMapper.selectOne(any())).thenReturn(null);

        SosNotifyVO vo = elderSosService.triggerSos();

        assertEquals(0, vo.getNotifiedCount());
        assertEquals(0, vo.getNotifiedFamilyCount());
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

    /** 有效绑定家属关系 */
    private FamilyElderRelation familyRelation(Long familyId) {
        FamilyElderRelation relation = new FamilyElderRelation();
        relation.setElderId(ELDER_PROFILE_ID);
        relation.setFamilyId(familyId);
        relation.setStatus(BindStatus.BOUND.name());
        return relation;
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
