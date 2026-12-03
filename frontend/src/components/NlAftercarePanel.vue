<script setup>
/**
 * NlAftercarePanel · 诊后清单只读面板（ADR-0027 · docs/api/16-aftercare.md）
 *
 * 纯展示组件：**不发任何请求**，写操作全部以事件抛给调用方。
 * 家属端订单详情（可写）与老人端健康页（只读）共用同一份渲染，
 * 差别只在 `editable` 这一个 prop —— 两处各写一套必然分叉。
 *
 * ⚠️ 合规：展示面必须带免责句；平台文案不得出现「建议服用 / 推荐剂量 / 诊断为」。
 * ⚠️ 附件不可直连：`/uploads/**` 对 AFTERCARE_REPORT 一律 403，
 *    点开必须由调用方走 fetchReportAttachmentUrl 取 blob URL。
 */
import { computed } from 'vue'
import NlEmpty from '@/components/NlEmpty.vue'
import NlSkeleton from '@/components/NlSkeleton.vue'
import {
  AFTERCARE_DISCLAIMER,
  AFTERCARE_LIMITS,
  adviceTypeText,
  checklistCounts,
  followupPeriodText,
  followupStatusText,
  isChecklistBlank,
  isFollowupFinal
} from '@/utils/aftercare'

const props = defineProps({
  /** 已 normalizeChecklist 的清单；尚未创建传 null */
  checklist: { type: Object, default: null },
  /**
   * 能否写。**一律用后端下发的 checklist.editable**（订单状态门禁 + 角色），
   * 前端不自己判状态 —— 自己判就会和后端 13002 的口径分叉。
   */
  editable: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  error: { type: Boolean, default: false }
})

const emit = defineEmits([
  /** 清单未创建时点「开始记录」 */
  'create',
  /** 加载失败重试 */
  'retry',
  /** (kind) kind ∈ report | advice | followup */
  'add',
  /** (kind, item) */
  'edit',
  /** (kind, item) */
  'remove',
  /** (followup, status) status ∈ DONE | CANCELLED */
  'mark',
  /** (report) 触发文件选择，由调用方上传 */
  'upload',
  /** (report, attachment) 受控读取，调用方负责取 blob URL */
  'open',
  'edit-remark'
])

const counts = computed(() => checklistCounts(props.checklist))
const blank = computed(() => isChecklistBlank(props.checklist))

/** 医院 · 科室 拼一行；两者都空时返回空串（模板据此不渲染这一行） */
function placeLine(item) {
  return [item?.hospital, item?.department].filter(Boolean).join(' · ')
}

/** 频次 · 时间点 拼一行 */
function doseLine(item) {
  return [item?.frequency, item?.timePoints].filter(Boolean).join(' · ')
}

/** 复诊状态 → 色调类名（is-pending / is-done / is-cancelled） */
function statusClass(status) {
  return 'is-' + String(status || 'PENDING').toLowerCase()
}
</script>

