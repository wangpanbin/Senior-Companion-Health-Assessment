<script setup>
/**
 * NlAftercareEditor · 诊后清单条目编辑弹窗（ADR-0027 · docs/api/16-aftercare.md）
 *
 * 一个弹窗四种模式：report / advice / followup / remark。
 * 之所以不拆成四个组件：四份表单的提交/校验/取消骨架完全一样，
 * 拆开就是把同一段交互复制四遍。
 *
 * 本组件**不发请求**：校验通过后 emit('submit', payload)，由调用方落库并回填。
 *
 * ## 校验分工（只有一处真源）
 *
 * 1. `el-form rules` 只管必填 —— 让错误落在字段上而不是飘一句 toast；
 * 2. 长度上限靠 `maxlength` 硬截断，取值来自 `AFTERCARE_LIMITS`；
 * 3. 跨字段规则（复诊日期不得早于今天、类型枚举合法性）走
 *    `utils/aftercare` 的 `validate*Form` —— 与单测共用同一份实现。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index.mjs'
import {
  ADVICE_TYPE_OPTIONS,
  AFTERCARE_DISCLAIMER,
  AFTERCARE_LIMITS,
  FOLLOWUP_PERIOD_OPTIONS,
  todayDateString,
  validateAdviceForm,
  validateFollowupForm,
  validateRemark,
  validateReportForm
} from '@/utils/aftercare'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** report | advice | followup | remark */
  mode: { type: String, default: 'report' },
  /** 编辑时传条目副本（调用方负责浅拷贝，避免直接改列表里的对象） */
  initial: { type: Object, default: null },
  /** 调用方的写锁：保存中时禁用重复提交 */
  submitting: { type: Boolean, default: false }
})

const emit = defineEmits(['update:modelValue', 'submit'])

const visible = computed({
  get: () => props.modelValue,
  set: (val) => emit('update:modelValue', val)
})

const formRef = ref(null)
/** 复诊日期下限：打开弹窗时取一次本机今天 */
const today = ref(todayDateString())

/** 各模式的空表单骨架（键集合即该模式允许提交的字段） */
function blankForm(mode) {
  if (mode === 'report') {
    return {
      itemName: '',
      resultText: '',
      referenceRange: '',
      examDate: '',
      hospital: '',
      department: ''
    }
  }
  if (mode === 'advice') {
    return {
      adviceType: 'MEDICATION',
      medicineName: '',
      frequency: '',
      timePoints: '',
      content: ''
    }
  }
  if (mode === 'followup') {
    return {
      followupDate: '',
      period: 'ANY',
      hospital: '',
      department: '',
      remark: ''
    }
  }
  return { remark: '' }
}

const form = ref(blankForm('report'))

function resetForm() {
  const base = blankForm(props.mode)
  const src = props.initial || {}
  form.value = Object.fromEntries(Object.keys(base).map((key) => [key, src[key] ?? base[key]]))
}

watch(
  () => [props.modelValue, props.mode, props.initial],
  ([open]) => {
    if (!open) return
    today.value = todayDateString()
    resetForm()
  },
  { immediate: true }
)

/**
 * 类型切走「用药」时清掉药名 / 频次 / 时间点。
 *
 * 不清的话：先填了用药要点、再改成「注意事项」，那三个隐藏字段仍带着值提交上去，
 * 列表上就会出现一条「注意事项」下面挂着药名的脏数据。
 */
watch(
  () => form.value.adviceType,
  (type) => {
    if (type === 'MEDICATION') return
    form.value.medicineName = ''
    form.value.frequency = ''
    form.value.timePoints = ''
  }
)

/** 复诊日期不得早于今天（后端 13005）；日期选择器同步禁用过去的日子 */
function disabledPastDate(date) {
  return date < new Date(today.value + 'T00:00:00')
}

function dateValidator(_rule, value, callback) {
  const err = validateFollowupForm({ followupDate: value }, today.value)
  if (err) {
    callback(new Error(err))
    return
  }
  callback()
}

/** 只管必填：让错误落在字段上。长度与跨字段规则另有出处（见文件头） */
const rules = computed(() => {
  if (props.mode === 'report') {
    return {
      itemName: [{ required: true, message: '请填写检查项目名', trigger: 'blur' }]
    }
  }
  if (props.mode === 'advice') {
    return {
      adviceType: [{ required: true, message: '请选择要点类型', trigger: 'change' }],
      content: [{ required: true, message: '请填写要点正文', trigger: 'blur' }]
    }
  }
  if (props.mode === 'followup') {
    return {
      followupDate: [
        { required: true, message: '请选择复诊日期', trigger: 'change' },
        { validator: dateValidator, trigger: 'change' }
      ]
    }
  }
  return {}
})

const title = computed(() => {
  const editing = !!props.initial?.id
  if (props.mode === 'report') return editing ? '编辑检查报告' : '添加检查报告'
  if (props.mode === 'advice') return editing ? '编辑医嘱要点' : '添加医嘱要点'
  if (props.mode === 'followup') return editing ? '编辑复诊' : '添加复诊'
  return '整体备注'
})

