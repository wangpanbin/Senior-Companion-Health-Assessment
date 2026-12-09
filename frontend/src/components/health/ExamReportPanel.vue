<script setup>
/**
 * ExamReportPanel · 报告资料库面板（《设计定位》v1.0 · docs/api/18-exam-report.md）
 *
 * 既往检查报告 / 化验单的归档与出示。内嵌在健康档案页，自成一块，
 * 不占独立路由 —— 报告是「健康档案的一部分」，另开一页会让家属多跳一次。
 *
 * 合规要点：
 *   · 页面底部常驻免责声明（详情接口回的 disclaimer 直接展示，不另写文案）；
 *   · **不做任何解读**：只显示用户填的标题/医院/日期与原件本身，
 *     OCR 文字原样列出，不加「指标异常」之类的判断。
 *
 * 原件预览为什么走 blob：
 *   后端把报告列为受控类型，`/uploads/...` 直连 403；受控端点要 Bearer 令牌，
 *   而 `<img>` / `<iframe>` 带不上自定义头 —— 必须先 axios 取二进制再转 objectURL。
 */
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index.mjs'
import { ElMessageBox } from 'element-plus/es/components/message-box/index.mjs'
import { NlCard, NlEmpty, NlSkeleton, NlStatusChip } from '@/components'
import { uploadFile } from '@/api/file'
import {
  createExamReport,
  listExamReports,
  getExamReport,
  deleteExamReport,
  fetchExamReportObjectUrl
} from '@/api/examReport'

const props = defineProps({
  /** 老人档案 ID（父页面从 route.params.id 传入） */
  elderId: { type: [String, Number], required: true }
})

/** 允许上传的扩展名 —— 与后端 FileBizType.EXAM_REPORT 的白名单保持一致 */
const ACCEPT_EXT = ['pdf', 'jpg', 'jpeg', 'png']
const MAX_SIZE_MB = 10

const REPORT_TYPES = [
  { value: 'LAB', label: '化验' },
  { value: 'IMAGING', label: '影像' },
  { value: 'OTHER', label: '其他' }
]

const list = ref([])
const loading = ref(false)
const loadError = ref(false)
const total = ref(0)

/* ---------------- 上传表单 ---------------- */
const uploadVisible = ref(false)
const submitting = ref(false)
const fileRef = ref(null)
const form = ref({ title: '', reportType: '', hospital: '', reportDate: '', remark: '' })
const pickedFile = ref(null)

/* ---------------- 详情预览 ---------------- */
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)
const previewUrl = ref('')
const previewError = ref(false)

const isPdf = computed(() => detail.value?.fileType === 'PDF')
/** 空态判断必须排除 loading 与 error（interaction-checklist §0.4） */
const isEmpty = computed(() => !loading.value && !loadError.value && list.value.length === 0)

async function load() {
  loading.value = true
  loadError.value = false
  try {
    const data = await listExamReports({ elderId: props.elderId, page: 1, size: 50 })
    list.value = data?.records || []
    total.value = data?.total || 0
  } catch {
    loadError.value = true
    list.value = []
  } finally {
    loading.value = false
  }
}

/* ---------------- 上传 ---------------- */

function openUpload() {
  form.value = { title: '', reportType: '', hospital: '', reportDate: '', remark: '' }
  pickedFile.value = null
  if (fileRef.value) fileRef.value.value = ''
  uploadVisible.value = true
}

function onFileChange(e) {
  const file = e.target.files?.[0] || null
  pickedFile.value = null
  if (!file) return

  const ext = (file.name.split('.').pop() || '').toLowerCase()
  if (!ACCEPT_EXT.includes(ext)) {
    ElMessage.warning('报告仅支持 PDF / JPG / PNG')
    e.target.value = ''
    return
  }
  // 前端预校验：超限不发请求（后端也有一道 ≤10MB 的防线）
  if (file.size > MAX_SIZE_MB * 1024 * 1024) {
    ElMessage.warning(`单个文件不超过 ${MAX_SIZE_MB}MB`)
    e.target.value = ''
    return
  }
  pickedFile.value = file
  // 标题自动带出文件名（去掉扩展名），省一次输入 —— 老人家属多半直接沿用
  if (!form.value.title) {
    form.value.title = file.name.replace(/\.[^.]+$/, '').slice(0, 100)
  }
}

async function submit() {
  if (submitting.value) return
  if (!pickedFile.value) {
    ElMessage.warning('请先选择报告文件')
    return
  }
  if (!form.value.title.trim()) {
    ElMessage.warning('请填写报告名称')
    return
  }
  submitting.value = true
  try {
    // ① 先上传拿 fileId（bizType 必须是 EXAM_REPORT，否则后端拒绝建档）
    const uploaded = await uploadFile(pickedFile.value, 'EXAM_REPORT')
    // ② 再建归档记录
    await createExamReport({
      elderId: Number(props.elderId),
      fileId: uploaded.fileId,
      title: form.value.title.trim(),
      reportType: form.value.reportType || undefined,
      hospital: form.value.hospital.trim() || undefined,
      reportDate: form.value.reportDate || undefined,
      remark: form.value.remark.trim() || undefined
    })
    ElMessage.success('已归档')
    uploadVisible.value = false
    await load()
  } catch {
    // 拦截器已弹错，这里不重复提示
  } finally {
    submitting.value = false
  }
}

