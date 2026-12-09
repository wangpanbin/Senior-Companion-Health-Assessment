<script setup>
/**
 * 陪诊员「收到的评价」页（E4 评价公信力闭环 · M-26）
 *
 * 数据来源：GET /api/review/companion/{meId}
 *   - 后端已自动过滤掉被管理员裁定无效的评价（is_valid=0 不出现）
 *   - 仅返回陪诊员本人可操作的「未回复」评价，可点击「回复 / 申诉」
 *
 * 关键交互：
 *   ① 回复表单：5–200 字，提交后该评价「companion_reply」立即出现；
 *   ② 申诉按钮：复用 POST /api/complaint，type=REVIEW_APPEAL + reviewId；
 *      仅在「评价 ≤ 15 日」时显示（与后端 Service 的 appealDeadlineDays 对齐）。
 *   ③ 「无回复时显示，回复后隐藏」：靠 v-if="!review.companionReply"。
 *
 * @author 银龄伴诊团队
 * @since E4
 */
import { ref, reactive, computed, nextTick, onMounted } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index.mjs'
import { NlPageShell, NlStatusChip, NlEmpty, NlSkeleton } from '@/components'
import {
  listCompanionReviews,
  replyReview,
  createComplaint,
  listMyComplaints
} from '@/api/review'
import { useUserStore } from '@/store/modules/user'

const userStore = useUserStore()
const myId = computed(() => userStore.userInfo?.id)

const reviews = ref([])
const loading = ref(false)
/** R4：评价列表加载失败（与「还没有人评价」区分） */
const loadError = ref(false)
const replyDraft = ref({}) // { reviewId: string }

/** 申诉时限（天）：与后端 `nianglin.review.appeal-deadline-days` 默认值对齐，超期由后端 409 兜底 */
const APPEAL_DEADLINE_DAYS = 15
/** 申诉理由长度：与 `ComplaintCreateDTO` 的 `@Size(min=10, max=1000)` 对齐 */
const APPEAL_MIN = 10
const APPEAL_MAX = 1000

/**
 * 有未结案申诉的订单 ID。
 *
 * 申诉的唯一性在后端按 reviewId 判，但 `ComplaintVO` 不带 reviewId；
 * 一单同一时刻只有一条有效评价（旧的被裁定无效后才会出现第二条），
 * 所以按 orderId 反查不会串到别的评价上。
 */
const appealingOrderIds = ref(new Set())

/** 申诉对话框 */
const appealVisible = ref(false)
const appealSubmitting = ref(false)
const appealFormRef = ref(null)
const appealTarget = ref(null) // { reviewId, orderId }
const appealForm = reactive({ content: '' })
const appealRules = {
  content: [
    {
      validator: (_rule, value, cb) => {
        const v = (value || '').trim()
        if (!v) cb(new Error('请填写申诉理由'))
        else if (v.length < APPEAL_MIN) cb(new Error(`申诉理由至少 ${APPEAL_MIN} 个字符`))
        else if (v.length > APPEAL_MAX) cb(new Error(`申诉理由不能超过 ${APPEAL_MAX} 个字符`))
        else cb()
      },
      trigger: ['blur', 'change']
    }
  ]
}

async function load() {
  if (!myId.value) return
  loading.value = true
  try {
    const data = await listCompanionReviews(myId.value, { page: 1, size: 50 })
    reviews.value = data?.records || []
    // 初始填充草稿框
    for (const r of reviews.value) {
      if (!(r.id in replyDraft.value)) replyDraft.value[r.id] = ''
    }
    loadError.value = false
  } catch {
    reviews.value = []
    loadError.value = true
  } finally {
    loading.value = false
  }
}

const isEmpty = computed(() => !loading.value && !reviews.value.length)

/**
 * 评分 → 状态色档（design.md §2.3 六档语义）。
 *
 * <p>5/4 星视为「已完成」（好评），3 星「待核对」（中性偏警示），1–2 星「异常」。
 * 颜色只做辅助通道，星级文字才是主通道 —— 因此下面 chip 必须同时给 `text`。</p>
 *
 * @param {number} score 1–5
 * @returns {'success'|'warning'|'danger'}
 */
function scoreTone(score) {
  if (score >= 4) return 'success'
  if (score === 3) return 'warning'
  return 'danger'
}

/**
 * 提交回复。
 *
 * 后端契约（docs/api/06-review-complaint.md §回复评价）：
 * 6005 评价不存在 / 6006 已回复（含并发穿透）/ 6003 敏感词 / 3004 非该评价陪诊员
 */
async function submitReply(reviewId) {
  const content = (replyDraft.value[reviewId] || '').trim()
  if (content.length < 5 || content.length > 200) {
    ElMessage.warning('回复内容需 5–200 字')
    return
  }
  try {
    await replyReview(reviewId, { content })
    ElMessage.success('回复已提交')
    await load() // 拉一次新数据刷新「回复时间」+ 「已回复」状态
  } catch {
    // request.js 已弹 message；不重复弹
  }
}

