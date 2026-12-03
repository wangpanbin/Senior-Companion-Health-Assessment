<script setup>
/**
 * NlIconBox · 浅蓝底图标容器（docs/design/design.md §3.4 + 快捷入口）
 *
 * 48×48 圆角 12，浅蓝底，中心放 24×24 SVG 图标
 * tone 用于切换底色（快捷入口常用 primary，但预约/用药/进度 三色不同）
 */
import { TONES_BADGE, oneOf } from './nlEnumProps'

defineProps({
  size: { type: [String, Number], default: 48 },
  /** 底色档（与 NlAvatar / NlListRow 同一组；SCSS 里少一个分支就会静默无色） */
  tone: {
    type: String,
    default: 'primary',
    validator: oneOf(TONES_BADGE)
  },
  /** 圆度 12 / 14 / 999 */
  radius: { type: [String, Number], default: 12 }
})
</script>

<template>
  <span
    :class="['nl-iconbox', `is-${tone}`]"
    :style="{ width: `${size}px`, height: `${size}px`, borderRadius: `${radius}px` }"
  >
    <slot />
  </span>
</template>

<style scoped lang="scss">
@use '@/styles/variables.scss' as *;

.nl-iconbox {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;

  :deep(svg) {
    width: 24px;
    height: 24px;
  }

  // success / warning 原色在本组件浅底上只有 2.5:1 / 2.1:1，
  // 连非文字对比度的 3:1 都够不着，故一并走 *-text 令牌
  &.is-primary {
    background: var(--nl-primary-light);
    color: var(--nl-primary-text);
  }
  &.is-success {
    background: var(--nl-success-bg);
    color: var(--nl-success-text);
  }
  &.is-warning {
    background: var(--nl-warning-bg);
    color: var(--nl-warning-text);
  }
  &.is-danger {
    background: var(--nl-danger-bg);
    color: var(--nl-danger-text);
  }
  &.is-purple {
    background: var(--nl-purple-bg);
    color: var(--nl-purple-text);
  }
  &.is-info {
    background: var(--nl-info-bg);
    color: var(--nl-info-text);
  }
  &.is-neutral {
    background: var(--nl-neutral-chip);
    color: var(--nl-text-2);
  }
}
</style>
