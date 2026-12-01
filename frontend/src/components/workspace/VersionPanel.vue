<script setup lang="ts">
import { ref, watch } from 'vue'
import { Message } from '@arco-design/web-vue'
import { versionApi, type VersionDiff, type VersionItem } from '../../api/generation'
import { formatDate } from '../../utils/date'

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

function sourceLabel(source: string) {
  if (source === 'edit') return '点选修改'
  if (source === 'rollback') return '回滚'
  return '生成'
}

function formatBytes(bytes: number) {
  return bytes < 1024 ? `${bytes} B` : `${(bytes / 1024).toFixed(1)} KB`
}

async function compare(version: VersionItem) {
  comparing.value = true
  try {
    diff.value = await versionApi.diff(props.appId, version.versionNo)
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    comparing.value = false
  }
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
        <span class="mono muted">
          v{{ diff.versionNo }} 与
          {{ diff.baseVersionNo === null ? '空版本' : `v${diff.baseVersionNo}` }} 的差异
        </span>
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
      <div v-for="version in versions" :key="version.id" class="version-row">
        <span class="mono v-no">v{{ version.versionNo }}</span>
        <span class="v-source">{{ sourceLabel(version.source) }}</span>
        <span class="v-meta muted">
          {{ version.fileCount }} 个文件 · {{ formatBytes(version.sizeBytes) }} ·
          {{ formatDate(version.createdAt) }}
        </span>
        <span class="v-actions">
          <a-button size="mini" type="text" :loading="comparing" @click="compare(version)">
            对比
          </a-button>
          <a-button size="mini" type="text" :loading="rollingBack" @click="rollback(version)">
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

.version-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 4px;
  border-bottom: 1px solid var(--line);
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
  align-items: center;
  gap: 12px;
  padding-bottom: 10px;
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
