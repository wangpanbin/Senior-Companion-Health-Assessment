package org.company.nianglin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.company.nianglin.common.PageResult;
import org.company.nianglin.common.ResultCode;
import org.company.nianglin.constant.AftercareAdviceType;
import org.company.nianglin.constant.DosageForm;
import org.company.nianglin.constant.MealRelation;
import org.company.nianglin.constant.MedicationPlanStatus;
import org.company.nianglin.constant.MedicationTaskStatus;
import org.company.nianglin.constant.OperationParam;
import org.company.nianglin.constant.OrderStatus;
import org.company.nianglin.constant.RedisKeyConstants;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.dto.MedicationCalendarQuery;
import org.company.nianglin.dto.MedicationPlanCreateDTO;
import org.company.nianglin.dto.MedicationPlanDraftFromOrderDTO;
import org.company.nianglin.dto.MedicationPlanQuery;
import org.company.nianglin.dto.MedicationPlanUpdateDTO;
import org.company.nianglin.dto.MedicationTaskConfirmDTO;
import org.company.nianglin.dto.MedicineQuery;
import org.company.nianglin.entity.AftercareAdvice;
import org.company.nianglin.entity.CompanionOrder;
import org.company.nianglin.entity.ElderProfile;
import org.company.nianglin.entity.MedicationPlan;
import org.company.nianglin.entity.MedicationTask;
import org.company.nianglin.entity.MedicineDict;
import org.company.nianglin.entity.SysUser;
import org.company.nianglin.exception.BusinessException;
import org.company.nianglin.mapper.AftercareAdviceMapper;
import org.company.nianglin.mapper.CompanionOrderMapper;
import org.company.nianglin.mapper.ElderProfileMapper;
import org.company.nianglin.mapper.MedicationPlanMapper;
import org.company.nianglin.mapper.MedicationTaskMapper;
import org.company.nianglin.mapper.MedicineDictMapper;
import org.company.nianglin.mapper.SysUserMapper;
import org.company.nianglin.security.LoginUser;
import org.company.nianglin.security.SecurityUtils;
import org.company.nianglin.service.ElderService;
import org.company.nianglin.service.MedicationService;
import org.company.nianglin.service.OperationParamService;
import org.company.nianglin.service.OrderService;
import org.company.nianglin.service.sms.SmsReminderService;
import org.company.nianglin.service.support.medication.ReminderDispatcher;
import org.company.nianglin.service.support.medication.ReminderLevelPolicy;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.company.nianglin.util.ComplianceCheckUtil;
import org.company.nianglin.util.MessageTemplateUtil;
import org.company.nianglin.vo.MedicationCalendarVO;
import org.company.nianglin.vo.MedicationConfirmVO;
import org.company.nianglin.vo.MedicationPlanDraftVO;
import org.company.nianglin.vo.MedicationPlanIdVO;
import org.company.nianglin.vo.MedicationPlanVO;
import org.company.nianglin.vo.MedicationTaskVO;
import org.company.nianglin.vo.MedicineVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 用药管理服务实现。
 *
 * @author 银龄伴诊团队
 * @since M6
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MedicationServiceImpl implements MedicationService {

    /** 时间点入参格式：{@code HH:mm} */
    private static final DateTimeFormatter TIME_POINT_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    /** 判断「今天」时的时区口径与 {@code LocalDate.now()} 一致 */
    private static final TypeReference<List<String>> TIME_POINTS_TYPE = new TypeReference<>() {
    };

    /** 订单转草稿的判重窗口（分钟）：窗口内同一订单只允许生成一次草稿 */
    private static final int DRAFT_TTL_MINUTES = 30;

    /** 单轮任务生成唯一键冲突告警阈值（收口 B · P1-5：静默吞改为可观测） */
    private static final int DUPLICATE_CONFLICT_ALERT_THRESHOLD = 5;

    private final MedicineDictMapper medicineMapper;
    private final MedicationPlanMapper planMapper;
    private final MedicationTaskMapper taskMapper;
    private final ElderProfileMapper elderMapper;
    private final CompanionOrderMapper orderMapper;
    private final SysUserMapper sysUserMapper;

    /** 归属校验复用 M3 的实现，绝不另写一套 */
    private final ElderService elderService;

    /**
     * 漏服提醒触达策略（V4 · E1a）：默认站内信实现，触达家属 + 当天在途订单的陪诊员。
     * 渠道细节（文案渲染 / 合规闸 / 失败隔离）都在实现内，本类只负责「判漏服」。
     */
    private final ReminderDispatcher reminderDispatcher;

    private final ObjectMapper objectMapper;

    /**
     * 订单归属校验复用 M4 的 {@code requireInvolved}，绝不另写一套。
     *
     * <p>依赖方向是 {@code MedicationServiceImpl → OrderService}；
     * {@code OrderServiceImpl} 不依赖本类（其依赖图只到 MessageService / 履约 / 匹配），
     * 因此不会构成构造器循环依赖。</p>
     */
    private final OrderService orderService;

    /** 订单转草稿的「一单一转」判重标记 */
    private final StringRedisTemplate stringRedisTemplate;

    /** 删除 / 停用用药计划时，同步作废这些任务下未发送的短信回执 */
    private final SmsReminderService smsReminderService;

    /**
     * 诊后清单线索（ADR-0027 §十「清单优先、小结兜底」）。
     *
     * <p>只读：用药类医嘱要点作为转草稿的预填线索，本类不写任何清单数据。</p>
     */
    private final AftercareAdviceMapper aftercareAdviceMapper;

    /**
     * 运营参数服务（V4 · P2-3）。
     *
     * <p>用可选注入而不是构造器参数，是为了让既有纯 Mockito 单测继续按原构造器装配：
     * 单测里该字段为 {@code null}，回落下面的 {@code @Value} 默认值；
     * 生产环境由 Spring 注入，读取点热生效。</p>
     */
    @Autowired(required = false)
    private OperationParamService operationParamService;

    /** 超过计划时间多少分钟仍未确认即判定漏服（字典缺失 / 读取失败时的默认值） */
    @Value("${nianglin.medication.missed-threshold-minutes:60}")
    private int missThresholdMinutes;

    /** 单次漏服扫描最多处理多少条，避免积压时一次拉爆内存 */
    @Value("${nianglin.medication.miss-scan-batch:200}")
    private int missScanBatch;

    /** 服药日历允许的最大区间天数 */
    @Value("${nianglin.medication.max-calendar-days:31}")
    private int maxCalendarDays;

    /** 当天生成时点允许的宽容窗口（分钟）：建计划本身要花时间，卡在整点不该被判已过 */
    @Value("${nianglin.medication.generate-grace-minutes:1}")
    private int generateGraceMinutes = 1;

    /** 漏服升级扫描的时间下界（天）：只升级最近 N 天的漏服（收口 B · P2-1） */
    @Value("${nianglin.medication.escalation-floor-days:30}")
    private int escalationFloorDays = 30;

    /**
     * 「今天」的时间缝（收口 B · P1-4）。
     *
     * <p>只抽这两个方法而不是全局注入 {@code Clock}：本类大量 {@code LocalDateTime.now()}，
     * 全局改时钟影响面远超本单；{@code protected} 让单测用 {@code spy} 覆盖即可。</p>
     */
    protected LocalDate today() {
        return LocalDate.now();
    }

    /** 当前时刻的时间缝，供漏服扫描与「是否已过」共用 */
    protected LocalDateTime now() {
        return LocalDateTime.now();
    }

    /** 该时点是否已经过去（含宽容窗口）；只对「今天」的生成生效 */
    protected boolean isPast(LocalDateTime planTime) {
        return planTime.isBefore(now().plusMinutes(generateGraceMinutes));
    }

    /* ================================================================== */
    /* 1. 药品字典                                                         */
    /* ================================================================== */

    @Override
    public PageResult<MedicineVO> dictPage(MedicineQuery query) {
        LambdaQueryWrapper<MedicineDict> wrapper = Wrappers.<MedicineDict>lambdaQuery();

        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(w -> w.like(MedicineDict::getName, keyword)
                    .or().like(MedicineDict::getTradeName, keyword));
        }
        if (StringUtils.hasText(query.getDosageForm())) {
            // 取值非法直接抛错而不是返回空列表：返回空会让前端以为「这种剂型没有药」，
            // 而真实原因是参数拼错了
            DosageForm form = DosageForm.of(query.getDosageForm().trim());
            if (form == null) {
                throw new BusinessException(ResultCode.PARAM_ERROR, "剂型取值不合法");
            }
            wrapper.eq(MedicineDict::getDosageForm, form.name());
        }
        // 常用药置顶，其余按 ID 稳定排序 —— 不加第二排序键时同一批数据在分页间可能重排
        wrapper.orderByDesc(MedicineDict::getIsCommon).orderByAsc(MedicineDict::getId);

        Page<MedicineDict> page = medicineMapper.selectPage(query.toMpPage(), wrapper);
        return PageResult.of(page, MedicineVO::ofList);
    }

    @Override
    public MedicineVO dictDetail(Long medicineId) {
        MedicineDict medicine = medicineMapper.selectById(medicineId);
        if (medicine == null) {
            throw new BusinessException(ResultCode.MEDICINE_NOT_FOUND);
        }
        return MedicineVO.ofDetail(medicine);
    }

    /* ================================================================== */
    /* 2. 用药计划                                                         */
    /* ================================================================== */

    @Override
    public PageResult<MedicationPlanVO> planPage(MedicationPlanQuery query) {
        ElderProfile elder = requireElderAccess(query.getElderId());

        LambdaQueryWrapper<MedicationPlan> wrapper = Wrappers.<MedicationPlan>lambdaQuery()
                .eq(MedicationPlan::getElderId, query.getElderId());

        if (StringUtils.hasText(query.getStatus())) {
            MedicationPlanStatus status = MedicationPlanStatus.of(query.getStatus().trim());
            if (status == null) {
                throw new BusinessException(ResultCode.PARAM_ERROR, "计划状态取值不合法");
            }
            wrapper.eq(MedicationPlan::getStatus, status.name());
        }
        wrapper.orderByDesc(MedicationPlan::getCreateTime).orderByDesc(MedicationPlan::getId);

        Page<MedicationPlan> page = planMapper.selectPage(query.toMpPage(), wrapper);
        // 老人姓名在整页里是同一个值，只取一次，避免 N 次查库
        String elderName = elder.getName();
        List<MedicationPlanVO> records = page.getRecords().stream()
                .map(plan -> MedicationPlanVO.of(plan, elderName, parseTimePoints(plan.getTimePoints())))
                .toList();
        return PageResult.of(page, records);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MedicationPlanIdVO createPlan(MedicationPlanCreateDTO dto) {
        LoginUser me = SecurityUtils.currentUser();

        // 写路径同样要过归属校验：控制器上的 hasRole('FAMILY') 只说明「你是家属」，
        // 说明不了「这个老人是你绑定的」
        ElderProfile elder = elderService.requireAccessible(dto.getElderId());

        MedicineDict medicine = medicineMapper.selectById(dto.getMedicineId());
        if (medicine == null) {
            throw new BusinessException(ResultCode.MEDICINE_NOT_FOUND);
        }

        List<String> timePoints = normalizeTimePoints(dto.getTimePoints(), dto.getFrequency());
        LocalDate startDate = parseDate(dto.getStartDate(), "startDate");
        LocalDate endDate = parseDate(dto.getEndDate(), "endDate");
        assertDateRange(startDate, endDate);
        String mealRelation = requireMealRelation(dto.getMealRelation());

        MedicationPlan plan = new MedicationPlan();
        plan.setElderId(dto.getElderId());
        plan.setMedicineId(medicine.getId());
        plan.setMedicineName(medicine.getName());
        plan.setDosage(dto.getDosage().trim());
        plan.setFrequency(dto.getFrequency());
        plan.setTimePoints(writeTimePoints(timePoints));
        plan.setStartDate(startDate);
        plan.setEndDate(endDate);
        plan.setMealRelation(mealRelation);
        plan.setStatus(MedicationPlanStatus.ACTIVE.name());
        plan.setRemark(trimToNull(dto.getRemark()));
        plan.setCreatedBy(me.userId());
        planMapper.insert(plan);

        // 文档要求「新增后不需要立即生成历史任务，只生成从今天起的任务」。
        // 这里把「今天」这一步即时做掉：否则家属刚建完计划，
        // 今日待服里空空如也，要等到明天 07:00 的定时任务看起来才生效，
        // 而实际上老人今天确实该吃药。
        LocalDate today = today();
        if (covers(plan, today)) {
            generateTasksForPlan(plan, today);
        }

        log.info("用药计划已创建 | planId={} | elderId={} | medicineId={} | operator={}",
                plan.getId(), dto.getElderId(), medicine.getId(), me.userId());
        // 收口 B · P1-4：把「今天从哪个时点开始」直接告诉前端，
        // 家属不必对着空日历猜「我 21:00 建的计划今天还吃不吃」
        return new MedicationPlanIdVO()
                .setPlanId(plan.getId())
                .setEffectiveFrom(firstEffectiveTimePointToday(plan));
    }

    /**
     * 今天的首个生效时点（收口 B · P1-4）。
     *
     * <p>计划覆盖今天时，取第一个「未过」（含 {@code generate-grace-minutes} 宽容）的
     * 时间点；计划不含今天、或当天时点已全部过完时为 {@code null} ——
     * 前端据此提示「今天的 08:00 已过，从 20:00 开始」或「明天开始生效」。
     * 与 {@link #generateTasksForPlan} 的跳过判定走同一个 {@link #isPast}，两边不会各说各话。</p>
     */
    private LocalDateTime firstEffectiveTimePointToday(MedicationPlan plan) {
        LocalDate today = today();
        if (!covers(plan, today)) {
            return null;
        }
        for (String point : parseTimePoints(plan.getTimePoints())) {
            LocalDateTime planTime = today.atTime(LocalTime.parse(point, TIME_POINT_FORMAT));
            if (!isPast(planTime)) {
                return planTime;
            }
        }
        return null;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePlan(Long planId, MedicationPlanUpdateDTO dto) {
        LoginUser me = SecurityUtils.currentUser();
        MedicationPlan plan = requirePlan(planId);
        elderService.requireAccessible(plan.getElderId());

        MedicationPlan patch = new MedicationPlan();

        if (dto.getMedicineId() != null) {
            MedicineDict medicine = medicineMapper.selectById(dto.getMedicineId());
            if (medicine == null) {
                throw new BusinessException(ResultCode.MEDICINE_NOT_FOUND);
            }
            patch.setMedicineId(medicine.getId());
            // 药品名是快照字段，换药必须同步换掉，否则列表上显示的药名与 medicineId 不符
            patch.setMedicineName(medicine.getName());
        }
        if (dto.getDosage() != null) {
            patch.setDosage(dto.getDosage().trim());
        }
        if (dto.getMealRelation() != null) {
            patch.setMealRelation(requireMealRelation(dto.getMealRelation()));
        }

        // frequency 与 timePoints 是一对约束，不能各改各的：
        // 只改次数会让「每日 2 次」下挂着 1 个时间点，日历上每天少一次服药记录
        Integer frequency = dto.getFrequency() != null ? dto.getFrequency() : plan.getFrequency();
        List<String> timePoints;
        if (dto.getTimePoints() != null) {
            timePoints = normalizeTimePoints(dto.getTimePoints(), frequency);
        } else {
            timePoints = parseTimePoints(plan.getTimePoints());
            if (frequency != null && timePoints.size() != frequency) {
                throw new BusinessException(ResultCode.PARAM_ERROR,
                        "修改每日次数时必须同时提供与之数量一致的时间点");
            }
        }
        patch.setFrequency(frequency);
        patch.setTimePoints(writeTimePoints(timePoints));

        LocalDate startDate = dto.getStartDate() == null
                ? plan.getStartDate()
                : parseDate(dto.getStartDate(), "startDate");
        // null = 不修改；空串 = 改为长期（清空结束日期）。两者必须区分开
        LocalDate endDate;
        if (dto.getEndDate() == null) {
            endDate = plan.getEndDate();
        } else if (!StringUtils.hasText(dto.getEndDate())) {
            endDate = null;
        } else {
            endDate = parseDate(dto.getEndDate(), "endDate");
        }
        assertDateRange(startDate, endDate);
        patch.setStartDate(startDate);
        patch.setEndDate(endDate);

        if (dto.getRemark() != null) {
            patch.setRemark(trimToNull(dto.getRemark()));
        }

        // 局部更新用 update(null, wrapper).set(...)：
        // updateById 会把实体里所有 null 字段一起写进去，
        // 于是「只想改备注」的请求会把剂量、时间点全清空
        applyPatch(planId, plan, patch);

        // 收口 B · P1-4：同事务重算当天未到点的任务。
        // 已过时点（含 TAKEN / MISSED）是历史事实，绝不删除。
        rebuildTodayPendingTasks(effectivePlan(plan, patch));

        log.info("用药计划已修改 | planId={} | operator={}", planId, me.userId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void disablePlan(Long planId) {
        LoginUser me = SecurityUtils.currentUser();
        MedicationPlan plan = requirePlan(planId);
        elderService.requireAccessible(plan.getElderId());

        if (MedicationPlanStatus.DISABLED.name().equals(plan.getStatus())) {
            // 停用是幂等操作：重复点「停用」不该报错，前端可能因为网络重试
            log.info("用药计划已处于停用状态，忽略重复请求 | planId={}", planId);
            return;
        }

        planMapper.update(null, Wrappers.<MedicationPlan>lambdaUpdate()
                .eq(MedicationPlan::getId, planId)
                .eq(MedicationPlan::getStatus, MedicationPlanStatus.ACTIVE.name())
                .set(MedicationPlan::getStatus, MedicationPlanStatus.DISABLED.name()));

        // 「已生成的未确认任务标记为失效」：这里把「还没到点的」删掉，
        // 而不是把它们标成漏服。
        //
        // 因为漏服率是家属和答辩都会看的指标：计划停用之后本来就不该再吃药，
        // 把停用后的日子算成漏服，等于用系统的账错误地指责家属。
        // 至于已经过了时间点、确实没吃的那些任务，保持 PENDING 不动，
        // 让漏服扫描按统一规则把它们判为漏服 —— 那才是事实。
        LocalDateTime cutoff = LocalDateTime.now();
        List<Long> futureTaskIds = taskMapper.selectList(Wrappers.<MedicationTask>lambdaQuery()
                        .select(MedicationTask::getId)
                        .eq(MedicationTask::getPlanId, planId)
                        .eq(MedicationTask::getStatus, MedicationTaskStatus.PENDING.name())
                        .gt(MedicationTask::getPlanTime, cutoff))
                .stream()
                .map(MedicationTask::getId)
                .toList();

        // 先保留既有的软删语义（下一行物理删除会把这些行彻底清掉），
        // 再按收口 B · P1-5 方案 2 物理删除未来 PENDING 任务：
        // @TableLogic 对先查后插护栏不可见，软删行仍占 uk_plan_time，
        // 重新启用时必然撞唯一键并被静默吞掉（那种失败没有任何错误码）。
        taskMapper.delete(Wrappers.<MedicationTask>lambdaQuery()
                .eq(MedicationTask::getPlanId, planId)
                .eq(MedicationTask::getStatus, MedicationTaskStatus.PENDING.name())
                .gt(MedicationTask::getPlanTime, cutoff));
        int removed = taskMapper.deleteFuturePendingPhysically(planId, cutoff);

        // 回执与任务同生共死：任务删了，未发送的短信也必须作废。
        // 否则这些孤儿回执会继续占用家属当日频控额度，导致后续真正需要提醒的任务被静默跳过。
        int voided = smsReminderService.voidUnsentForTasks(futureTaskIds, "plan-disabled");

        log.info("用药计划已停用 | planId={} | 清理未到期任务={} 条 | 作废未发送回执={} 条 | operator={}",
                planId, removed, voided, me.userId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void enablePlan(Long planId) {
        LoginUser me = SecurityUtils.currentUser();
        MedicationPlan plan = requirePlan(planId);
        elderService.requireAccessible(plan.getElderId());

        // 幂等：已启用（ACTIVE）的计划不重复重建，否则会删掉用户刚确认过的未来任务
        if (!MedicationPlanStatus.DISABLED.name().equals(plan.getStatus())) {
            log.info("用药计划已处于启用状态，忽略重复请求 | planId={}", planId);
            return;
        }

        int rows = planMapper.update(null, Wrappers.<MedicationPlan>lambdaUpdate()
                .eq(MedicationPlan::getId, planId)
                .eq(MedicationPlan::getStatus, MedicationPlanStatus.DISABLED.name())
                .set(MedicationPlan::getStatus, MedicationPlanStatus.ACTIVE.name()));
        if (rows == 0) {
            // 并发下另一个请求已经启用：同样幂等返回，不重建
            log.info("用药计划已被其它请求启用，跳过重复重建 | planId={}", planId);
            return;
        }

        // 复用 P1-4 建立的同一份重建逻辑（删未来 PENDING + 按新计划补生成）
        plan.setStatus(MedicationPlanStatus.ACTIVE.name());
        rebuildTodayPendingTasks(plan);
        log.info("用药计划已重新启用 | planId={} | operator={}", planId, me.userId());
    }

    @Override
    public MedicationPlanDraftVO buildDraftFromOrder(Long orderId, MedicationPlanDraftFromOrderDTO dto) {
        LoginUser me = SecurityUtils.currentUser();

        // 1) 先走 M4 的参与方判定（非相关方 3004），再收紧到「下单家属本人」
        CompanionOrder order = orderService.requireInvolved(orderId);
        if (!me.userId().equals(order.getFamilyId())) {
            throw new BusinessException(ResultCode.ORDER_NO_PERMISSION,
                    "只有下单家属本人可以转入用药计划");
        }

        // 2) 已完成（COMPLETED）或已评价（REVIEWED）且填写了服务小结的订单才可转入。
        //    评价后家属仍常需要补建用药计划，因此 V4 起放开 REVIEWED；CANCELLED 等服务未完成的订单一律拒绝。
        if (!OrderStatus.COMPLETED.name().equals(order.getStatus())
                && !OrderStatus.REVIEWED.name().equals(order.getStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "订单完成后才能转入用药计划");
        }
        // 3) 收口 B · P0-9：小结是**可选**信息且没有补写入口，空小结不再拒绝。
        //    降级为空草稿 + summaryMissing=true，让家属仍进入「填药名 / 次数 / 时间点」表单；
        //    V4 转化链依赖的是「订单已完成、家属想建计划」这个意愿，不依赖小结内容。
        //    注意：只放宽「为空」，不放宽「含违规词」——合规红线不受降级波及。
        String summary = order.getServiceSummary();
        boolean summaryBlank = !StringUtils.hasText(summary);
        if (!summaryBlank) {
            String hit = ComplianceCheckUtil.firstHit(summary);
            if (hit != null) {
                throw new BusinessException(ResultCode.ORDER_SUMMARY_ILLEGAL,
                        "服务小结不能包含「" + hit + "」这类诊断或用药建议");
            }
        }

        // 3b) 诊后清单线索（ADR-0027 §十「清单优先、小结兜底」）：清单里的用药类医嘱要点
        //     直接作为预填线索，summaryMissing 随之放宽为「小结与清单都空才 true」。
        //     ⚠️ 清单内容是用户录入的医生原话，按 ADR-0027 §四 **不过** 医疗建议词表
        //        （否则真实医嘱会被大面积误拒）；这里只是原样回显给录入它的家属。
        List<MedicationPlanDraftVO.Hint> hints = loadChecklistHints(orderId);
        boolean summaryMissing = summaryBlank && hints.isEmpty();

        // 4) 防止跨老人串档：草稿必须落在订单就诊老人名下
        if (!order.getElderId().equals(dto.getElderId())) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "老人档案与订单不一致");
        }

        // 5) 只对家属填写的药名做字典比对，不解析服务小结、不生成任何剂量
        List<MedicineDict> dictionary = medicineMapper.selectList(Wrappers.<MedicineDict>lambdaQuery()
                .orderByAsc(MedicineDict::getId));
        List<MedicationPlanDraftVO.Item> items = new ArrayList<>(dto.getItems().size());
        for (MedicationPlanDraftFromOrderDTO.Item input : dto.getItems()) {
            String rawName = input.getDrugName().trim();
            MedicineDict matched = matchMedicine(dictionary, rawName);
            items.add(new MedicationPlanDraftVO.Item(
                    matched == null ? null : matched.getId(),
                    matched == null ? rawName : matched.getName(),
                    matched != null,
                    input.getFrequency(),
                    input.getTimePoint()));
        }

        // 6) 一单一转：SET NX + TTL，缓存故障时放行（草稿不是核心写路径）
        String key = RedisKeyConstants.medicationDraftFromOrder(orderId);
        try {
            Boolean first = stringRedisTemplate.opsForValue()
                    .setIfAbsent(key, "1", Duration.ofMinutes(DRAFT_TTL_MINUTES));
            if (Boolean.FALSE.equals(first)) {
                throw new BusinessException(ResultCode.MEDICATION_DRAFT_DUPLICATED);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("用药计划草稿判重缓存不可用，本次放行 | orderId={} | error={}", orderId, ex.getMessage());
        }

        log.info("从订单生成用药计划草稿 | orderId={} | operator={} | items={} | hints={} | summaryMissing={}",
                orderId, me.userId(), items.size(), hints.size(), summaryMissing);
        return new MedicationPlanDraftVO(orderId, items, DRAFT_TTL_MINUTES, summaryMissing, hints);
    }

    /**
     * 读该订单诊后清单里的用药类医嘱要点，作为草稿预填线索。
     *
     * <p>走 {@code idx_advice_medication(order_id, advice_type)} 索引。</p>
     *
     * <p><b>只取三个结构化列，不取 {@code content}</b>：要点正文是自由文本，
     * 可能带剂量，而草稿链路的既有契约是「响应不含 dosage」。</p>
     *
     * <p>没有药名的条目直接跳过 —— 用药计划必须落到具体药名，
     * 一条只有注意事项的「用药」要点对预填没有价值。</p>
     */
    private List<MedicationPlanDraftVO.Hint> loadChecklistHints(Long orderId) {
        List<AftercareAdvice> advices = aftercareAdviceMapper.selectList(
                Wrappers.<AftercareAdvice>lambdaQuery()
                        .eq(AftercareAdvice::getOrderId, orderId)
                        .eq(AftercareAdvice::getAdviceType, AftercareAdviceType.MEDICATION.name())
                        .orderByAsc(AftercareAdvice::getSortNo)
                        .orderByAsc(AftercareAdvice::getId));
        List<MedicationPlanDraftVO.Hint> hints = new ArrayList<>(advices.size());
        for (AftercareAdvice advice : advices) {
            if (!StringUtils.hasText(advice.getMedicineName())) {
                continue;
            }
            hints.add(new MedicationPlanDraftVO.Hint(advice.getId(), advice.getMedicineName(),
                    advice.getFrequency(), advice.getTimePoints()));
        }
        return hints;
    }

    /**
     * 药名匹配：去空白后精确 → 忽略大小写精确 → 包含匹配（按 ID 取第一条）。
     *
     * <p>只比对药品字典的通用名 / 商品名，<b>不做任何适应症推断</b>；
     * 匹配不到返回 {@code null}，由家属自行核对，不报错。</p>
     */
    private MedicineDict matchMedicine(List<MedicineDict> dictionary, String drugName) {
        String target = compact(drugName);
        if (target.isEmpty()) {
            return null;
        }
        for (MedicineDict medicine : dictionary) {
            if (target.equals(compact(medicine.getName())) || target.equals(compact(medicine.getTradeName()))) {
                return medicine;
            }
        }
        for (MedicineDict medicine : dictionary) {
            if (target.equalsIgnoreCase(compact(medicine.getName()))
                    || target.equalsIgnoreCase(compact(medicine.getTradeName()))) {
                return medicine;
            }
        }
        for (MedicineDict medicine : dictionary) {
            String name = compact(medicine.getName());
            if (!name.isEmpty() && (name.contains(target) || target.contains(name))) {
                return medicine;
            }
        }
        return null;
    }

    /** 去掉全部空白字符，避免「苯磺酸 氨氯地平片」这类输入匹配不到 */
    private static String compact(String text) {
        return text == null ? "" : text.replaceAll("\\s+", "");
    }

    /* ================================================================== */
    /* 3. 服药任务                                                         */
    /* ================================================================== */

    @Override
    public MedicationCalendarVO calendar(MedicationCalendarQuery query) {
        ElderProfile elder = requireElderAccess(query.getElderId());

        LocalDate start = parseDate(query.getStartDate(), "startDate");
        LocalDate end = parseDate(query.getEndDate(), "endDate");
        assertDateRange(start, end);
        // 用 daysBetween 而不是 ChronoUnit：起点与终点是同一天时区间应为 1 天，
        // 用差值算会得到 0，导致「只查今天」被误判为非法区间
        long days = java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1;
        if (days > maxCalendarDays) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "服药日历查询区间不能超过 " + maxCalendarDays + " 天");
        }

        List<MedicationTask> tasks = taskMapper.selectList(Wrappers.<MedicationTask>lambdaQuery()
                .eq(MedicationTask::getElderId, query.getElderId())
                .ge(MedicationTask::getPlanTime, start.atStartOfDay())
                // 结束日用「< 次日 0 点」而不是「<= 当日 23:59:59」，
                // 避免将来列精度变成 DATETIME(3) 后漏掉 23:59:59.500
                .lt(MedicationTask::getPlanTime, end.plusDays(1).atStartOfDay())
                .orderByAsc(MedicationTask::getPlanTime));

        return MedicationCalendarVO.of(query.getElderId(), elder.getName(), start, end,
                toTaskVOs(tasks));
    }

    @Override
    public List<MedicationTaskVO> todayTasks(Long elderId) {
        requireElderAccess(elderId);

        LocalDate today = LocalDate.now();
        List<MedicationTask> tasks = taskMapper.selectList(Wrappers.<MedicationTask>lambdaQuery()
                .eq(MedicationTask::getElderId, elderId)
                .ge(MedicationTask::getPlanTime, today.atStartOfDay())
                .lt(MedicationTask::getPlanTime, today.plusDays(1).atStartOfDay())
                .orderByAsc(MedicationTask::getPlanTime));
        return toTaskVOs(tasks);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MedicationConfirmVO confirm(Long taskId, MedicationTaskConfirmDTO dto) {
        LoginUser me = SecurityUtils.currentUser();

        MedicationTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "服药任务不存在");
        }
        requireElderAccess(task.getElderId());

        if (MedicationTaskStatus.TAKEN.name().equals(task.getStatus())) {
            throw new BusinessException(ResultCode.MEDICATION_TASK_CONFIRMED);
        }

        LocalDateTime confirmTime = StringUtils.hasText(dto.getConfirmTime())
                ? parseDateTime(dto.getConfirmTime())
                : LocalDateTime.now();
        if (confirmTime.isAfter(LocalDateTime.now().plusMinutes(1))) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "实际服药时间不能晚于当前时间");
        }

        // 补记：任务此前已被判为漏服时，最终状态仍是「已服」，
        // 但把 was_missed 置 1 —— 漏服率统计看的是这个标记，
        // 否则「漏了再补」会从漏服统计里凭空消失
        boolean wasMissed = MedicationTaskStatus.MISSED.name().equals(task.getStatus());

        var update = Wrappers.<MedicationTask>lambdaUpdate()
                .eq(MedicationTask::getId, taskId)
                // 条件更新把「当前状态」当作乐观锁：并发的两次确认只有一个能生效
                .eq(MedicationTask::getStatus, task.getStatus())
                .set(MedicationTask::getStatus, MedicationTaskStatus.TAKEN.name())
                .set(MedicationTask::getConfirmTime, confirmTime)
                .set(MedicationTask::getConfirmBy, me.userId());
        if (wasMissed) {
            update.set(MedicationTask::getWasMissed, 1);
        }
        if (dto.getRemark() != null) {
            update.set(MedicationTask::getConfirmRemark, trimToNull(dto.getRemark()));
        }
        int rows = taskMapper.update(null, update);
        if (rows == 0) {
            // 只有两种可能：别人已经确认了，或者别人已经把它判成漏服并推进了状态。
            // 重新读一次再决定报哪个错，比直接抛「已确认」更贴近事实
            MedicationTask latest = taskMapper.selectById(taskId);
            if (latest != null && MedicationTaskStatus.TAKEN.name().equals(latest.getStatus())) {
                throw new BusinessException(ResultCode.MEDICATION_TASK_CONFIRMED);
            }
            throw new BusinessException(ResultCode.CONFLICT, "该服药任务状态已变更，请刷新后重试");
        }

        MedicationTask updated = taskMapper.selectById(taskId);
        String operatorName = realNameOf(me.userId());
        log.info("服药任务已确认 | taskId={} | elderId={} | operator={} | 补记={}",
                taskId, task.getElderId(), me.userId(), wasMissed);
        return MedicationConfirmVO.of(updated, operatorName);
    }

    /* ================================================================== */
    /* 4. 定时任务入口（无登录上下文）                                      */
    /* ================================================================== */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int generateDailyTasks(LocalDate date) {
        List<MedicationPlan> plans = planMapper.selectList(Wrappers.<MedicationPlan>lambdaQuery()
                .eq(MedicationPlan::getStatus, MedicationPlanStatus.ACTIVE.name())
                .le(MedicationPlan::getStartDate, date)
                // 长期用药的 end_date 为 NULL，必须显式放行，否则长期计划永远不生成任务
                .and(w -> w.isNull(MedicationPlan::getEndDate).or().ge(MedicationPlan::getEndDate, date)));

        if (plans.isEmpty()) {
            log.info("服药任务生成：当日无生效计划 | date={}", date);
            return 0;
        }

        int created = 0;
        for (MedicationPlan plan : plans) {
            created += generateTasksForPlan(plan, date);
        }
        log.info("服药任务生成完成 | date={} | 生效计划={} | 新增任务={}", date, plans.size(), created);
        return created;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int scanMissedTasks() {
        int thresholdMinutes = effectiveMissedThresholdMinutes();
        LocalDateTime now = now();
        LocalDateTime deadline = now.minusMinutes(thresholdMinutes);

        // ① 认领：PENDING 超时 → MISSED（V4 原语义）。认领本身不再直接派发 ——
        //    该触达哪一级由下面的升级判定按「判漏服后经过的时长」统一决定（V5）
        List<MedicationTask> overdue = taskMapper.selectPage(new Page<>(1, missScanBatch),
                Wrappers.<MedicationTask>lambdaQuery()
                        .eq(MedicationTask::getStatus, MedicationTaskStatus.PENDING.name())
                        .lt(MedicationTask::getPlanTime, deadline)
                        .orderByAsc(MedicationTask::getPlanTime)).getRecords();

        int missed = 0;
        for (MedicationTask task : overdue) {
            // 条件更新即「认领」：置为 MISSED 且要求它此刻仍是 PENDING。
            // affected = 0 说明这一条刚被家属确认（或被另一个实例处理），直接跳过
            int rows = taskMapper.update(null, Wrappers.<MedicationTask>lambdaUpdate()
                    .eq(MedicationTask::getId, task.getId())
                    .eq(MedicationTask::getStatus, MedicationTaskStatus.PENDING.name())
                    .set(MedicationTask::getStatus, MedicationTaskStatus.MISSED.name()));
            if (rows > 0) {
                missed++;
            }
        }

        // ② 升级（V5 多级升级）：已 MISSED、未到顶的任务每轮重查 —— confirm 会把状态
        //    改成 TAKEN，自然离开本集合；notify_level 到 3 后不再进集合，扫描成本收敛
        // 收口 B · P2-1：升级扫描加时间下界，历史漏服不再被回溯升级并打扰管理员。
        // ①段（PENDING → MISSED）不加 —— 那条确实没吃，加下界会让它永远停在 PENDING。
        // 现有 idx_status_plan_time(status, plan_time) 正好覆盖这两个条件。
        LocalDateTime floor = now.minusDays(escalationFloorDays);
        List<MedicationTask> escalating = taskMapper.selectPage(new Page<>(1, missScanBatch),
                Wrappers.<MedicationTask>lambdaQuery()
                        .eq(MedicationTask::getStatus, MedicationTaskStatus.MISSED.name())
                        .lt(MedicationTask::getNotifyLevel, ReminderLevelPolicy.LEVEL_ADMIN)
                        .ge(MedicationTask::getPlanTime, floor)
                        .orderByAsc(MedicationTask::getPlanTime)).getRecords();

        int dispatched = 0;
        for (MedicationTask task : escalating) {
            int due = ReminderLevelPolicy.dueLevel(task.getPlanTime(), thresholdMinutes, now);
            int current = task.getNotifyLevel() == null
                    ? ReminderLevelPolicy.LEVEL_NONE : task.getNotifyLevel();
            if (due > current) {
                // 单轮连升到应达级别（与 V3.1 履约风险同款口径）：历史任务不逐级补发
                dispatchMissedReminder(task, due);
                dispatched++;
            }
        }

        log.info("漏服扫描完成 | 阈值={} 分钟 | 判定漏服={} 条 | 升级派发={} 条",
                thresholdMinutes, missed, dispatched);
        return missed;
    }

    /** 运营参数优先；纯单测无 Spring 注入时回落 @Value 默认值 */
    private int effectiveMissedThresholdMinutes() {
        return operationParamService == null
                ? missThresholdMinutes
                : operationParamService.getInt(OperationParam.MEDICATION_MISSED_THRESHOLD_MINUTES);
    }

    /* ================================================================== */
    /* 内部：任务生成与漏服提醒                                             */
    /* ================================================================== */

    /**
     * 为一个计划生成某一天的全部服药任务。
     *
     * <p>幂等的三道防线，缺一不可：</p>
     * <ol>
     *   <li><b>先查后插</b>：先取出该日期已有的任务，跳过已存在的 (planId, planTime)。
     *       这挡住了「同一实例重复执行」。</li>
     *   <li><b>唯一索引</b> {@code uk_plan_time(plan_id, plan_time)}：挡住并发实例之间的竞争。</li>
     *   <li><b>Redis 分布式锁</b>（在调用方 {@code MedicationScheduler}）：让正常情况下
     *       只有一个实例真的执行，前两道只是兜底。</li>
     * </ol>
     *
     * <p>为什么三层都要：只靠唯一索引的话，冲突会以异常形式抛在批量插入中间，
     * 一条已存在的记录就能让「补跑昨天」整批回滚；只靠先查后插又挡不住并发。</p>
     *
     * @return 实际新增条数
     */
    private int generateTasksForPlan(MedicationPlan plan, LocalDate date) {
        List<String> timePoints = parseTimePoints(plan.getTimePoints());
        if (timePoints.isEmpty()) {
            log.warn("用药计划缺少有效时间点，跳过生成 | planId={}", plan.getId());
            return 0;
        }

        Set<String> existing = new HashSet<>();
        for (MedicationTask task : taskMapper.selectList(Wrappers.<MedicationTask>lambdaQuery()
                .eq(MedicationTask::getPlanId, plan.getId())
                .eq(MedicationTask::getPlanDate, date)
                .select(MedicationTask::getId, MedicationTask::getPlanTime))) {
            existing.add(plan.getId() + "|" + task.getPlanTime());
        }

        int created = 0;
        int conflicts = 0;
        LocalDate today = today();
        for (String point : timePoints) {
            LocalDateTime planTime = date.atTime(LocalTime.parse(point, TIME_POINT_FORMAT));
            // 收口 B · P1-4：只对「今天」跳过已过时点。补跑历史日期仍是补数据，
            // 那时全部时点都要生成，否则历史用药记录会缺块。
            if (date.equals(today) && isPast(planTime)) {
                log.info("建计划当天已过时间点，跳过 | planId={} | planTime={}", plan.getId(), planTime);
                continue;
            }
            if (!existing.add(plan.getId() + "|" + planTime)) {
                continue;
            }

            MedicationTask task = new MedicationTask();
            task.setPlanId(plan.getId());
            task.setElderId(plan.getElderId());
            task.setMedicineId(plan.getMedicineId());
            // 三个快照字段：药品名、剂量、饭点关系。历史任务必须能独立解释自己，
            // 否则计划一改，过去的服药记录就跟着变了
            task.setMedicineName(plan.getMedicineName());
            task.setDosage(plan.getDosage());
            task.setMealRelation(plan.getMealRelation());
            task.setPlanDate(date);
            task.setPlanTime(planTime);
            task.setStatus(MedicationTaskStatus.PENDING.name());
            task.setWasMissed(0);
            task.setNotifySent(0);
            // V5 多级升级：0=未通知，由扫描按级别推进
            task.setNotifyLevel(0);

            try {
                taskMapper.insert(task);
                created++;
            } catch (DuplicateKeyException e) {
                // 唯一索引兜住了并发写入。这属于「正常但需要留痕」的情况：
                // 如果频繁出现，说明删除策略或唯一键定义有问题（P1-5）
                conflicts++;
                log.warn("服药任务已存在（唯一索引拦截） | planId={} | planTime={}", plan.getId(), planTime);
            }
        }
        if (conflicts > DUPLICATE_CONFLICT_ALERT_THRESHOLD) {
            // 收口 B · P1-5：旧实现只 log.warn，软删占位导致 100% 静默失败。
            // 超阈值升为 error，让运维能看到「启用成功但今天没药」这类故障。
            log.error("唯一键冲突超阈值，请检查任务删除策略与唯一键定义 | planId={} | conflicts={}",
                    plan.getId(), conflicts);
        }
        return created;
    }

    /**
     * 重算当天「未到点且未确认」的任务（收口 B · P1-4；P1-5 的重新启用复用本方法）。
     *
     * <p>删未来 + 重建，而不是原地改：时间点本身可能变化，原地改无法覆盖。
     * 已过时点的任务是历史事实（哪怕还是 PENDING），一律不动；TAKEN / MISSED 也不动。
     * 被删任务的未发送短信回执同步作废，否则它们会继续占用家属当日频控额度。</p>
     */
    private void rebuildTodayPendingTasks(MedicationPlan plan) {
        LocalDate today = today();
        if (!covers(plan, today)) {
            return;
        }
        LocalDateTime cutoff = LocalDateTime.now();
        var query = Wrappers.<MedicationTask>lambdaQuery()
                .eq(MedicationTask::getPlanId, plan.getId())
                .eq(MedicationTask::getPlanDate, today)
                .eq(MedicationTask::getStatus, MedicationTaskStatus.PENDING.name())
                .gt(MedicationTask::getPlanTime, cutoff);

        List<Long> futureTaskIds = taskMapper.selectList(query).stream()
                .map(MedicationTask::getId)
                .filter(java.util.Objects::nonNull)
                .toList();

        if (!futureTaskIds.isEmpty()) {
            // 与 disablePlan 同一删除策略：保留软删语义后立即物理清除，避免软删行占唯一键（P1-5）
            taskMapper.delete(Wrappers.<MedicationTask>lambdaQuery()
                    .eq(MedicationTask::getPlanId, plan.getId())
                    .eq(MedicationTask::getPlanDate, today)
                    .eq(MedicationTask::getStatus, MedicationTaskStatus.PENDING.name())
                    .gt(MedicationTask::getPlanTime, cutoff));
            taskMapper.deleteFuturePendingPhysically(plan.getId(), cutoff);
            int voided = smsReminderService.voidUnsentForTasks(futureTaskIds, "plan-updated");
            log.info("用药计划变更：重建当天任务 | planId={} | 删除={} | 作废回执={}",
                    plan.getId(), futureTaskIds.size(), voided);
        }
        // 即便没有删掉任何任务，也要按新时间点补齐可能缺失的未来任务
        generateTasksForPlan(plan, today);
    }

    /** 把 patch 叠加到内存中的计划上，供同事务的任务重建使用（不改数据库实体） */
    private static MedicationPlan effectivePlan(MedicationPlan current, MedicationPlan patch) {
        MedicationPlan effective = new MedicationPlan();
        effective.setId(current.getId());
        effective.setElderId(current.getElderId());
        effective.setMedicineId(patch.getMedicineId() == null ? current.getMedicineId() : patch.getMedicineId());
        effective.setMedicineName(patch.getMedicineName() == null ? current.getMedicineName() : patch.getMedicineName());
        effective.setDosage(patch.getDosage() == null ? current.getDosage() : patch.getDosage());
        effective.setFrequency(patch.getFrequency() == null ? current.getFrequency() : patch.getFrequency());
        effective.setTimePoints(patch.getTimePoints() == null ? current.getTimePoints() : patch.getTimePoints());
        effective.setMealRelation(patch.getMealRelation() == null ? current.getMealRelation() : patch.getMealRelation());
        effective.setStartDate(patch.getStartDate() == null ? current.getStartDate() : patch.getStartDate());
        // patch.endDate 为 null 在 applyPatch 里已表达「清空」，这里同口径
        effective.setEndDate(patch.getEndDate());
        return effective;
    }

    /** 计划在指定日期是否生效（长期用药的 endDate 为 null 视为永远生效） */
    private static boolean covers(MedicationPlan plan, LocalDate date) {
        if (plan.getStartDate() != null && date.isBefore(plan.getStartDate())) {
            return false;
        }
        return plan.getEndDate() == null || !date.isAfter(plan.getEndDate());
    }

    /**
     * 漏服提醒触达（V5 多级升级）：渠道细节下沉到 {@link ReminderDispatcher}
     * （按级别触达，见 docs/api/05-medication.md §2.1）。
     *
     * <p>这里只做三件事：调触达策略、把 {@code notify_level} 提到本次级别、
     * 首级派发时补写 {@code notify_sent} / {@code notify_time}。
     * 推送失败不影响状态变更 —— 任务已经被判为漏服是事实，
     * 不能因为一条站内信发不出去就把这个判定回滚；失败时标记不写，
     * 下一轮扫描按同一级别重试（至少一次）。</p>
     */
    private void dispatchMissedReminder(MedicationTask task, int level) {
        try {
            reminderDispatcher.dispatchMissedReminder(task, level);

            int current = task.getNotifyLevel() == null
                    ? ReminderLevelPolicy.LEVEL_NONE : task.getNotifyLevel();
            LambdaUpdateWrapper<MedicationTask> mark = Wrappers.<MedicationTask>lambdaUpdate()
                    .eq(MedicationTask::getId, task.getId())
                    // 认领式：仍低于本次级别才写 —— 跨轮 / 跨实例天然幂等
                    .lt(MedicationTask::getNotifyLevel, level)
                    .set(MedicationTask::getNotifyLevel, level);
            if (current == ReminderLevelPolicy.LEVEL_NONE) {
                // notify_sent / notify_time 保持 V4 语义：只记首次提醒
                mark.set(MedicationTask::getNotifySent, 1)
                        .set(MedicationTask::getNotifyTime, LocalDateTime.now());
            }
            taskMapper.update(null, mark);
        } catch (Exception e) {
            log.warn("漏服提醒推送失败（不影响漏服判定） | taskId={} | level={} | {}",
                    task.getId(), level, e.getMessage());
        }
    }

    /* ================================================================== */
    /* 内部：权限与查询                                                    */
    /* ================================================================== */

    /**
     * 老人档案的访问校验（读路径）。
     *
     * <p>比 {@code ElderService#requireAccessible} 多放行一类人：
     * <b>陪诊员 —— 前提是他在该老人身上有订单</b>。
     * 陪诊服务过程中需要看用药计划（比如老人问「这个药吃了没」），
     * 但陪诊员与老人之间没有绑定关系，只有订单关系，
     * 所以这里按订单反查，而不是给他开一个「所有老人都能看」的口子。</p>
     *
     * <p>没有订单的陪诊员依然拿到 {@code 2006}。</p>
     */
    private ElderProfile requireElderAccess(Long elderId) {
        if (elderId == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "老人档案 ID 不能为空");
        }
        LoginUser me = SecurityUtils.currentUser();
        if (RoleConstants.COMPANION.equals(me.role())) {
            // 只看「陪诊过程中」的单子：PENDING / ACCEPTED / IN_SERVICE。
            // 陪诊一旦 COMPLETED，账号与老人之间已经没有「陪诊关系」，
            // 不应该还能查老人用药计划 —— 否则 e2e 那种「6 个月前的单」仍然能让前任陪诊员读隐私。
            long related = orderMapper.selectCount(Wrappers.<CompanionOrder>lambdaQuery()
                    .eq(CompanionOrder::getElderId, elderId)
                    .eq(CompanionOrder::getCompanionId, me.userId())
                    .in(CompanionOrder::getStatus, List.of(
                            org.company.nianglin.constant.OrderStatus.PENDING.name(),
                            org.company.nianglin.constant.OrderStatus.ACCEPTED.name(),
                            org.company.nianglin.constant.OrderStatus.IN_SERVICE.name())));
            if (related <= 0) {
                throw new BusinessException(ResultCode.NO_PERMISSION_FOR_ELDER);
            }
            ElderProfile elder = elderMapper.selectById(elderId);
            if (elder == null) {
                throw new BusinessException(ResultCode.ELDER_NOT_FOUND);
            }
            return elder;
        }
        // FAMILY / ELDER / ADMIN 一律走 M3 那套已经测过的归属判断
        return elderService.requireAccessible(elderId);
    }

    private MedicationPlan requirePlan(Long planId) {
        MedicationPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "用药计划不存在");
        }
        return plan;
    }

    /**
     * 把 {@code patch} 里非 null 的字段写成一条局部更新 SQL。
     *
     * <p>不用 {@code updateById}：它会连同 null 字段一起写入，
     * 于是「只改备注」的请求会把没传的字段全部置空 —— 这在 M3 的档案局部更新上
     * 已经踩过一次，这里的语义必须保持一致。</p>
     *
     * <p>注意 {@code remark} / {@code endDate} 的「清空」意图：
     * 调用方把空串转成 {@code null} 写进 patch，此时这个字段需要
     * {@code set(col, null)} 而不是「跳过」。区分办法是比对原值 ——
     * 只有原值非空而 patch 为空时，才是真的清空。</p>
     */
    private void applyPatch(Long planId, MedicationPlan current, MedicationPlan patch) {
        var update = Wrappers.<MedicationPlan>lambdaUpdate().eq(MedicationPlan::getId, planId);

        setIfPresent(update, MedicationPlan::getMedicineId, patch.getMedicineId());
        setIfPresent(update, MedicationPlan::getMedicineName, patch.getMedicineName());
        setIfPresent(update, MedicationPlan::getDosage, patch.getDosage());
        setIfPresent(update, MedicationPlan::getFrequency, patch.getFrequency());
        setIfPresent(update, MedicationPlan::getTimePoints, patch.getTimePoints());
        setIfPresent(update, MedicationPlan::getMealRelation, patch.getMealRelation());
        setIfPresent(update, MedicationPlan::getStartDate, patch.getStartDate());
        clearable(update, MedicationPlan::getEndDate, current.getEndDate(), patch.getEndDate());
        clearable(update, MedicationPlan::getRemark, current.getRemark(), patch.getRemark());

        planMapper.update(null, update);
    }

    private <V> void setIfPresent(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MedicationPlan> update,
                                  com.baomidou.mybatisplus.core.toolkit.support.SFunction<MedicationPlan, V> column,
                                  V value) {
        if (value != null) {
            update.set(column, value);
        }
    }

    /** 可清空字段：patch 为 null 且原值非 null 时才写 NULL，否则只在有值时覆盖 */
    private <V> void clearable(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MedicationPlan> update,
                               com.baomidou.mybatisplus.core.toolkit.support.SFunction<MedicationPlan, V> column,
                               V currentValue, V newValue) {
        if (newValue != null) {
            update.set(column, newValue);
        } else if (currentValue != null) {
            update.set(column, null);
        }
    }

    /** 批量把任务实体转 VO，并一次性把确认人姓名查出来（避免逐条查库） */
    private List<MedicationTaskVO> toTaskVOs(List<MedicationTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = new LinkedHashSet<>();
        for (MedicationTask task : tasks) {
            if (task.getConfirmBy() != null) {
                userIds.add(task.getConfirmBy());
            }
        }
        Map<Long, String> names = realNamesOf(userIds);

        List<MedicationTaskVO> result = new ArrayList<>(tasks.size());
        for (MedicationTask task : tasks) {
            result.add(MedicationTaskVO.of(task, names.get(task.getConfirmBy())));
        }
        return result;
    }

    private Map<Long, String> realNamesOf(Collection<Long> userIds) {
        Map<Long, String> names = new HashMap<>();
        if (userIds == null || userIds.isEmpty()) {
            return names;
        }
        for (SysUser user : sysUserMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .in(SysUser::getId, userIds)
                .select(SysUser::getId, SysUser::getRealName))) {
            names.put(user.getId(), user.getRealName());
        }
        return names;
    }

    private String realNameOf(Long userId) {
        if (userId == null) {
            return null;
        }
        SysUser user = sysUserMapper.selectById(userId);
        return user == null ? null : user.getRealName();
    }

    /* ================================================================== */
    /* 内部：校验与转换                                                    */
    /* ================================================================== */

    /**
     * 校验并规范化时间点。
     *
     * <p>去重 + 排序而不是原样存：{@code ["08:00","08:00"]} 会在同一天生成两条
     * 完全相同的任务，而唯一索引会让第二条静默失败 —— 用户看到「每日 2 次」
     * 却在日历上只有一条，很难解释。这里统一收敛掉。</p>
     */
    private List<String> normalizeTimePoints(List<String> raw, Integer frequency) {
        if (raw == null || raw.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "服药时间点不能为空");
        }
        if (frequency == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "每日次数不能为空");
        }

        Set<String> distinct = new TreeSet<>();
        for (String point : raw) {
            if (!StringUtils.hasText(point)) {
                throw new BusinessException(ResultCode.PARAM_ERROR, "服药时间点不能为空");
            }
            String normalized = point.trim();
            try {
                distinct.add(LocalTime.parse(normalized, TIME_POINT_FORMAT).format(TIME_POINT_FORMAT));
            } catch (Exception e) {
                throw new BusinessException(ResultCode.PARAM_ERROR, "服药时间点格式应为 HH:mm：" + normalized);
            }
        }
        if (distinct.size() != frequency) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "服药时间点数量（" + distinct.size() + "）必须与每日次数（" + frequency + "）一致");
        }
        return new ArrayList<>(distinct);
    }

    private String requireMealRelation(String raw) {
        MealRelation relation = MealRelation.of(raw == null ? null : raw.trim());
        if (relation == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "与饭点关系取值不合法");
        }
        return relation.name();
    }

    private void assertDateRange(LocalDate start, LocalDate end) {
        if (start == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR, "开始日期不能为空");
        }
        if (end != null && end.isBefore(start)) {
            throw new BusinessException(ResultCode.MEDICATION_PLAN_INVALID);
        }
    }

    /** 解析时间点 JSON；内容损坏时返回空列表并告警，而不是让整个列表接口 500 */
    private List<String> parseTimePoints(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, TIME_POINTS_TYPE);
            return parsed == null ? List.of() : parsed.stream().filter(StringUtils::hasText).toList();
        } catch (Exception e) {
            log.warn("服药时间点 JSON 解析失败，已按空处理 | len={} | {}", json.length(), e.getMessage());
            return List.of();
        }
    }

    private String writeTimePoints(List<String> timePoints) {
        try {
            return objectMapper.writeValueAsString(timePoints);
        } catch (Exception e) {
            // 序列化一个字符串列表理论上不会失败，真失败说明 ObjectMapper 配置被改了，
            // 属于系统级故障，不能静默写入一个坏值
            log.error("服药时间点序列化失败 | {}", e.getMessage());
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "保存服药时间点失败，请稍后重试");
        }
    }

    private LocalDate parseDate(String value, String field) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (Exception e) {
            throw new BusinessException(ResultCode.PARAM_ERROR, field + " 日期格式应为 yyyy-MM-dd");
        }
    }

    private LocalDateTime parseDateTime(String value) {
        try {
            return LocalDateTime.parse(value.trim(),
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (Exception e) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "实际服药时间格式应为 yyyy-MM-dd HH:mm:ss");
        }
    }

    /** 空白串归一成 {@code null}：避免库里出现「看起来有值、实际是空格」的备注 */
    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 保留给未来的排序需求；当前列表统一按时间升序，不需要客户端指定 */
    @SuppressWarnings("unused")
    private static final Comparator<String> TIME_POINT_ORDER = Comparator.naturalOrder();

    /** 引用一次，确保 {@code MessageTemplateUtil} 的列宽约定与本模块截断口径一致 */
    @SuppressWarnings("unused")
    private static int contentMaxLength() {
        return MessageTemplateUtil.MAX_CONTENT_LENGTH;
    }
}
