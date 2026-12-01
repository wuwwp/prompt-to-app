<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import {
  IconArrowLeft,
  IconLaunch,
  IconRefresh,
} from '@arco-design/web-vue/es/icon'
import { appApi, type AppItem } from '../api/apps'
import {
  chatApi,
  taskApi,
  versionApi,
  type ChatMessageItem,
  type PlanFile,
  type TaskDone,
  type VersionItem,
} from '../api/generation'
import StatusDot from '../components/StatusDot.vue'
import { formatDate } from '../utils/date'

const route = useRoute()
const router = useRouter()
const app = ref<AppItem | null>(null)
const loading = ref(true)
const refreshing = ref(false)
const starting = ref(false)

const messages = ref<ChatMessageItem[]>([])
const nextCursor = ref<string | null>(null)
const versions = ref<VersionItem[]>([])
const previewUrl = ref('')
const previewVersion = ref<number | null>(null)
const frameReady = ref(false)

const instruction = ref('')
const pendingUserText = ref('')
const generating = ref(false)
const chatBody = ref<HTMLElement | null>(null)
const chatLoadMore = ref<HTMLElement | null>(null)
const loadingOlder = ref(false)

interface GenerationState {
  plan: PlanFile[]
  doneFiles: Record<string, number>
  tail: string
  checked: boolean
  errors: string[]
  statusText: string
  startedAt: number
  elapsed: number
}

const generation = reactive<GenerationState>({
  plan: [],
  doneFiles: {},
  tail: '',
  checked: false,
  errors: [],
  statusText: '正在准备…',
  startedAt: 0,
  elapsed: 0,
})

const orderedMessages = computed(() => [...messages.value].reverse())
const fileCount = computed(() => versions.value[0]?.fileCount ?? 0)
const elapsedLabel = computed(() => {
  const total = generation.elapsed
  const minutes = String(Math.floor(total / 60)).padStart(2, '0')
  const seconds = String(total % 60).padStart(2, '0')
  return `${minutes}:${seconds}`
})

let source: EventSource | null = null
let timer: number | undefined
let chatObserver: IntersectionObserver | null = null

async function fetchWorkspace(appId: number, withPreview = true) {
  const [detail, page, versionList, preview] = await Promise.all([
    appApi.get(appId),
    chatApi.page(appId),
    versionApi.list(appId),
    withPreview ? versionApi.preview(appId).catch(() => null) : Promise.resolve(null),
  ])
  return { detail, page, versionList, preview }
}

function applyWorkspace(
  data: Awaited<ReturnType<typeof fetchWorkspace>>,
  keepPreview = false,
) {
  app.value = data.detail
  messages.value = data.page.items
  pendingUserText.value = ''
  nextCursor.value = data.page.nextCursor
  versions.value = data.versionList
  if (!keepPreview) {
    frameReady.value = false
    previewUrl.value = data.preview?.previewUrl ?? ''
    previewVersion.value = data.preview?.versionNo ?? null
  }
  scrollToBottom()
}

async function load() {
  loading.value = true
  try {
    const appId = Number(route.params.id)
    applyWorkspace(await fetchWorkspace(appId))
    if (route.query.start === '1') {
      await router.replace({ path: `/apps/${appId}` })
      await send(true)
    }
  } catch (error) {
    Message.error((error as Error).message)
    router.replace('/')
  } finally {
    loading.value = false
  }
}

async function refreshAll(keepPreview = false) {
  if (!app.value) return
  refreshing.value = true
  try {
    applyWorkspace(await fetchWorkspace(app.value.id, !keepPreview), keepPreview)
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    refreshing.value = false
  }
}