/**
 * 「距评价提交 ≤ 15 日」判断（与后端 nianglin.review.appeal-deadline-days 对齐）。
 *
 * 后端会在超期时返回 409 + 「评价申诉须在评价提交后 15 日内发起」；
 * 这里前端先把入口藏掉，少发一次失败请求。
 */
function withinAppealWindow(createTime) {
  if (!createTime) return false
  const ts = new Date(createTime.replace(/-/g, '/')).getTime()
  if (Number.isNaN(ts)) return false
  return Date.now() - ts <= APPEAL_DEADLINE_DAYS * 24 * 60 * 60 * 1000
}

/** 该评价是否已有未结案申诉 */
function isAppealing(review) {
  return appealingOrderIds.value.has(review.orderId)
}

/** 拉一次「我发起的申诉」，把处理中的订单标出来 */
async function loadAppeals() {
  try {
    const data = await listMyComplaints({ role: 'AS_COMPLAINANT', page: 1, size: 100 })
    const ids = new Set()
    for (const c of data?.records || []) {
      if (c.type === 'REVIEW_APPEAL' && (c.status === 'PENDING' || c.status === 'PROCESSING')) {
        ids.add(c.orderId)
      }
    }
    appealingOrderIds.value = ids
  } catch {
    // 查不到就当没有未结案申诉：入口照常显示，重复提交由后端 409 兜住
  }
}

function openAppeal(review) {
  appealTarget.value = { reviewId: review.id, orderId: review.orderId }
  appealForm.content = ''
  appealVisible.value = true
  // 清掉上一次残留的字段级报错（表单此刻还没挂上，等一个 tick）
  nextTick(() => appealFormRef.value?.clearValidate())
}

/**
 * 提交申诉：复用投诉通道（POST /api/complaint，type=REVIEW_APPEAL + reviewId）。
 *
 * 后端错误（6003 敏感词 / 409 超期 / 409 该评价的申诉正在处理中）由 request.js 弹提示，
 * 这里不重复弹。
 */
async function submitAppeal() {
  if (appealSubmitting.value || !appealTarget.value) return
  // in-flight 锁必须在任何 await 之前同步置位（validate() 本身是 await）
  appealSubmitting.value = true
  try {
    const valid = await appealFormRef.value?.validate().catch(() => false)
    if (!valid) return
    await createComplaint({
      orderId: appealTarget.value.orderId,
      type: 'REVIEW_APPEAL',
      content: appealForm.content.trim(),
      reviewId: appealTarget.value.reviewId
    })
    ElMessage.success('申诉已提交，管理员会尽快裁定')
    appealVisible.value = false
    const next = new Set(appealingOrderIds.value)
    next.add(appealTarget.value.orderId)
    appealingOrderIds.value = next
  } catch {
    // 业务失败已由 request.js 提示，不再重复
  } finally {
    appealSubmitting.value = false
  }
}

onMounted(() => {
  load()
  loadAppeals()
})
</script>

