<script setup lang="ts">
import { ref, watch } from 'vue'
import { Message, Modal } from '@arco-design/web-vue'
import { versionApi, type VersionDiff, type VersionItem } from '../../api/generation'
import { formatDateTime } from '../../utils/date'

const props = defineProps<{ appId: number; visible: boolean }>()
const emit = defineEmits<{ 'update:visible': [value: boolean]; rolledBack: [] }>()

const versions = ref<VersionItem[]>([])
const loading = ref(false)
const rollingBack = ref(false)
const comparing = ref(false)
const diff = ref<VersionDiff | null>(null)

watch(() => props.visible, async (open) => {
  diff.value = null
  if (open) {
    await load()
  }
})

async function load() {
  loading.value = true
  try {
    versions.value = await versionApi.list(props.appId)
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

function sourceLabel(version: VersionItem) {
  if (version.source === 'edit') return '点选修改'
  if (version.source === 'rollback') {
    return version.sourceVersionNo === null ? '回滚' : `回滚自 v${version.sourceVersionNo}`
  }
  return '生成'
}

function rollbackTitle(version: VersionItem, index: number) {
  if (version.abandoned) return '已被重试作废，不能回滚'
  if (isCurrent(index)) return '这已经是最新版本'
  return `回滚到 v${version.versionNo}`
}

function previousOf(index: number) {
  return versions.value[index + 1] ?? null
}

function isCurrent(index: number) {
  return index === 0
}

function formatBytes(bytes: number) {
  return bytes < 1024 ? `${bytes} B` : `${(bytes / 1024).toFixed(1)} KB`
}

async function compare(version: VersionItem, base: VersionItem) {
  comparing.value = true
  try {
    diff.value = await versionApi.diff(props.appId, version.versionNo, base.versionNo)
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    comparing.value = false
  }
}

function confirmRollback(version: VersionItem) {
  Modal.confirm({
    title: `回滚到 v${version.versionNo}`,
    content: `会用 v${version.versionNo} 的内容生成一个新版本，当前版本不会被删除，随时可以再切回来。`,
    okText: '回滚',
    cancelText: '取消',
    onOk: () => rollback(version),
  })
}

async function rollback(version: VersionItem) {
  rollingBack.value = true
  try {
    const result = await versionApi.rollback(props.appId, version.versionNo)
    Message.success(`已回滚到 v${version.versionNo}，生成 v${result.versionNo}`)
    emit('rolledBack')
    diff.value = null
    await load()
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    rollingBack.value = false
  }
}
</script>

<template>
  <a-modal
    :visible="visible"
    :footer="false"
    title="版本"
    width="760px"
    @cancel="emit('update:visible', false)"
  >
    <div v-if="diff" class="diff-view">
      <div class="diff-head">
        <a-button size="mini" type="text" @click="diff = null">← 返回版本列表</a-button>
        <span class="mono diff-title">
          {{ diff.baseVersionNo === null ? '（初始）' : `v${diff.baseVersionNo}` }}
          <span class="arrow">→</span>
          v{{ diff.versionNo }}
        </span>
        <span class="muted diff-note">左侧内容变成右侧内容</span>
      </div>
      <p v-if="diff.files.length === 0" class="muted empty">这两个版本内容一致。</p>
      <section v-for="file in diff.files" :key="file.path" class="diff-file">
        <header class="diff-file-head">
          <span class="mono">{{ file.path }}</span>
          <span class="muted">
            {{ file.status === 'added' ? '新增' : file.status === 'removed' ? '删除' : '修改' }}
            · <span class="added-count">+{{ file.added }}</span>
            <span class="removed-count">-{{ file.removed }}</span>
          </span>
        </header>
        <pre class="diff-body"><span
          v-for="(line, index) in file.lines"
          :key="index"
          class="diff-line"
          :class="line.type"
        >{{ line.type === 'added' ? '+ ' : line.type === 'removed' ? '- ' : '  ' }}{{ line.text }}
</span><span v-if="file.truncated" class="diff-line muted">… 其余行已省略</span></pre>
      </section>
    </div>

    <div v-else class="version-list">
      <p v-if="loading" class="muted empty">正在读取版本…</p>
      <p v-else-if="versions.length === 0" class="muted empty">还没有版本。</p>
      <p v-else class="list-hint muted">
        每一行是一个版本。「对比上一版」比较相邻两版；「回滚」会把该版内容复制成一个新版本。
      </p>
      <div
        v-for="(version, index) in versions"
        :key="version.id"
        class="version-row"
        :class="{ current: isCurrent(index), abandoned: version.abandoned }"
      >
        <span class="mono v-no">v{{ version.versionNo }}</span>
        <span class="v-source">
          {{ sourceLabel(version) }}
          <span v-if="isCurrent(index)" class="current-tag">当前</span>
          <span v-if="version.abandoned" class="abandoned-tag">已作废</span>
        </span>
        <span class="v-meta muted">
          {{ version.fileCount }} 个文件 · {{ formatBytes(version.sizeBytes) }} ·
          {{ formatDateTime(version.createdAt) }}
        </span>
        <span class="v-actions">
          <a-button
            size="mini"
            type="text"
            :disabled="!previousOf(index)"
            :loading="comparing"
            :title="previousOf(index) ? `与 v${previousOf(index)?.versionNo} 比较` : '没有更早的版本'"
            @click="previousOf(index) && compare(version, previousOf(index)!)"
          >
            对比上一版
          </a-button>
          <a-button
            size="mini"
            type="text"
            :disabled="isCurrent(index) || version.abandoned"
            :loading="rollingBack"
            :title="rollbackTitle(version, index)"
            @click="confirmRollback(version)"
          >
            回滚
          </a-button>
        </span>
      </div>
    </div>
  </a-modal>
</template>

<style scoped>
.version-list {
  display: flex;
  flex-direction: column;
  max-height: 60vh;
  overflow-y: auto;
}

.list-hint {
  margin: 0 0 6px;
  font-size: 11px;
  line-height: 1.7;
}

.version-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 4px;
  border-bottom: 1px solid var(--line);
}

.version-row.current {
  background: var(--accent-soft);
}

.version-row.abandoned {
  opacity: 0.55;
}

.abandoned-tag {
  margin-left: 6px;
  padding: 0 4px;
  border: 1px solid var(--line);
  border-radius: 2px;
  font-size: 10px;
  color: var(--ink-3);
  text-decoration: line-through;
}

.current-tag {
  margin-left: 6px;
  padding: 0 4px;
  border: 1px solid var(--accent-line);
  border-radius: 2px;
  font-size: 10px;
  color: var(--ink-2);
}

.v-no {
  font-size: 13px;
  width: 44px;
}

.v-source {
  font-size: 11px;
  color: var(--ink-2);
  min-width: 56px;
}

.v-meta {
  font-size: 11px;
  flex: 1;
}

.v-actions {
  display: flex;
  gap: 2px;
}

.empty {
  padding: 24px 0;
  text-align: center;
  font-size: 12px;
}

.diff-view {
  max-height: 62vh;
  overflow-y: auto;
}

.diff-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  padding-bottom: 10px;
}

.diff-title {
  font-size: 13px;
}

.arrow {
  color: var(--accent);
  margin: 0 4px;
}

.diff-note {
  font-size: 11px;
}

.diff-file {
  margin-bottom: 16px;
}

.diff-file-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  padding: 6px 0;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
}

.added-count {
  color: #2f7a4a;
  margin-left: 6px;
}

.removed-count {
  color: #b04a3f;
  margin-left: 4px;
}

.diff-body {
  margin: 6px 0 0;
  padding: 8px 10px;
  background: var(--fill-field);
  font-family: var(--mono);
  font-size: 11px;
  line-height: 1.7;
  max-height: 320px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
}

.diff-line {
  display: block;
}

.diff-line.added {
  background: #eaf5ee;
  color: #22603a;
}

.diff-line.removed {
  background: #fbeceb;
  color: #8f3a30;
}
</style>