async function loadOlder() {
  if (!app.value || !nextCursor.value || loadingOlder.value) return
  loadingOlder.value = true
  const container = chatBody.value
  const previousHeight = container?.scrollHeight ?? 0
  const previousTop = container?.scrollTop ?? 0
  try {
    const page = await chatApi.page(app.value.id, nextCursor.value)
    messages.value = [...messages.value, ...page.items]
    nextCursor.value = page.nextCursor
    await nextTick()
    if (container) {
      container.scrollTop = previousTop + (container.scrollHeight - previousHeight)
    }
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    loadingOlder.value = false
  }
}

function setupChatObserver() {
  chatObserver?.disconnect()
  if (!chatBody.value || !chatLoadMore.value) return
  chatObserver = new IntersectionObserver((entries) => {
    if (entries.some((entry) => entry.isIntersecting)) {
      loadOlder()
    }
  }, { root: chatBody.value, rootMargin: '80px' })
  chatObserver.observe(chatLoadMore.value)
}

async function send(initial = false) {
  if (!app.value || generating.value) return
  const text = instruction.value.trim()
  if (!initial && !text && versions.value.length === 0) {
    Message.warning('先写下你想做什么')
    return
  }
  pendingUserText.value = text || app.value.initPrompt
  scrollToBottom()

  starting.value = true
  try {
    const task = await taskApi.create(app.value.id, {
      type: 'generate',
      instruction: text || undefined,
    })
    instruction.value = ''
    resetGeneration()
    connect(task.id)
  } catch (error) {
    pendingUserText.value = ''
    Message.error((error as Error).message)
  } finally {
    starting.value = false
  }
}

function resetGeneration() {
  generation.plan = []
  generation.doneFiles = {}
  generation.tail = ''
  generation.checked = false
  generation.errors = []
  generation.statusText = '正在规划文件…'
  generation.startedAt = Date.now()
  generation.elapsed = 0
  generating.value = true
  if (app.value) app.value.status = 'generating'
  clearInterval(timer)
  timer = window.setInterval(() => {
    generation.elapsed = Math.floor((Date.now() - generation.startedAt) / 1000)
  }, 1000)
}

function connect(taskId: number) {
  closeSource()
  const es = new EventSource(`/api/tasks/${taskId}/events`)
  source = es

  es.addEventListener('plan', (event) => {
    const data = JSON.parse((event as MessageEvent).data)
    generation.plan = data.files ?? []
    generation.statusText = '文件清单已确定，开始逐个生成'
    scrollToBottom()
  })

  es.addEventListener('delta', (event) => {
    const data = JSON.parse((event as MessageEvent).data)
    const scope = data.scope === 'plan' ? '规划中' : data.scope
    generation.statusText = `正在生成 ${scope}`
    generation.tail = (generation.tail + data.text).slice(-3000)
  })

  es.addEventListener('file', (event) => {
    const data = JSON.parse((event as MessageEvent).data)
    generation.doneFiles[data.path] = data.bytes
    generation.statusText = `${data.path} 已写出`
    scrollToBottom()
  })

  es.addEventListener('check', (event) => {
    const data = JSON.parse((event as MessageEvent).data)
    generation.checked = true
    generation.errors = data.errors ?? []
    generation.statusText = data.passed ? '静态检查通过，正在保存版本' : '检查未通过，准备重试'
  })

  es.addEventListener('runtime', (event) => {
    const data = JSON.parse((event as MessageEvent).data)
    if (data.status === 'skipped') {
      generation.statusText = data.reason
        ? `运行检查跳过：${data.reason}`
        : '运行检查不可用，已跳过'
      return
    }
    if (data.status === 'passed') {
      generation.errors = []
      generation.statusText = '页面运行检查通过，正在保存版本'
      return
    }
    generation.errors = data.errors ?? []
    generation.statusText = '页面运行有问题，正在自动修复'
  })

  es.addEventListener('done', (event) => {
    const data = JSON.parse((event as MessageEvent).data) as TaskDone
    finishSuccess(data)
  })

  es.addEventListener('error', (event) => {
    const payload = (event as MessageEvent).data
    if (payload) {
      const data = JSON.parse(payload)
      finishFailure(data.message ?? '生成失败')
      return
    }
    if (generating.value) {
      generation.statusText = '连接中断，正在重连…'
    }
  })
}

