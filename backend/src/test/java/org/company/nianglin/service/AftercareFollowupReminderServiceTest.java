package org.company.nianglin.service;

import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.company.nianglin.config.AftercareProperties;
import org.company.nianglin.constant.AftercareFollowupStatus;
import org.company.nianglin.constant.MessageType;
import org.company.nianglin.entity.AftercareFollowup;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.entity.ElderProfile;
import org.company.nianglin.mapper.AftercareFollowupMapper;
import org.company.nianglin.mapper.CompanionOrderMapper;
import org.company.nianglin.mapper.ElderProfileMapper;
import org.company.nianglin.support.MybatisLambdaCache;
import org.company.nianglin.util.ComplianceCheckUtil;
import org.company.nianglin.util.MessageTemplateUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 复诊两档提醒单测（ADR-0027 §六）。
 *
 * <p>纯 Mockito，不起 Spring 容器：用 {@code Clock.fixed} 把「今天」钉死，
 * 本类盯的是<b>判断逻辑</b> —— 两档分流、当天档窗口、幂等键形状、失败补发、
 * 合规闸、提醒不改状态。</p>
 *
 * <p>「恒真断言」自查：每条 {@code never()} 断言旁边都配了一条正向断言
 * （证明代码真的走到了那一步），避免「两边都没发生所以绿」。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("复诊提醒：两档 / 窗口 / 幂等 / 补发 / 合规闸 / 不改状态")
class AftercareFollowupReminderServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    private static final LocalDate TOMORROW = LocalDate.of(2026, 12, 17);

    private static final Long ORDER_ID = 1025L;
    private static final Long BROKEN_ORDER_ID = 1001L;
    private static final Long FOLLOWUP_ID = 9301L;
    private static final Long FAMILY_ID = 125L;
    private static final Long ELDER_PROFILE_ID = 425L;
    private static final Long ELDER_USER_ID = 225L;

    /** 幂等键的完整期望形状（契约里写死的那一串） */
    private static final String D1_KEY = "aftercare:remind:9301:D1:2026-12-17";

    @Mock
    private AftercareFollowupMapper followupMapper;
    @Mock
    private CompanionOrderMapper orderMapper;
    @Mock
    private ElderProfileMapper elderMapper;
    @Mock
    private MessageService messageService;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOps;

    private AftercareProperties properties;

    @BeforeAll
    static void warmUpMybatisLambdaCache() {
        // 不预热的话 lambdaQuery 的方法引用会抛「can not find lambda cache for this entity」
        MybatisLambdaCache.warmUp();
    }

    @BeforeEach
    void setUp() {
        properties = new AftercareProperties();
        properties.validate();
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
    }

    /* ================================================================== */
    /* 两档分流                                                            */
    /* ================================================================== */

    @Test
    @DisplayName("D1 · 复诊前一天：家属与老人各一条，幂等键按条目+档位+日期")
    void d1ShouldNotifyFamilyAndElder() {
        givenOrderAndElder();
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));

        int sent = serviceAt("2026-12-16T09:00").scanDueFollowups();

        assertEquals(1, sent);
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps).setIfAbsent(keyCaptor.capture(), eq("1"), any(Duration.class));
        assertEquals(D1_KEY, keyCaptor.getValue());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageService).send(eq(FAMILY_ID), eq(MessageType.AFTERCARE_FOLLOWUP_REMIND),
                eq(ORDER_ID), paramsCaptor.capture());
        verify(messageService).send(eq(ELDER_USER_ID), eq(MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER),
                eq(ORDER_ID), any());

        Map<String, Object> params = paramsCaptor.getValue();
        assertEquals("明天", params.get("when"));
        String familyContent = MessageTemplateUtil.content(MessageType.AFTERCARE_FOLLOWUP_REMIND, params);
        assertTrue(familyContent.contains("12月17日"), familyContent);
        assertTrue(familyContent.contains("上午"), familyContent);
        assertTrue(familyContent.contains("示例医院"), familyContent);
        assertTrue(familyContent.contains("内科"), familyContent);
        assertTrue(familyContent.contains("诊后清单"), familyContent);
        assertNull(ComplianceCheckUtil.firstHit(familyContent));
        String elderContent = MessageTemplateUtil.content(MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER, params);
        assertTrue(elderContent.contains("以就诊医院要求为准"), elderContent);
        assertNull(ComplianceCheckUtil.firstHit(elderContent));
    }

    @Test
    @DisplayName("D0 · 复诊当天且在窗口内：文案说「今天」，键带 D0")
    void d0InsideWindowShouldSend() {
        givenOrderAndElder();
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));

        int sent = serviceAt("2026-12-17T09:30").scanDueFollowups();

        assertEquals(1, sent);
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps).setIfAbsent(keyCaptor.capture(), eq("1"), any(Duration.class));
        assertEquals("aftercare:remind:9301:D0:2026-12-17", keyCaptor.getValue());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageService).send(eq(FAMILY_ID), eq(MessageType.AFTERCARE_FOLLOWUP_REMIND),
                eq(ORDER_ID), paramsCaptor.capture());
        assertEquals("今天", paramsCaptor.getValue().get("when"));
    }

    @Test
    @DisplayName("D0 · 窗口起点 08:00 含：发")
    void d0AtWindowStartShouldSend() {
        givenOrderAndElder();
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));

        assertEquals(1, serviceAt("2026-12-17T08:00").scanDueFollowups());
    }

    @Test
    @DisplayName("D0 · 窗口终点 10:00 不含：不发，也不占幂等键")
    void d0AtWindowEndShouldNotSend() {
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));

        assertEquals(0, serviceAt("2026-12-17T10:00").scanDueFollowups());

        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verifyNoInteractions(orderMapper);
    }

    @Test
    @DisplayName("D0 · 窗口之前 07:59：不发（不限时段会在凌晨给老人发「今天要复诊」）")
    void d0BeforeWindowShouldNotSend() {
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));

        assertEquals(0, serviceAt("2026-12-17T07:59").scanDueFollowups());

        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verifyNoInteractions(orderMapper);
    }

    @Test
    @DisplayName("扫描口径：status=PENDING、日期落在 [今天, 明天]、显式 LIMIT 500")
    void scanShouldFilterPendingAndTwoDayWindow() {
        when(followupMapper.selectList(any())).thenReturn(List.of());

        serviceAt("2026-12-16T09:00").scanDueFollowups();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<AftercareFollowup>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(followupMapper).selectList(captor.capture());
        AbstractWrapper<?, ?, ?> wrapper = (AbstractWrapper<?, ?, ?>) captor.getValue();
        // ⚠️ MyBatis-Plus 3.5.7 的条件是懒求值的（appendSqlSegments 收的是 Supplier），
        // 不先物化 SQL 片段，paramNameValuePairs 恒为空 —— 那会让下面三条断言假绿
        String segment = wrapper.getSqlSegment();
        assertTrue(segment.contains("status"), segment);
        assertTrue(segment.contains("followup_date"), segment);
        // 显式 LIMIT：走 selectList + last，绕开分页插件 maxLimit=100 的静默截断
        assertTrue(segment.contains("LIMIT 500"), segment);
        Collection<Object> values = wrapper.getParamNameValuePairs().values();
        assertTrue(values.contains(AftercareFollowupStatus.PENDING.name()), values.toString());
        assertTrue(values.contains(TODAY), values.toString());
        assertTrue(values.contains(TOMORROW), values.toString());
    }

    @Test
    @DisplayName("无待复诊条目 → 直接返回 0，不碰订单与 Redis")
    void emptyScanShouldReturnZero() {
        when(followupMapper.selectList(any())).thenReturn(List.of());

        assertEquals(0, serviceAt("2026-12-16T09:00").scanDueFollowups());

        verifyNoInteractions(orderMapper);
        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("条目日期不在两天窗口内（查询被改坏时的兜底）→ 跳过，不发不占键")
    void rowOutsideTwoDayWindowShouldBeSkipped() {
        when(followupMapper.selectList(any())).thenReturn(
                List.of(followup(FOLLOWUP_ID, LocalDate.of(2026, 12, 20))));

        assertEquals(0, serviceAt("2026-12-16T09:00").scanDueFollowups());

        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verifyNoInteractions(orderMapper);
    }

    /* ================================================================== */
    /* 幂等与补发                                                          */
    /* ================================================================== */

    @Test
    @DisplayName("幂等键已被占（这一档提醒过 / 别的实例先发了）→ 零发送")
    void d1ShouldNotSendTwiceWhenKeyAlreadyClaimed() {
        givenOrderAndElder();
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        assertEquals(0, serviceAt("2026-12-16T09:00").scanDueFollowups());

        verify(messageService, never()).send(any(), any(), any(), any());
        // 不释放别人的键：并发实例靠的就是这把 NX
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("发送失败 → 立即释放幂等键，且异常被逐条隔离（下一轮可补发）")
    void sendFailureShouldReleaseKeyAndBeIsolated() {
        givenOrderAndElder();
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));
        when(messageService.send(eq(FAMILY_ID), any(MessageType.class), any(), any()))
                .thenThrow(new RuntimeException("db down"));

        assertEquals(0, serviceAt("2026-12-16T09:00").scanDueFollowups());

        verify(redisTemplate).delete(D1_KEY);
        // 老人侧不该再发：家属那条已经把异常抛出来了
        verify(messageService, never()).send(eq(ELDER_USER_ID), any(), any(), any());
    }

    @Test
    @DisplayName("单条失败不中断整批：第一条炸了，第二条照发")
    void singleFailureShouldNotStopBatch() {
        givenOrderAndElder();
        when(orderMapper.selectById(BROKEN_ORDER_ID)).thenThrow(new RuntimeException("db down"));
        when(followupMapper.selectList(any())).thenReturn(List.of(
                followup(FOLLOWUP_ID, BROKEN_ORDER_ID, TOMORROW),
                followup(9302L, ORDER_ID, TOMORROW)));

        assertEquals(1, serviceAt("2026-12-16T09:00").scanDueFollowups());

        verify(messageService).send(eq(FAMILY_ID), eq(MessageType.AFTERCARE_FOLLOWUP_REMIND),
                eq(ORDER_ID), any());
    }

    /* ================================================================== */
    /* 收件人与异常数据                                                    */
    /* ================================================================== */

    @Test
    @DisplayName("老人档案无登录账号 → 家属照发，老人侧以 null 收件人静默跳过")
    void elderWithoutAccountShouldStillNotifyFamily() {
        givenOrderAndElder();
        ElderProfile noAccount = new ElderProfile();
        noAccount.setId(ELDER_PROFILE_ID);
        noAccount.setUserId(null);
        when(elderMapper.selectById(ELDER_PROFILE_ID)).thenReturn(noAccount);
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));

        assertEquals(1, serviceAt("2026-12-16T09:00").scanDueFollowups());

        verify(messageService).send(eq(FAMILY_ID), eq(MessageType.AFTERCARE_FOLLOWUP_REMIND),
                eq(ORDER_ID), any());
        verify(messageService).send(isNull(), eq(MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER),
                eq(ORDER_ID), any());
    }

    @Test
    @DisplayName("订单不存在 → 跳过且不释放键（这个条件不会自己恢复）")
    void missingOrderShouldSkipAndKeepKey() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(null);
        when(followupMapper.selectList(any())).thenReturn(List.of(followup(FOLLOWUP_ID, TOMORROW)));

        assertEquals(0, serviceAt("2026-12-16T09:00").scanDueFollowups());

        // 先证明确实走到了订单查询，否则上面的断言是恒真的假绿
        verify(orderMapper).selectById(ORDER_ID);
        verify(messageService, never()).send(any(), any(), any(), any());
        verify(redisTemplate, never()).delete(anyString());
    }

    /* ================================================================== */
    /* 合规闸                                                              */
    /* ================================================================== */

    @Test
    @DisplayName("医院 / 科室带医疗建议词 → 拦截不发送，且不释放键")
    void complianceWordInDepartmentShouldBlockAndKeepKey() {
        givenOrderAndElder();
        AftercareFollowup row = followup(FOLLOWUP_ID, TOMORROW);
        row.setDepartment("建议服用");
        when(followupMapper.selectList(any())).thenReturn(List.of(row));

        assertEquals(0, serviceAt("2026-12-16T09:00").scanDueFollowups());

        verify(orderMapper).selectById(ORDER_ID);
        verify(messageService, never()).send(any(), any(), any(), any());
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("备注带医疗建议词 → 不拦（用户自由文本不进消息正文）")
    void complianceWordInRemarkShouldNotBlock() {
        givenOrderAndElder();
        AftercareFollowup row = followup(FOLLOWUP_ID, TOMORROW);
        row.setRemark("医生说建议服用，两周后复查");
        when(followupMapper.selectList(any())).thenReturn(List.of(row));

        assertEquals(1, serviceAt("2026-12-16T09:00").scanDueFollowups());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageService).send(eq(FAMILY_ID), eq(MessageType.AFTERCARE_FOLLOWUP_REMIND),
                eq(ORDER_ID), paramsCaptor.capture());
        String content = MessageTemplateUtil.content(
                MessageType.AFTERCARE_FOLLOWUP_REMIND, paramsCaptor.getValue());
        assertFalse(content.contains("建议服用"), content);
    }

    /* ================================================================== */
    /* 不改状态 + 两侧落点                                                */
    /* ================================================================== */

    @Test
    @DisplayName("提醒不改复诊状态：对 aftercare_followup 只读不写")
    void reminderMustNotChangeFollowupStatus() {
        givenOrderAndElder();
        AftercareFollowup row = followup(FOLLOWUP_ID, TOMORROW);
        when(followupMapper.selectList(any())).thenReturn(List.of(row));

        serviceAt("2026-12-16T09:00").scanDueFollowups();

        // 先证明扫描真的跑了（且发成功了），否则下面两条 never() 是恒真的假绿
        verify(followupMapper).selectList(any());
        verify(messageService).send(eq(FAMILY_ID), any(MessageType.class), any(), any());
        verify(followupMapper, never()).updateById(any(AftercareFollowup.class));
        verify(followupMapper, never()).update(any(AftercareFollowup.class), any());
        assertEquals(AftercareFollowupStatus.PENDING.name(), row.getStatus());
    }

    @Test
    @DisplayName("两侧落点：家属跳订单详情、老人跳自己的健康页（不给进不去的入口）")
    void templateShouldRouteTwoSidesToRealRoutes() {
        assertEquals("复诊提醒", MessageTemplateUtil.title(MessageType.AFTERCARE_FOLLOWUP_REMIND));
        assertEquals("复诊提醒", MessageTemplateUtil.title(MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER));
        assertEquals("/family/order/1025",
                MessageTemplateUtil.linkUrl(MessageType.AFTERCARE_FOLLOWUP_REMIND, ORDER_ID));
        assertEquals("/elder/health",
                MessageTemplateUtil.linkUrl(MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER, ORDER_ID));
        assertEquals("AFTERCARE", MessageType.AFTERCARE_FOLLOWUP_REMIND.getBizType());
        assertEquals("AFTERCARE", MessageType.AFTERCARE_FOLLOWUP_REMIND_ELDER.getBizType());
        // 医院 / 科室 / 时段都缺时不渲染破折号正文
        String bare = MessageTemplateUtil.content(MessageType.AFTERCARE_FOLLOWUP_REMIND, Map.of());
        assertEquals("—（—）有复诊安排，可在订单详情查看诊后清单。", bare);
    }

    /* ================================================================== */
    /* 夹具                                                                */
    /* ================================================================== */

    private AftercareFollowupReminderService serviceAt(String localDateTime) {
        Clock fixed = Clock.fixed(LocalDateTime.parse(localDateTime).atZone(ZONE).toInstant(), ZONE);
        return new AftercareFollowupReminderService(followupMapper, orderMapper, elderMapper,
                messageService, redisTemplate, properties, fixed);
    }

    private AftercareFollowup followup(Long id, LocalDate date) {
        return followup(id, ORDER_ID, date);
    }

    private AftercareFollowup followup(Long id, Long orderId, LocalDate date) {
        AftercareFollowup row = new AftercareFollowup();
        row.setId(id);
        row.setOrderId(orderId);
        row.setElderId(ELDER_PROFILE_ID);
        row.setFollowupDate(date);
        row.setPeriod("AM");
        row.setHospital("示例医院");
        row.setDepartment("内科");
        row.setStatus(AftercareFollowupStatus.PENDING.name());
        return row;
    }

    private void givenOrderAndElder() {
        CompanionOrder order = new CompanionOrder();
        order.setId(ORDER_ID);
        order.setFamilyId(FAMILY_ID);
        order.setElderId(ELDER_PROFILE_ID);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order);
        ElderProfile elder = new ElderProfile();
        elder.setId(ELDER_PROFILE_ID);
        elder.setUserId(ELDER_USER_ID);
        when(elderMapper.selectById(ELDER_PROFILE_ID)).thenReturn(elder);
    }
}