/* ---------------- 详情 ---------------- */

async function openDetail(row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  releasePreview()
  previewError.value = false
  try {
    detail.value = await getExamReport(row.id)
    // 原件预览：失败不影响元信息与免责声明展示
    try {
      const { url } = await fetchExamReportObjectUrl(row.id)
      previewUrl.value = url
    } catch {
      previewError.value = true
    }
  } catch {
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

function releasePreview() {
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = ''
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除「${row.title}」的归档记录吗？删除后不影响已上传的原件文件。`,
      '删除确认',
      { type: 'warning', confirmButtonText: '确定删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await deleteExamReport(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}

function onDetailClosed() {
  releasePreview()
  detail.value = null
}

watch(() => props.elderId, load)
onMounted(load)
// 离开页面必须释放 blob，否则每次看报告都会常驻一份内存
onBeforeUnmount(releasePreview)

defineExpose({ reload: load })
</script>

<template>
  <NlCard title="报告资料库" :padding="12">
    <template #extra>
      <el-button type="primary" size="small" round @click="openUpload">上传报告</el-button>
    </template>

    <p class="report-tip">既往检查报告、化验单的集中归档，就诊时可直接出示给医生。</p>

    <NlSkeleton v-if="loading" :count="2" />

    <NlEmpty
      v-else-if="loadError"
      type="network"
      title="报告加载失败"
      action-text="重试"
      @action="load"
    />

    <NlEmpty
      v-else-if="isEmpty"
      type="empty"
      title="还没有归档报告"
      description="把纸质报告拍照或上传电子版，下次就诊就不用翻找了"
      action-text="上传报告"
      @action="openUpload"
    />

    <ul v-else class="report-list" role="list">
      <li v-for="r in list" :key="r.id" class="report-item">
        <div class="report-item__main">
          <div class="report-item__title">
            {{ r.title }}
            <NlStatusChip v-if="r.reportTypeLabel" tone="neutral" :text="r.reportTypeLabel" :icon="false" />
          </div>
          <div class="report-item__meta">
            <span v-if="r.hospital">{{ r.hospital }}</span>
            <span v-if="r.reportDate" class="is-num">{{ r.reportDate }}</span>
            <span class="is-num">{{ r.fileType }}</span>
          </div>
        </div>
        <div class="report-item__ops">
          <el-button size="small" round @click="openDetail(r)">查看</el-button>
          <el-button size="small" round type="danger" plain @click="remove(r)">删除</el-button>
        </div>
      </li>
    </ul>
    <p v-if="total > list.length" class="report-foot nl-caption nl-text-muted">
      仅显示最近 {{ list.length }} 份（共 {{ total }} 份）
    </p>

    <!-- ==================== 上传弹窗 ==================== -->
    <el-dialog v-model="uploadVisible" title="上传报告" width="92%" append-to-body>
      <el-form label-position="top">
        <el-form-item label="报告文件（PDF / JPG / PNG，≤10MB）" required>
          <input ref="fileRef" type="file" accept=".pdf,.jpg,.jpeg,.png" @change="onFileChange" />
        </el-form-item>
        <el-form-item label="报告名称" required>
          <el-input v-model="form.title" maxlength="100" show-word-limit placeholder="如：血常规" />
        </el-form-item>
        <el-form-item label="报告类别">
          <el-select v-model="form.reportType" clearable placeholder="可不选">
            <el-option v-for="t in REPORT_TYPES" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="出具医院">
          <el-input v-model="form.hospital" maxlength="100" placeholder="可不填" />
        </el-form-item>
        <el-form-item label="报告日期">
          <el-date-picker v-model="form.reportDate" type="date" value-format="YYYY-MM-DD" placeholder="可不填" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" maxlength="200" placeholder="可不填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">归档</el-button>
      </template>
    </el-dialog>

    <!-- ==================== 详情 / 预览抽屉 ==================== -->
    <el-drawer v-model="detailVisible" title="报告详情" size="92%" @closed="onDetailClosed">
      <NlSkeleton v-if="detailLoading" :count="3" />
      <template v-else-if="detail">
        <h3 class="detail-title">{{ detail.title }}</h3>
        <ul class="detail-meta">
          <li v-if="detail.reportTypeLabel"><span>类别</span><span>{{ detail.reportTypeLabel }}</span></li>
          <li v-if="detail.hospital"><span>医院</span><span>{{ detail.hospital }}</span></li>
          <li v-if="detail.reportDate"><span>报告日期</span><span class="is-num">{{ detail.reportDate }}</span></li>
          <li v-if="detail.uploadByName"><span>上传人</span><span>{{ detail.uploadByName }}</span></li>
          <li v-if="detail.remark"><span>备注</span><span>{{ detail.remark }}</span></li>
        </ul>

        <!-- 原件预览 -->
        <div class="preview">
          <p class="preview__cap nl-caption nl-text-muted">报告原件</p>
          <NlEmpty v-if="previewError" type="network" title="原件加载失败" description="请稍后重试或重新上传" />
          <img v-else-if="previewUrl && !isPdf" :src="previewUrl" alt="报告原件" class="preview__img" />
          <iframe v-else-if="previewUrl && isPdf" :src="previewUrl" class="preview__pdf" title="报告原件" />
          <NlSkeleton v-else :count="2" />
        </div>

        <!-- OCR 原样文字：有才显示，不做任何解读 -->
        <div v-if="detail.ocrText" class="ocr">
          <p class="preview__cap nl-caption nl-text-muted">报告文字（原样归档，系统不做解读）</p>
          <pre class="ocr__text">{{ detail.ocrText }}</pre>
        </div>

        <!-- 免责声明常驻（接口下发，不在前端另写文案） -->
        <p v-if="detail.disclaimer" class="disclaimer">{{ detail.disclaimer }}</p>
      </template>
    </el-drawer>
  </NlCard>
</template>

<style scoped lang="scss">
@use '@/styles/variables.scss' as *;

.report-tip {
  margin: 0 0 var(--nl-space-3);
  font-size: var(--nl-font-caption);
  line-height: var(--nl-lh-caption);
  color: var(--nl-text-3);
}

.report-list {
  padding: 0;
  margin: 0;
  list-style: none;
}

.report-item {
  display: flex;
  gap: var(--nl-space-3);
  align-items: center;
  padding: var(--nl-space-3) 0;
  border-top: 1px solid var(--nl-divider);

  &:first-child {
    border-top: none;
  }

  &__main {
    flex: 1;
    min-width: 0;
  }

  &__title {
    display: flex;
    gap: 6px;
    align-items: center;
    font-size: var(--nl-font-body);
    font-weight: 600;
    line-height: var(--nl-lh-body);
    color: var(--nl-text-1);
  }

  &__meta {
    display: flex;
    flex-wrap: wrap;
    gap: var(--nl-space-2);
    margin-top: 2px;
    font-size: var(--nl-font-caption);
    line-height: var(--nl-lh-caption);
    color: var(--nl-text-3);
    font-variant-numeric: tabular-nums;
  }

  &__ops {
    display: flex;
    flex-shrink: 0;
    gap: var(--nl-space-2);
  }
}

.report-foot {
  margin: var(--nl-space-2) 0 0;
  text-align: center;
}

.detail-title {
  margin: 0 0 var(--nl-space-3);
  font-size: var(--nl-font-h2);
  line-height: var(--nl-lh-h2);
  color: var(--nl-text-1);
}

.detail-meta {
  padding: 0;
  margin: 0 0 var(--nl-space-4);
  list-style: none;

  li {
    display: flex;
    gap: var(--nl-space-3);
    padding: 6px 0;
    font-size: var(--nl-font-body);
    line-height: var(--nl-lh-body);

    span:first-child {
      flex-shrink: 0;
      width: 72px;
      color: var(--nl-text-3);
    }

    span:last-child {
      color: var(--nl-text-1);
      word-break: break-all;
    }
  }
}

.preview {
  margin-bottom: var(--nl-space-4);

  &__cap {
    margin: 0 0 var(--nl-space-2);
  }

  &__img {
    width: 100%;
    border: 1px solid var(--nl-border);
    border-radius: var(--nl-radius-sm);
  }

  &__pdf {
    width: 100%;
    height: 60vh;
    border: 1px solid var(--nl-border);
    border-radius: var(--nl-radius-sm);
  }
}

.ocr {
  margin-bottom: var(--nl-space-4);

  &__text {
    max-height: 240px;
    padding: var(--nl-space-3);
    margin: 0;
    overflow: auto;
    font-family: var(--nl-font-num);
    font-size: var(--nl-font-caption);
    line-height: var(--nl-lh-caption);
    color: var(--nl-text-2);
    white-space: pre-wrap;
    background: var(--nl-bg-sunken);
    border-radius: var(--nl-radius-sm);
  }
}

/* 免责声明：浅琥珀底 + 琥珀字，与页面级免责条同一视觉语言（§5.2） */
.disclaimer {
  padding: var(--nl-space-3);
  margin: 0;
  font-size: var(--nl-font-caption);
  line-height: var(--nl-lh-caption);
  color: var(--nl-state-warn);
  background: var(--nl-state-warn-bg);
  border-radius: var(--nl-radius-sm);
}
</style>