/** 跨字段 / 枚举 / 长度兜底校验：与单测共用 utils/aftercare 的同一份实现 */
const FORM_VALIDATOR = {
  report: (f) => validateReportForm(f),
  advice: (f) => validateAdviceForm(f),
  followup: (f) => validateFollowupForm(f, today.value),
  remark: (f) => validateRemark(f.remark)
}

async function submit() {
  if (props.submitting) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (valid === false) return
  const check = FORM_VALIDATOR[props.mode]
  const err = check ? check(form.value) : null
  if (err) {
    ElMessage.warning(err)
    return
  }
  emit('submit', { ...form.value })
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="title"
    width="min(94vw, 560px)"
    append-to-body
    destroy-on-close
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
      <!-- 检查报告 -->
      <template v-if="mode === 'report'">
        <el-form-item label="检查项目名" prop="itemName">
          <el-input
            v-model="form.itemName"
            :maxlength="AFTERCARE_LIMITS.itemName"
            show-word-limit
            placeholder="如：血常规"
          />
        </el-form-item>
        <el-form-item label="结果摘要" prop="resultText">
          <el-input
            v-model="form.resultText"
            type="textarea"
            :rows="3"
            :maxlength="AFTERCARE_LIMITS.resultText"
            show-word-limit
            placeholder="照抄报告上的文字结论"
          />
        </el-form-item>
        <el-form-item label="参考范围" prop="referenceRange">
          <el-input
            v-model="form.referenceRange"
            :maxlength="AFTERCARE_LIMITS.referenceRange"
            placeholder="报告上印的参考范围，可空"
          />
        </el-form-item>
        <el-form-item label="检查日期" prop="examDate">
          <el-date-picker
            v-model="form.examDate"
            type="date"
            value-format="yyyy-MM-dd"
            placeholder="选择日期"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="医院" prop="hospital">
          <el-input v-model="form.hospital" :maxlength="AFTERCARE_LIMITS.hospital" />
        </el-form-item>
        <el-form-item label="科室" prop="department">
          <el-input v-model="form.department" :maxlength="AFTERCARE_LIMITS.department" />
        </el-form-item>
      </template>

      <!-- 医嘱要点 -->
      <template v-else-if="mode === 'advice'">
        <el-form-item label="要点类型" prop="adviceType">
          <el-select v-model="form.adviceType" style="width: 100%">
            <el-option
              v-for="opt in ADVICE_TYPE_OPTIONS"
              :key="opt.key"
              :label="opt.label"
              :value="opt.key"
            />
          </el-select>
        </el-form-item>
        <template v-if="form.adviceType === 'MEDICATION'">
          <el-form-item label="药品名" prop="medicineName">
            <el-input
              v-model="form.medicineName"
              :maxlength="AFTERCARE_LIMITS.medicineName"
              placeholder="如：苯磺酸氨氯地平片"
            />
          </el-form-item>
          <el-form-item label="频次" prop="frequency">
            <el-input
              v-model="form.frequency"
              :maxlength="AFTERCARE_LIMITS.frequency"
              placeholder="如：每日两次"
            />
          </el-form-item>
          <el-form-item label="时间点" prop="timePoints">
            <el-input
              v-model="form.timePoints"
              :maxlength="AFTERCARE_LIMITS.timePoints"
              placeholder="如：08:00,20:00"
            />
          </el-form-item>
        </template>
        <el-form-item label="要点正文" prop="content">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="3"
            :maxlength="AFTERCARE_LIMITS.content"
            show-word-limit
            placeholder="按就诊医院交代的内容原样转述"
          />
        </el-form-item>
      </template>

      <!-- 复诊 -->
      <template v-else-if="mode === 'followup'">
        <el-form-item label="复诊日期" prop="followupDate">
          <el-date-picker
            v-model="form.followupDate"
            type="date"
            value-format="yyyy-MM-dd"
            :disabled-date="disabledPastDate"
            placeholder="选择日期"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="时段" prop="period">
          <el-select v-model="form.period" style="width: 100%">
            <el-option
              v-for="opt in FOLLOWUP_PERIOD_OPTIONS"
              :key="opt.key"
              :label="opt.label"
              :value="opt.key"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="医院" prop="hospital">
          <el-input v-model="form.hospital" :maxlength="AFTERCARE_LIMITS.hospital" />
        </el-form-item>
        <el-form-item label="科室" prop="department">
          <el-input v-model="form.department" :maxlength="AFTERCARE_LIMITS.department" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input
            v-model="form.remark"
            type="textarea"
            :rows="2"
            :maxlength="AFTERCARE_LIMITS.followupRemark"
            show-word-limit
          />
        </el-form-item>
      </template>

      <!-- 整体备注 -->
      <template v-else>
        <el-form-item label="备注" prop="remark">
          <el-input
            v-model="form.remark"
            type="textarea"
            :rows="4"
            :maxlength="AFTERCARE_LIMITS.remark"
            show-word-limit
          />
        </el-form-item>
      </template>
    </el-form>

    <p class="nl-aftercare-editor__disclaimer">{{ AFTERCARE_DISCLAIMER }}</p>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped lang="scss">
@use '@/styles/variables.scss' as *;

.nl-aftercare-editor__disclaimer {
  margin: var(--nl-space-2) 0 0;
  font-size: var(--nl-font-caption);
  line-height: var(--nl-lh-caption);
  color: var(--nl-state-warn);
}
</style>