function finishSuccess(data: TaskDone) {
  stopGeneration()
  frameReady.value = false
  previewUrl.value = data.previewUrl
  previewVersion.value = data.versionNo
  Message.success(`版本 v${data.versionNo} 已生成`)
  refreshAll(true)
}

function finishFailure(message: string) {
  stopGeneration()
  Message.error(message)
  refreshAll()
}

function stopGeneration() {
  closeSource()
  generating.value = false
  clearInterval(timer)
}

function closeSource() {
  if (source) {
    source.close()
    source = null
  }
}

function openPreview() {
  if (previewUrl.value) {
    window.open(previewUrl.value, '_blank', 'noopener')
  }
}

function scrollToBottom() {
  nextTick(() => {
    if (chatBody.value) {
      chatBody.value.scrollTop = chatBody.value.scrollHeight
    }
  })
}

function isFileDone(path: string) {
  return Object.prototype.hasOwnProperty.call(generation.doneFiles, path)
}

function fileBytes(path: string) {
  const bytes = generation.doneFiles[path]
  return bytes === undefined ? '' : formatBytes(bytes)
}

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} B`
  return `${(bytes / 1024).toFixed(1)} KB`
}

watch(() => generation.tail, scrollToBottom)
watch(loading, (value) => {
  if (!value) {
    scrollToBottom()
    nextTick(setupChatObserver)
  }
})
watch(generating, (value) => {
  if (value) scrollToBottom()
})

onMounted(load)
onBeforeUnmount(() => {
  closeSource()
  chatObserver?.disconnect()
  clearInterval(timer)
})
</script>

<template>
  <div class="workspace">
    <div v-if="loading" class="ws-loading">
      <a-spin />
    </div>
    <template v-else-if="app">
        <header class="ws-head">
          <router-link to="/" class="back-link">
            <a-button size="small" type="outline">
              <IconArrowLeft class="icon" />
              我的应用
            </a-button>
          </router-link>
          <h1 class="serif app-name ellipsis" :title="app.name">{{ app.name }}</h1>
          <StatusDot :status="app.status" label />
          <span class="meta mono ellipsis">
            {{ versions.length }} 个版本 · {{ fileCount }} 个文件 · {{ formatDate(app.updatedAt) }}
          </span>
          <a-button
            v-if="previewUrl && !generating"
            size="small"
            type="outline"
            :loading="starting"
            @click="send(true)"
          >
            <IconRefresh class="icon" />
            重新生成
          </a-button>
        </header>

        <div class="panes">
          <section class="chat card">
            <div ref="chatBody" class="chat-body">
              <div ref="chatLoadMore" class="load-more">
                <template v-if="nextCursor">
                  {{ loadingOlder ? '正在加载更早的对话…' : '向上滚动，加载更早的对话' }}
                </template>
              </div>
              <div class="chat-intro">
                <span class="seal seal--outline serif">种</span>
                <p class="serif">把想法说清楚，剩下的交给它。</p>
              </div>
              <article
                v-for="message in orderedMessages"
                :key="message.id"
                class="msg"
                :class="message.role"
              >
                <span class="msg-role eyebrow">{{ message.role === 'user' ? '你' : '生长' }}</span>
                <p class="msg-text">{{ message.content }}</p>
              </article>
              <article v-if="pendingUserText" class="msg user">
                <span class="msg-role eyebrow">你</span>
                <p class="msg-text">{{ pendingUserText }}</p>
              </article>
              <article v-if="generating" class="msg assistant live">
                <span class="msg-role eyebrow">生长中</span>
                <p class="msg-text">
                  <span class="live-dot" />
                  {{ generation.statusText }}
                </p>
              </article>
            </div>

            <div class="composer">
              <textarea
                v-model="instruction"
                rows="3"
                :disabled="generating"
                placeholder="描述要改的地方；会在当前版本上重新生成"
                @keydown.enter.exact.prevent="send()"
              />
              <div class="composer-foot">
                <span class="hint muted">{{ generating ? '生成中，先等它长完' : 'Enter 发送 · Shift+Enter 换行' }}</span>
                <a-button
                  type="primary"
                  :loading="starting || generating"
                  :disabled="generating"
                  @click="send()"
                >
                  {{ versions.length ? '重新生成' : '开始生成' }}
                </a-button>
              </div>
            </div>
          </section>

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
                  <a-button size="mini" type="text" :loading="refreshing" @click="refreshAll()">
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
                <a-button type="primary" :loading="starting" @click="send(true)">
                  开始生长
                </a-button>
              </div>
            </template>
          </section>
        </div>
    </template>
  </div>
</template>

<style scoped>
.workspace {
  width: 100%;
  height: calc(100vh - 64px);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: 14px 28px 18px;
}

.ws-loading {
  flex: 1;
  display: grid;
  place-items: center;
}

.ws-head {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: none;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
  margin-bottom: 14px;
}

.back-link {
  display: inline-flex;
  flex: none;
}

.app-name {
  margin: 0;
  min-width: 0;
  flex: 0 1 auto;
  font-size: 22px;
}

.meta {
  margin-left: auto;
  min-width: 0;
  flex: 0 1 auto;
  font-size: 10px;
  letter-spacing: 0.04em;
  color: var(--ink-3);
}

.icon {
  font-size: 14px;
}

.panes {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: clamp(400px, 30vw, 560px) minmax(0, 1fr);
  gap: 16px;
}

.chat {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 20px 20px 8px;
}

.chat-intro {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-bottom: 18px;
  border-bottom: 1px dashed var(--line);
  margin-bottom: 18px;
}

.chat-intro p {
  margin: 0;
  font-size: 13px;
  color: var(--ink-2);
}

.load-more {
  min-height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink-3);
  font-size: 11px;
}

.msg {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  margin-bottom: 18px;
}

.msg.user {
  align-items: flex-end;
}

.msg-role {
  display: block;
  margin-bottom: 5px;
}

.msg-text {
  max-width: 88%;
  margin: 0;
  padding: 9px 12px;
  border: 1px solid var(--line);
  border-radius: 2px 6px 6px 6px;
  background: var(--fill-field);
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}

.msg.user .msg-text {
  border-color: var(--accent-line);
  border-radius: 6px 2px 6px 6px;
  background: var(--accent-soft);
  color: var(--ink);
}

.msg.live .msg-text {
  display: flex;
  align-items: center;
  gap: 8px;
}

.live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--accent);
  animation: blink 1.2s ease-in-out infinite;
}

.composer {
  border-top: 1px solid var(--line);
  padding: 12px 16px 14px;
  background: var(--surface);
}

.composer textarea {
  display: block;
  width: 100%;
  resize: none;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 2px;
  background: var(--fill-field);
  color: var(--ink);
  font-family: var(--sans);
  font-size: 13px;
  line-height: 1.7;
  outline: none;
}

.composer textarea:focus {
  border-color: var(--ink);
  box-shadow: inset 2px 0 0 var(--accent);
}

.composer textarea:disabled {
  opacity: 0.6;
}

.composer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 8px;
}

.hint {
  font-size: 10px;
}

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
  .workspace {
    height: auto;
    overflow: visible;
    padding: 16px 18px 24px;
  }

  .ws-head {
    flex-wrap: wrap;
    row-gap: 6px;
  }

  .app-name {
    font-size: 20px;
  }

  .meta {
    margin-left: 0;
    flex-basis: 100%;
  }

  .panes {
    grid-template-columns: 1fr;
    height: auto;
    min-height: 0;
  }

  .chat {
    max-height: 52vh;
  }

  .stage {
    min-height: 60vh;
  }
}
</style>
