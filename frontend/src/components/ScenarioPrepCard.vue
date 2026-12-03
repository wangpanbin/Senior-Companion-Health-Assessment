<script setup>
/**
 * ScenarioPrepCard · 场景准备清单（V8 · docs/api/17-service-scenario.md）
 *
 * 挂在订单详情上，展示「这单选了哪个场景」以及该场景的**准备事项**与**提醒项**。
 *
 * 三个设计决定：
 *
 * 1. **场景名从 /api/scenario 解析，不从订单 VO 取。** 订单只存 scenarioCode，
 *    名称是产品文案、会改。前端本来就要拉目录（且要拿准备事项），按 code 匹配零成本。
 *
 * 2. **勾选态存 localStorage，不进后端。** 本期「事项是否已准备」是纯个人备忘，
 *    一家人可能各自在手机上看；落库会让「谁勾的」变成一个新的权限与并发问题，
 *    收益远小于成本（接口文档 §5 已声明本期不做服务端完成态）。
 *    key 按订单隔离：换了订单不该继承上一单的勾选。
 *
 * 3. **没有准备好 / 加载失败就整卡不渲染。** 场景是可选增强，不该因为它失败
 *    在订单详情上留一块「加载失败」的空白 —— 那不是核心信息。
 */
import { ref, computed, onMounted, watch } from 'vue'
import { NlCard } from '@/components'
import { listScenarios } from '@/api/scenario'

const props = defineProps({
  /** 订单 ID（用于隔离本地勾选态） */
  orderId: { type: [String, Number], required: true },
  /** 订单所选场景编码；为空表示未选场景，整卡不渲染 */
  scenarioCode: { type: String, default: '' }
})

const catalogue = ref([])
const checked = ref({})

const scenario = computed(() => {
  if (!props.scenarioCode) return null
  return catalogue.value.find((s) => s.code === props.scenarioCode) || null
})

/** 平铺列表按 kind 拆成两组；后端刻意不分组（分组是展示决策） */
const prepItems = computed(() =>
  (scenario.value?.prepItems || []).filter((i) => i.kind === 'PREP')
)
const remindItems = computed(() =>
  (scenario.value?.prepItems || []).filter((i) => i.kind === 'REMIND')
)

const storageKey = computed(() => `nl_scenario_prep:${props.orderId}`)

function loadChecked() {
  try {
    const raw = localStorage.getItem(storageKey.value)
    checked.value = raw ? JSON.parse(raw) : {}
  } catch {
    // 存储不可用（隐私模式 / 配额满）不该影响清单展示，只是勾选不记住
    checked.value = {}
  }
}

function toggle(item) {
  const key = `${item.kind}:${item.title}`
  checked.value = { ...checked.value, [key]: !checked.value[key] }
  try {
    localStorage.setItem(storageKey.value, JSON.stringify(checked.value))
  } catch {
    /* 存不下就只保留在内存里 */
  }
}

function isChecked(item) {
  return !!checked.value[`${item.kind}:${item.title}`]
}

async function load() {
  if (!props.scenarioCode) return
  try {
    catalogue.value = (await listScenarios()) || []
  } catch {
    // 整卡不渲染（见文件头第 3 条）
    catalogue.value = []
  }
}

watch(() => props.scenarioCode, (v) => { if (v) load() })
watch(storageKey, loadChecked)
onMounted(() => {
  loadChecked()
  load()
})
</script>

<template>
  <NlCard v-if="scenario" title="场景准备清单" :padding="12" class="scenario-card">
    <div class="sc-head">
      <span class="sc-badge">{{ scenario.name }}</span>
      <span v-if="scenario.audience" class="sc-audience">{{ scenario.audience }}</span>
    </div>
    <p class="sc-summary">{{ scenario.summary }}</p>

    <section v-if="prepItems.length" class="sc-group">
      <h4 class="sc-group__title">出门前</h4>
      <ul class="sc-list" role="list">
        <li
          v-for="item in prepItems"
          :key="item.title"
          :class="['sc-item', { 'is-done': isChecked(item) }]"
          @click="toggle(item)"
        >
          <span class="sc-box" aria-hidden="true">{{ isChecked(item) ? '✓' : '' }}</span>
          <span class="sc-body">
            <span class="sc-title">{{ item.title }}</span>
            <span v-if="item.detail" class="sc-detail">{{ item.detail }}</span>
          </span>
        </li>
      </ul>
    </section>

    <section v-if="remindItems.length" class="sc-group">
      <h4 class="sc-group__title">路上注意</h4>
      <ul class="sc-list" role="list">
        <li
          v-for="item in remindItems"
          :key="item.title"
          :class="['sc-item', { 'is-done': isChecked(item) }]"
          @click="toggle(item)"
        >
          <span class="sc-box" aria-hidden="true">{{ isChecked(item) ? '✓' : '' }}</span>
          <span class="sc-body">
            <span class="sc-title">{{ item.title }}</span>
            <span v-if="item.detail" class="sc-detail">{{ item.detail }}</span>
          </span>
        </li>
      </ul>
    </section>

    <p class="sc-foot">勾选只保存在本机，方便您自己核对。</p>
  </NlCard>
</template>

<style scoped lang="scss">
.sc-head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--nl-space-2);
  align-items: center;
}

.sc-badge {
  padding: 2px 10px;
  font-size: var(--nl-font-caption);
  font-weight: 600;
  line-height: var(--nl-lh-caption);
  color: var(--nl-primary);
  background: var(--nl-primary-light);
  border-radius: var(--nl-radius-pill);
}

.sc-audience {
  font-size: var(--nl-font-caption);
  line-height: var(--nl-lh-caption);
  color: var(--nl-text-3);
}

.sc-summary {
  margin: var(--nl-space-2) 0 var(--nl-space-3);
  font-size: var(--nl-font-caption);
  line-height: var(--nl-lh-caption);
  color: var(--nl-text-2);
}

.sc-group {
  & + & {
    margin-top: var(--nl-space-4);
  }

  &__title {
    margin: 0 0 var(--nl-space-2);
    font-size: var(--nl-font-micro);
    font-weight: 600;
    color: var(--nl-text-3);
    letter-spacing: 0.04em;
  }
}

.sc-list {
  padding: 0;
  margin: 0;
  list-style: none;
}

.sc-item {
  display: flex;
  gap: var(--nl-space-3);
  align-items: flex-start;
  padding: var(--nl-space-3) 0;
  cursor: pointer;
  border-top: 1px solid var(--nl-divider);

  &:first-child {
    border-top: none;
  }

  &.is-done .sc-title {
    color: var(--nl-text-3);
    text-decoration: line-through;
  }
}

.sc-box {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  margin-top: 1px;
  font-size: 13px;
  color: #fff;
  background: var(--nl-border);
  border-radius: var(--nl-radius-sm);

  .is-done & {
    background: var(--nl-state-done);
  }
}

.sc-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  gap: 2px;
}

.sc-title {
  font-size: var(--nl-font-body);
  font-weight: 500;
  line-height: var(--nl-lh-body);
  color: var(--nl-text-1);
}

.sc-detail {
  font-size: var(--nl-font-caption);
  line-height: var(--nl-lh-caption);
  color: var(--nl-text-3);
}

.sc-foot {
  margin: var(--nl-space-3) 0 0;
  font-size: var(--nl-font-micro);
  line-height: var(--nl-lh-micro);
  color: var(--nl-text-4);
}
</style>
