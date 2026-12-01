<script setup lang="ts">
import { ref, watch } from 'vue'
import { IconLaunch, IconRefresh } from '@arco-design/web-vue/es/icon'
import type { GenerationState } from '../../composables/useAppWorkspace'

const props = defineProps<{
  generating: boolean
  generation: GenerationState
  elapsedLabel: string
  previewUrl: string
  previewVersion: number | null
  fileCount: number
  starting: boolean
  refreshing: boolean
}>()

const emit = defineEmits<{ refresh: []; start: [] }>()

const frameReady = ref(false)

watch(() => props.previewUrl, () => {
  frameReady.value = false
})

function isFileDone(path: string) {
  return Object.prototype.hasOwnProperty.call(props.generation.doneFiles, path)
}

function fileBytes(path: string) {
  const bytes = props.generation.doneFiles[path]
  return bytes === undefined ? '' : formatBytes(bytes)
}

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} B`
  return `${(bytes / 1024).toFixed(1)} KB`
}

function openPreview() {
  if (props.previewUrl) {
    window.open(props.previewUrl, '_blank', 'noopener')
  }
}
</script>

<template>
  <section class="stage card" :class="{ 'stage--dark': generating }">
    <template v-if="generating">
      <header class="stage-head">
        <span class="eyebrow">LIVE · 生成现场</span>
        <span class="mono timer">{{ elapsedLabel }}</span>
      </header>
      <div class="stage-body">
        <div class="plan">
          <div v-for="file in generation.plan" :key="file.path" class="plan-row">
            <span class="dot" :class="{ done: isFileDone(file.path) }" />
            <span class="mono path">{{ file.path }}</span>
            <span class="plan-note">{{ fileBytes(file.path) || file.role }}</span>
          </div>
          <div v-if="generation.plan.length === 0" class="plan-row">
            <span class="dot pulse" />
            <span class="mono path">正在规划文件…</span>
          </div>
        </div>
        <pre class="live-code">{{ generation.tail || '等待第一段代码…' }}</pre>
        <div v-if="generation.errors.length" class="check-errors">
          <p class="eyebrow">检查未通过</p>
          <p v-for="error in generation.errors" :key="error" class="error-line">{{ error }}</p>
        </div>
        <p v-else-if="generation.checked" class="check-ok">静态检查通过</p>
      </div>
    </template>

    <template v-else-if="previewUrl">
      <header class="stage-head">
        <div class="stage-title">
          <span class="eyebrow">PREVIEW</span>
          <span class="mono stage-meta">v{{ previewVersion }} · {{ fileCount }} 个文件</span>
        </div>
        <div class="stage-actions">
          <a-button size="mini" type="text" @click="openPreview">
            <IconLaunch class="icon" />
            新窗口
          </a-button>
          <a-button size="mini" type="text" :loading="refreshing" @click="emit('refresh')">
            <IconRefresh class="icon" />
          </a-button>
        </div>
      </header>
      <div class="frame-wrap">
        <div v-if="!frameReady" class="frame-loading">
          <span class="live-dot" />
          正在打开预览…
        </div>
        <iframe
          :src="previewUrl"
          title="预览"
          sandbox="allow-scripts allow-same-origin allow-forms allow-modals allow-popups"
          @load="frameReady = true"
        />
      </div>
    </template>

    <template v-else>
      <div class="stage-empty">
        <span class="empty-dot" />
        <p class="serif empty-title">这片地还是空的。</p>
        <p class="muted">写下一句需求，让它长出第一个版本。</p>
        <a-button type="primary" :loading="starting" @click="emit('start')">
          开始生长
        </a-button>
      </div>
    </template>
  </section>
</template>

<style scoped>
.stage {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
  transition: background 0.4s ease, border-color 0.4s ease, color 0.4s ease;
}

.stage--dark {
  background: #171411;
  border-color: #2a251f;
  color: #f8f3ea;
}

.stage-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--line);
}

.stage--dark .stage-head {
  border-color: #2a251f;
}

.stage-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.stage-meta {
  font-size: 10px;
  color: var(--ink-3);
}

.stage-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.timer {
  font-size: 11px;
  color: var(--ink-3);
}

.stage--dark .timer,
.stage--dark .eyebrow {
  color: #8f8577;
}

.stage-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.plan-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 0;
  font-size: 12px;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #5b5348;
  flex: none;
}

.dot.done {
  background: var(--mark);
}

.dot.pulse {
  background: var(--accent);
  animation: blink 1.2s ease-in-out infinite;
}

.path {
  font-size: 11px;
}

.plan-note {
  margin-left: auto;
  font-size: 10px;
  color: #8f8577;
  text-align: right;
}

.live-code {
  flex: 1;
  min-height: 140px;
  margin: 0;
  padding: 12px 14px;
  border: 1px solid #2a251f;
  background: rgba(255, 255, 255, 0.03);
  color: #cfc6b6;
  font-family: var(--mono);
  font-size: 11px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-all;
  overflow-y: auto;
}

.check-errors {
  border-top: 1px solid #2a251f;
  padding-top: 10px;
}

.error-line {
  margin: 4px 0 0;
  font-size: 11px;
  color: #e0857a;
}

.check-ok {
  margin: 0;
  font-size: 11px;
  color: #8fb894;
}

.frame-wrap {
  position: relative;
  flex: 1;
  min-height: 0;
  padding: 12px;
  background: var(--fill-cover);
}

.frame-loading {
  position: absolute;
  inset: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  background: var(--surface);
  color: var(--ink-3);
  font-size: 12px;
  z-index: 1;
}

.frame-wrap iframe {
  width: 100%;
  height: 100%;
  border: 1px solid var(--line);
  border-radius: 2px;
  background: #fff;
}

.stage-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 32px;
  text-align: center;
}

.empty-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--accent);
  margin-bottom: 8px;
}

.empty-title {
  margin: 0;
  font-size: 18px;
}

.stage-empty .muted {
  margin: 0 0 12px;
  font-size: 12px;
}

.icon {
  font-size: 14px;
}

.live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--accent);
  animation: blink 1.2s ease-in-out infinite;
}

@keyframes blink {
  0%,
  100% {
    opacity: 0.35;
  }
  50% {
    opacity: 1;
  }
}

@media (max-width: 960px) {
  .stage {
    min-height: 60vh;
  }
}
</style>
