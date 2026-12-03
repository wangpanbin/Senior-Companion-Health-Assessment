<script setup>
/**
 * 家属端全局老人 SOS 实时提醒监听器（挂载于 MobileLayout）
 *
 * 背景（issue #71）：SOS 上线时只通知在途陪诊员，而「老人跌倒时正在陪诊」是最少见的情形之一 ——
 * 没有在途订单时按下去，响的只有老人自己的手机。家属是这条通道的兜底接收人。
 *
 * - 仅在当前登录角色为 FAMILY 时建立 /sse/message 订阅；
 * - 只认 `ELDER_SOS_FAMILY`：与陪诊员侧 `ELDER_SOS` 分开，避免同一账号兼具两角色时串台；
 * - 收到后立即拉响双音警报铃声并弹出不可误触的全屏提醒；
 * - 支持一键跳转订单详情（无在途订单时没有跳转目标，只提供「已知晓」）。
 *
 * 铃声复用 `utils/sosAudio`：与老人端、陪诊员端同一套播放器，
 * 浏览器自动播放策略的限制与降级行为在那一处处理，不在这里重写一份。
 */
import { ref, computed, watch, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '@/store/modules/user'
import { subscribeSosAlert, markRead } from '@/api/message'
import { createSosAlarm } from '@/utils/sosAudio'
import { formatLocalDateTime } from '@/utils/visitVoucher'

const router = useRouter()
const userStore = useUserStore()

const active = ref(false)
const muted = ref(false)
const audioSupported = ref(true)
const receivedAt = ref('')
const currentAlert = ref(null)

const alarm = createSosAlarm({
  onAudioUnavailable: () => {
    audioSupported.value = false
  }
})

let subscription = null

const isFamilyOnline = computed(() => userStore.isLogin && userStore.isFamily)

function handleIncomingSos(payload) {
  currentAlert.value = {
    messageId: payload?.messageId ?? null,
    title: payload?.title || '老人紧急求助',
    content: payload?.content || '您绑定照护的老人发起了紧急求助，请立即联系确认安全。',
    bizId: payload?.bizId ?? null,
    // 无在途订单时后端 bizId / linkUrl 均为 null：没有可跳转的订单，
    // 此处留空让「立即查看订单」按钮整体不渲染，而不是给一个跳 404 的按钮
    linkUrl: payload?.linkUrl || (payload?.bizId ? `/family/order/${payload.bizId}` : '')
  }
  receivedAt.value = formatLocalDateTime(new Date())
  const res = alarm.start()
  audioSupported.value = res.supported
  muted.value = false
  active.value = true
}

function startListening() {
  stopListening()
  if (!isFamilyOnline.value) return
  subscription = subscribeSosAlert(handleIncomingSos, 'ELDER_SOS_FAMILY')
}

function stopListening() {
  subscription?.stop()
  subscription = null
  alarm.stop()
  active.value = false
  muted.value = false
}

function toggleMute() {
  if (!active.value || !audioSupported.value) return
  if (muted.value) {
    const res = alarm.start()
    audioSupported.value = res.supported
    muted.value = false
  } else {
    alarm.stop()
    muted.value = true
  }
}

function acknowledgeAndClose() {
  const msgId = currentAlert.value?.messageId
  alarm.stop()
  active.value = false
  muted.value = false
  if (msgId != null) {
    markRead(msgId).catch(() => {})
  }
}

function openOrderAndClose() {
  const target = currentAlert.value?.linkUrl
  acknowledgeAndClose()
  if (target) {
    router.push(target)
  }
}

watch(
  isFamilyOnline,
  (online) => {
    if (online) {
      startListening()
    } else {
      stopListening()
    }
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  stopListening()
  alarm.destroy()
})
</script>

<template>
  <el-dialog
    v-model="active"
    width="min(92vw, 440px)"
    top="12vh"
    :show-close="false"
    :close-on-click-modal="false"
    :close-on-press-escape="false"
    class="family-sos-dialog"
    append-to-body
  >
    <div
      v-if="currentAlert"
      class="family-sos"
      role="alertdialog"
      aria-modal="true"
      aria-labelledby="family-sos-title"
      aria-live="assertive"
    >
      <div class="family-sos__beacon" :class="{ 'is-ringing': !muted }">
        <svg
          viewBox="0 0 24 24"
          width="36"
          height="36"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <path d="M18 8a6 6 0 1 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" />
          <path d="M13.73 21a2 2 0 0 1-3.46 0" />
        </svg>
      </div>

      <h3 id="family-sos-title" class="family-sos__title">{{ currentAlert.title }}</h3>
      <p class="family-sos__content">{{ currentAlert.content }}</p>

      <div class="family-sos__meta">
        <span class="family-sos__meta-label">接收时间</span>
        <strong class="family-sos__meta-val is-num">{{ receivedAt }}</strong>
      </div>

      <p v-if="!audioSupported" class="family-sos__audio-tip">
        当前浏览器限制自动响铃，已为您弹出高优先级视觉提醒
      </p>

      <div class="family-sos__actions">
        <button
          v-if="currentAlert.linkUrl"
          type="button"
          class="family-sos__btn family-sos__btn--primary"
          @click="openOrderAndClose"
        >
          立即查看该订单
        </button>

        <button
          v-if="audioSupported"
          type="button"
          class="family-sos__btn family-sos__btn--mute"
          @click="toggleMute"
        >
          {{ muted ? '恢复警报铃声' : '暂停警报铃声' }}
        </button>

        <button
          type="button"
          class="family-sos__btn family-sos__btn--dismiss"
          @click="acknowledgeAndClose"
        >
          已知晓，关闭提醒
        </button>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped lang="scss">
@use '@/styles/variables.scss' as *;

.family-sos {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--nl-space-3);
  padding: var(--nl-space-2) 0;
  text-align: center;

  &__beacon {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 74px;
    height: 74px;
    color: var(--nl-text-inverse);
    background: var(--nl-danger);
    border-radius: 50%;
    box-shadow: 0 0 0 10px var(--nl-danger-bg);

    &.is-ringing {
      animation: family-sos-pulse 1.2s ease-in-out infinite;
    }
  }

  &__title {
    margin: 0;
    font-size: var(--nl-font-h1);
    font-weight: 700;
    color: var(--nl-danger-text);
  }

  &__content {
    margin: 0;
    font-size: var(--nl-font-body);
    line-height: var(--nl-lh-body);
    color: var(--nl-text-1);
  }

  &__meta {
    display: flex;
    align-items: center;
    justify-content: space-between;
    width: 100%;
    padding: var(--nl-space-2) var(--nl-space-3);
    background: var(--nl-bg-sunken);
    border: 1px solid var(--nl-border);
    border-radius: var(--nl-radius-sm);
  }

  &__meta-label {
    font-size: var(--nl-font-caption);
    color: var(--nl-text-2);
  }

  &__meta-val {
    font-size: var(--nl-font-body);
    font-weight: 600;
    color: var(--nl-text-1);
  }

  &__audio-tip {
    margin: 0;
    font-size: var(--nl-font-caption);
    color: var(--nl-warning-text);
  }

  &__actions {
    display: flex;
    flex-direction: column;
    gap: var(--nl-space-2);
    width: 100%;
    margin-top: var(--nl-space-1);
  }

  &__btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    min-height: 48px;
    padding: var(--nl-space-2) var(--nl-space-4);
    font-size: var(--nl-font-body);
    font-weight: 600;
    border-radius: var(--nl-radius-pill);
    cursor: pointer;

    &--primary {
      color: var(--nl-text-inverse);
      background: var(--nl-danger);
      border: none;
    }

    &--mute {
      color: var(--nl-text-1);
      background: var(--nl-bg-card);
      border: var(--nl-border-width) solid var(--nl-border-strong);
    }

    &--dismiss {
      color: var(--nl-text-2);
      background: var(--nl-bg-sunken);
      border: 1px solid var(--nl-border);
    }
  }
}

@keyframes family-sos-pulse {
  0%,
  100% {
    transform: scale(1);
    box-shadow: 0 0 0 8px var(--nl-danger-bg);
  }
  50% {
    transform: scale(1.06);
    box-shadow: 0 0 0 18px var(--nl-danger-bg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .family-sos__beacon.is-ringing {
    animation: none;
  }
}
</style>