<template>
  <!--
    back：NlPageShell 的返回箭头 prop 叫 `back`（默认 true）。
    原先写的 `:show-back` 不是本组件的 prop，只是一个落到 DOM 上的普通属性，
    返回箭头是「碰巧」由默认值渲染出来的 —— 这里改成真 prop，别让下一个人再猜。
  -->
  <NlPageShell title="收到的评价" module="M7" :back="true">
    <template v-if="loading">
      <NlSkeleton :count="3" />
    </template>
    <template v-else-if="loadError">
      <NlEmpty type="network" title="收到的评价加载失败" action-text="重试" @action="load" />
    </template>
    <template v-else-if="isEmpty">
      <!-- NlEmpty 没有 text 这个 prop，只有 title / description —— 写 text 会静默退化成「暂无数据」 -->
      <NlEmpty title="暂无评价" />
    </template>
    <template v-else>
      <div v-for="r in reviews" :key="r.id" class="rev-card">
        <div class="rev-card__head">
          <!--
            ⚠️ NlStatusChip **没有** `label` 这个 prop（它只认 `text` / `tone`）。
            此前这里写的是 `:label="`${r.score} 星`"` —— 未声明的 prop 会被当成普通
            DOM 属性默默丢掉，chip 于是回落到「未识别状态 → 裸枚举名」，
            页面上直接显示 SCORE_5（2026-12-05 联调实测）。
            与 auth.js 里「键名写错不会报错、只会静默失效」是同一类坑。
          -->
          <NlStatusChip
            :status="`SCORE_${r.score}`"
            :text="`${r.score} 星`"
            :tone="scoreTone(r.score)"
          />
          <span class="rev-card__time">{{ r.createTime }}</span>
        </div>
        <div class="rev-card__author">{{ r.familyName }}</div>
        <div v-if="r.content" class="rev-card__content">{{ r.content }}</div>
        <div v-if="r.tags?.length" class="rev-card__tags">
          <span v-for="t in r.tags" :key="t" class="rev-card__tag">{{ t }}</span>
        </div>

        <!-- 已有回复 -->
        <div v-if="r.companionReply" class="rev-card__reply">
          <div class="rev-card__reply-label">我的回复 · {{ r.replyTime }}</div>
          <div class="rev-card__reply-body">{{ r.companionReply }}</div>
        </div>

        <!-- 未回复：行内表单 -->
        <div v-else class="rev-card__form">
          <textarea
            v-model="replyDraft[r.id]"
            class="rev-card__textarea"
            placeholder="向后续下单的家属补充服务过程的事实依据（5–200 字）"
            maxlength="200"
            minlength="5"
            rows="3"
          />
          <div class="rev-card__actions">
            <span class="rev-card__count">{{ (replyDraft[r.id] || '').length }} / 200</span>
            <el-button
              type="primary"
              size="small"
              :disabled="(replyDraft[r.id] || '').trim().length < 5"
              @click="submitReply(r.id)"
            >
              提交回复
            </el-button>
          </div>
        </div>

        <!-- 申诉入口：与「回复」是两个动作，分开放 —— 差评时并排给两个按钮会让人不知道该点哪个 -->
        <div class="rev-card__appeal">
          <span v-if="isAppealing(r)" class="rev-card__appeal-state">
            申诉处理中，等待管理员裁定
          </span>
          <el-button
            v-else-if="withinAppealWindow(r.createTime)"
            link
            type="primary"
            class="rev-card__appeal-btn"
            @click="openAppeal(r)"
          >
            评价不公？{{ APPEAL_DEADLINE_DAYS }} 天内可申诉
          </el-button>
        </div>
      </div>

      <!-- 申诉对话框（teleport 到 body，不受卡片布局影响） -->
      <el-dialog v-model="appealVisible" title="评价申诉" width="min(480px, 92vw)" align-center>
        <el-form ref="appealFormRef" :model="appealForm" :rules="appealRules">
          <el-form-item label="申诉理由" prop="content">
            <el-input
              v-model="appealForm.content"
              type="textarea"
              :rows="4"
              :maxlength="APPEAL_MAX"
              show-word-limit
              placeholder="请说明评价与事实不符之处，管理员会据此裁定"
            />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="appealVisible = false">取消</el-button>
          <el-button type="primary" :loading="appealSubmitting" @click="submitAppeal">
            提交申诉
          </el-button>
        </template>
      </el-dialog>
    </template>
  </NlPageShell>
</template>

<style scoped lang="scss">
@use '@/styles/variables.scss' as *;

.rev-card {
  margin: $nl-space-4;
  padding: $nl-space-4;
  background: var(--nl-bg-card);
  border: 1px solid var(--nl-border);
  border-radius: $nl-radius-card;

  &__head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: $nl-space-2;
  }

  &__time {
    color: var(--nl-text-2);
    font-size: var(--nl-font-caption);
  }

  &__author {
    font-size: var(--nl-font-h3);
    font-weight: 600;
    color: var(--nl-text-1);
    margin-bottom: $nl-space-2;
  }

  &__content {
    color: var(--nl-text-2);
    line-height: 1.6;
    margin-bottom: $nl-space-2;
  }

  &__tags {
    display: flex;
    flex-wrap: wrap;
    gap: $nl-space-2;
    margin-bottom: $nl-space-3;
  }

  &__tag {
    padding: 2px 10px;
    background: var(--nl-primary-light);
    color: var(--nl-primary-text);
    border-radius: $nl-radius-pill;
    font-size: var(--nl-font-caption);
  }

  &__reply {
    margin-top: $nl-space-3;
    padding: $nl-space-3;
    background: var(--nl-bg);
    border-radius: $nl-radius-chip;
    border-left: 3px solid var(--nl-primary);
  }

  &__reply-label {
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
    margin-bottom: $nl-space-1;
  }

  &__reply-body {
    color: var(--nl-text-1);
    line-height: 1.5;
  }

  &__form {
    margin-top: $nl-space-3;
    padding-top: $nl-space-3;
    border-top: 1px dashed var(--nl-divider);
  }

  &__textarea {
    width: 100%;
    padding: $nl-space-3;
    border: 1px solid var(--nl-divider);
    border-radius: $nl-radius-chip;
    font-size: var(--nl-font-body);
    font-family: inherit;
    color: var(--nl-text-1);
    background: var(--nl-bg);
    resize: vertical;
  }

  &__actions {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-top: $nl-space-2;
  }

  &__count {
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
  }

  &__appeal {
    margin-top: $nl-space-2;
  }

  &__appeal-btn {
    /* 普通形态触控下限 44px（老人模式只在 ≤767px 生效，陪诊员端不涉及） */
    min-height: 44px;
  }

  &__appeal-state {
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
  }
}
</style>