<template>
  <div class="nl-aftercare">
    <NlSkeleton v-if="loading" :count="3" />

    <NlEmpty
      v-else-if="error"
      type="network"
      title="诊后清单加载失败"
      description="请检查网络后重试"
      action-text="重试"
      @action="emit('retry')"
    />

    <NlEmpty
      v-else-if="!checklist"
      title="还没有诊后清单"
      :description="
        editable ? '可记录检查报告、医嘱要点与复诊时间' : '家属或陪诊员记录后会显示在这里'
      "
      :action-text="editable ? '开始记录' : ''"
      @action="emit('create')"
    />

    <template v-else>
      <p class="nl-aftercare__disclaimer">{{ AFTERCARE_DISCLAIMER }}</p>

      <!-- 只读且全空：一句话交代，不摊三个空区块 -->
      <NlEmpty
        v-if="blank && !editable"
        title="还没有记录"
        description="家属或陪诊员记录后会显示在这里"
      />

      <template v-else>
        <!-- 整体备注 -->
        <section class="nl-aftercare__block">
          <header class="nl-aftercare__head">
            <h4 class="nl-aftercare__title">整体备注</h4>
            <el-button v-if="editable" link type="primary" @click="emit('edit-remark')">
              {{ checklist.remark ? '修改' : '添加' }}
            </el-button>
          </header>
          <p v-if="checklist.remark" class="nl-aftercare__text">{{ checklist.remark }}</p>
          <p v-else class="nl-aftercare__muted">未填写</p>
        </section>

        <!-- 检查报告 -->
        <section class="nl-aftercare__block">
          <header class="nl-aftercare__head">
            <h4 class="nl-aftercare__title">
              检查报告
              <span class="nl-aftercare__count is-num">{{ counts.reports }}</span>
            </h4>
            <el-button
              v-if="editable"
              link
              type="primary"
              :disabled="counts.reports >= AFTERCARE_LIMITS.reportMax"
              @click="emit('add', 'report')"
            >
              添加
            </el-button>
          </header>
          <ul v-if="checklist.reports.length" class="nl-aftercare__list">
            <li v-for="item in checklist.reports" :key="item.id" class="nl-aftercare__item">
              <div class="nl-aftercare__row">
                <span class="nl-aftercare__name">{{ item.itemName }}</span>
                <span v-if="item.examDate" class="nl-aftercare__meta is-num">
                  {{ item.examDate }}
                </span>
              </div>
              <p v-if="placeLine(item)" class="nl-aftercare__meta">{{ placeLine(item) }}</p>
              <p v-if="item.resultText" class="nl-aftercare__text">{{ item.resultText }}</p>
              <p v-if="item.referenceRange" class="nl-aftercare__meta">
                参考范围：{{ item.referenceRange }}
              </p>
              <div class="nl-aftercare__ops">
                <el-button
                  v-for="(att, i) in item.attachments || []"
                  :key="att.fileId || i"
                  link
                  type="primary"
                  @click="emit('open', item, att)"
                >
                  附件 {{ i + 1 }}
                </el-button>
                <template v-if="editable">
                  <el-button
                    link
                    type="primary"
                    :disabled="(item.attachments?.length || 0) >= AFTERCARE_LIMITS.attachmentMax"
                    @click="emit('upload', item)"
                  >
                    上传附件
                  </el-button>
                  <el-button link type="primary" @click="emit('edit', 'report', item)">
                    编辑
                  </el-button>
                  <el-button link type="danger" @click="emit('remove', 'report', item)">
                    删除
                  </el-button>
                </template>
              </div>
            </li>
          </ul>
          <p v-else class="nl-aftercare__muted">未记录</p>
        </section>

        <!-- 医嘱要点 -->
        <section class="nl-aftercare__block">
          <header class="nl-aftercare__head">
            <h4 class="nl-aftercare__title">
              医嘱要点
              <span class="nl-aftercare__count is-num">{{ counts.advices }}</span>
            </h4>
            <el-button
              v-if="editable"
              link
              type="primary"
              :disabled="counts.advices >= AFTERCARE_LIMITS.adviceMax"
              @click="emit('add', 'advice')"
            >
              添加
            </el-button>
          </header>
          <ul v-if="checklist.advices.length" class="nl-aftercare__list">
            <li v-for="item in checklist.advices" :key="item.id" class="nl-aftercare__item">
              <div class="nl-aftercare__row">
                <span class="nl-aftercare__tag">
                  {{ adviceTypeText(item.adviceType, item.adviceTypeLabel) }}
                </span>
                <span v-if="item.medicineName" class="nl-aftercare__name">
                  {{ item.medicineName }}
                </span>
              </div>
              <p v-if="doseLine(item)" class="nl-aftercare__meta">{{ doseLine(item) }}</p>
              <p class="nl-aftercare__text">{{ item.content }}</p>
              <div v-if="editable" class="nl-aftercare__ops">
                <el-button link type="primary" @click="emit('edit', 'advice', item)">
                  编辑
                </el-button>
                <el-button link type="danger" @click="emit('remove', 'advice', item)">
                  删除
                </el-button>
              </div>
            </li>
          </ul>
          <p v-else class="nl-aftercare__muted">未记录</p>
        </section>

        <!-- 复诊 -->
        <section class="nl-aftercare__block">
          <header class="nl-aftercare__head">
            <h4 class="nl-aftercare__title">
              复诊
              <span class="nl-aftercare__count is-num">{{ counts.followups }}</span>
            </h4>
            <el-button
              v-if="editable"
              link
              type="primary"
              :disabled="counts.followups >= AFTERCARE_LIMITS.followupMax"
              @click="emit('add', 'followup')"
            >
              添加
            </el-button>
          </header>
          <ul v-if="checklist.followups.length" class="nl-aftercare__list">
            <li v-for="item in checklist.followups" :key="item.id" class="nl-aftercare__item">
              <div class="nl-aftercare__row">
                <span class="nl-aftercare__name is-num">{{ item.followupDate }}</span>
                <span v-if="item.period" class="nl-aftercare__meta">
                  {{ followupPeriodText(item.period, item.periodLabel) }}
                </span>
                <span class="nl-aftercare__status" :class="statusClass(item.status)">
                  {{ followupStatusText(item.status, item.statusLabel) }}
                </span>
              </div>
              <p v-if="placeLine(item)" class="nl-aftercare__meta">{{ placeLine(item) }}</p>
              <p v-if="item.remark" class="nl-aftercare__text">{{ item.remark }}</p>
              <div v-if="editable" class="nl-aftercare__ops">
                <!-- DONE / CANCELLED 是终态：内容与状态都不可再改（13006），只留删除 -->
                <template v-if="!isFollowupFinal(item.status)">
                  <el-button link type="primary" @click="emit('mark', item, 'DONE')">
                    已复诊
                  </el-button>
                  <el-button link type="warning" @click="emit('mark', item, 'CANCELLED')">
                    取消复诊
                  </el-button>
                  <el-button link type="primary" @click="emit('edit', 'followup', item)">
                    编辑
                  </el-button>
                </template>
                <el-button link type="danger" @click="emit('remove', 'followup', item)">
                  删除
                </el-button>
              </div>
            </li>
          </ul>
          <p v-else class="nl-aftercare__muted">未记录</p>
        </section>
      </template>
    </template>
  </div>
</template>

<style scoped lang="scss">
@use '@/styles/variables.scss' as *;

.nl-aftercare {
  display: flex;
  flex-direction: column;
  gap: var(--nl-space-4);

  &__disclaimer {
    margin: 0;
    padding: var(--nl-space-2) var(--nl-space-3);
    font-size: var(--nl-font-caption);
    line-height: var(--nl-lh-caption);
    color: var(--nl-state-warn);
    background: var(--nl-state-warn-bg);
    border-radius: var(--nl-radius-sm);
  }

  &__block {
    display: flex;
    flex-direction: column;
    gap: var(--nl-space-2);
  }

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--nl-space-2);
  }

  &__title {
    margin: 0;
    font-size: var(--nl-font-h3);
    font-weight: 600;
    color: var(--nl-text-1);
  }

  &__count {
    margin-left: var(--nl-space-1);
    font-size: var(--nl-font-caption);
    font-weight: 600;
    color: var(--nl-text-2);
  }

  &__list {
    display: flex;
    flex-direction: column;
    gap: var(--nl-space-2);
    padding: 0;
    margin: 0;
    list-style: none;
  }

  &__item {
    padding: var(--nl-space-3);
    background: var(--nl-bg-sunken);
    border: 1px solid var(--nl-border);
    border-radius: var(--nl-radius-sm);
  }

  &__row {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: var(--nl-space-2);
  }

  &__name {
    font-size: var(--nl-font-body);
    font-weight: 600;
    color: var(--nl-text-1);
  }

  &__meta {
    margin: 2px 0 0;
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
  }

  &__text {
    margin: 4px 0 0;
    font-size: var(--nl-font-body);
    line-height: var(--nl-lh-body);
    color: var(--nl-text-1);
    white-space: pre-wrap;
  }

  &__muted {
    margin: 0;
    font-size: var(--nl-font-caption);
    color: var(--nl-text-3);
  }

  &__tag {
    padding: 2px 10px;
    font-size: var(--nl-font-caption);
    color: var(--nl-primary-text);
    background: var(--nl-primary-light);
    border-radius: var(--nl-radius-pill);
  }

  /* 复诊状态三档：走状态色，不自配色 */
  &__status {
    margin-left: auto;
    padding: 2px 10px;
    font-size: var(--nl-font-caption);
    font-weight: 600;
    border-radius: var(--nl-radius-pill);

    &.is-pending {
      color: var(--nl-state-warn);
      background: var(--nl-state-warn-bg);
    }

    &.is-done {
      color: var(--nl-state-done);
      background: var(--nl-state-done-bg);
    }

    &.is-cancelled {
      color: var(--nl-state-pending);
      background: var(--nl-state-pending-bg);
    }
  }

  /* 操作区：el-button link 的触控高度由全局令牌抬到 --nl-touch-min */
  &__ops {
    display: flex;
    flex-wrap: wrap;
    gap: var(--nl-space-1);
    margin-top: var(--nl-space-2);

    :deep(.el-button) {
      min-height: var(--nl-touch-min);
      margin-left: 0;
    }
  }
}
</style>
