<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Modal } from '@arco-design/web-vue'
import type { ChatMessageItem } from '../../api/generation'

const props = defineProps<{
  messages: ChatMessageItem[]
  nextCursor: string | null
  loading: boolean
  generating: boolean
  starting: boolean
  discussing: boolean
  statusText: string
  pendingUserText: string
  liveTail: string
  loadOlder: () => Promise<void>
}>()

const emit = defineEmits<{
  send: []
  retry: [payload: { messageId: number; instruction: string }]
  cancel: []
}>()
const instruction = defineModel<string>('instruction', { required: true })

const canSend = computed(() => instruction.value.trim().length > 0)
const orderedMessages = computed(() => [...props.messages].reverse())

const editingId = ref<number | null>(null)
const retryText = ref('')

function send() {
  if (!canSend.value || props.generating || props.starting) return
  emit('send')
}

function beginRetry(message: ChatMessageItem) {
  editingId.value = message.id
  retryText.value = message.content
}

function cancelRetry() {
  editingId.value = null
  retryText.value = ''
}

function submitRetry(message: ChatMessageItem) {
  const instruction = retryText.value.trim()
  if (!instruction) return
  Modal.confirm({
    title: '编辑并重新发送这条消息',
    content: '发送后会立即删除这条消息之后的对话，并从它之前的版本重新生成。'
      + '生成失败时这些版本仍然保留，可以回滚。',
    okText: '重新发送',
    cancelText: '取消',
    onOk: () => {
      emit('retry', { messageId: message.id, instruction })
      cancelRetry()
    },
  })
}
const body = ref<HTMLElement | null>(null)
const loadMore = ref<HTMLElement | null>(null)
const loadingOlder = ref(false)

let observer: IntersectionObserver | null = null

let scrollFrame: number | null = null

/** 每个动画帧最多滚动一次，避免每个 delta 都强制重排。 */
function scrollToBottom() {
  if (scrollFrame !== null) return
  scrollFrame = requestAnimationFrame(() => {
    scrollFrame = null
    nextTick(() => {
      if (body.value) body.value.scrollTop = body.value.scrollHeight
    })
  })
}

async function loadOlderMessages() {
  if (!props.nextCursor || loadingOlder.value) return
  const container = body.value
  const previousHeight = container?.scrollHeight ?? 0
  const previousTop = container?.scrollTop ?? 0
  loadingOlder.value = true
  try {
    await props.loadOlder()
    await nextTick()
    if (container) {
      container.scrollTop = previousTop + (container.scrollHeight - previousHeight)
    }
  } finally {
    loadingOlder.value = false
  }
}

function setupObserver() {
  observer?.disconnect()
  if (!body.value || !loadMore.value) return
  observer = new IntersectionObserver((entries) => {
    if (entries.some((entry) => entry.isIntersecting)) {
      loadOlderMessages()
    }
  }, { root: body.value, rootMargin: '80px' })
  observer.observe(loadMore.value)
}

watch(() => props.liveTail, scrollToBottom)
watch(() => props.statusText, scrollToBottom)
watch(() => props.pendingUserText, scrollToBottom)
watch(() => props.generating, (value) => {
  if (value) scrollToBottom()
})
watch(() => props.loading, (value) => {
  if (!value) {
    scrollToBottom()
    nextTick(setupObserver)
  }
})

onMounted(() => nextTick(setupObserver))
onBeforeUnmount(() => {
  observer?.disconnect()
  if (scrollFrame !== null) cancelAnimationFrame(scrollFrame)
})
</script>

<template>
  <section class="chat card">
    <div ref="body" class="chat-body">
      <div ref="loadMore" class="load-more">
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
        <div
          v-if="message.role === 'user' && message.versionNo !== null && editingId !== message.id"
          class="msg-actions"
        >
          <a-button size="mini" type="text" @click="beginRetry(message)">编辑并重新发送</a-button>
        </div>
        <div v-if="editingId === message.id" class="retry-box">
          <textarea
            v-model="retryText"
            rows="3"
            @keydown.enter.exact.prevent="submitRetry(message)"
          />
          <div class="retry-foot">
            <span class="hint muted">Enter 发送 · Shift+Enter 换行；发送会先删除这条消息之后的对话</span>
            <span class="retry-buttons">
              <a-button size="mini" type="text" @click="cancelRetry">取消</a-button>
              <a-button
                size="mini"
                type="primary"
                :disabled="!retryText.trim()"
                :loading="starting"
                @click="submitRetry(message)"
              >
                重试
              </a-button>
            </span>
          </div>
        </div>
      </article>
      <article v-if="pendingUserText" class="msg user">
        <span class="msg-role eyebrow">你</span>
        <p class="msg-text">{{ pendingUserText }}</p>
      </article>
      <article v-if="discussing && !generating" class="msg assistant live">
        <span class="msg-role eyebrow">生长</span>
        <p class="msg-text">
          <span class="live-dot" />
          正在理解你的想法…
        </p>
      </article>
      <article v-if="generating" class="msg assistant live">
        <span class="msg-role eyebrow">生长中</span>
        <p class="msg-text">
          <span class="live-dot" />
          {{ statusText }}
        </p>
      </article>
    </div>

    <div class="composer">
      <textarea
        v-model="instruction"
        rows="3"
        :disabled="generating || starting"
        placeholder="先说说你想做什么；说不清楚也没关系，它会接着问"
        @keydown.enter.exact.prevent="send"
      />
      <div class="composer-foot">
        <span class="hint muted">{{ generating ? '任务在后台执行，可以放心关闭页面' : (starting ? '正在理解需求…' : 'Enter 发送 · Shift+Enter 换行') }}</span>
        <span class="composer-actions">
          <a-button v-if="generating" size="small" type="text" @click="emit('cancel')">
            停止
          </a-button>
          <a-button
            type="primary"
            :loading="starting || generating"
            :disabled="generating || !canSend"
            @click="send"
          >
            发送
          </a-button>
        </span>
      </div>
    </div>
  </section>
</template>

<style scoped>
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

.msg-actions {
  margin-top: 2px;
}

.retry-box {
  width: 100%;
  margin-top: 6px;
}

.retry-box textarea {
  display: block;
  width: 100%;
  resize: none;
  padding: 8px 10px;
  border: 1px solid var(--accent-line);
  border-radius: 2px;
  background: var(--surface);
  color: var(--ink);
  font-family: var(--sans);
  font-size: 13px;
  line-height: 1.7;
  outline: none;
}

.retry-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 6px;
}

.retry-buttons {
  display: flex;
  align-items: center;
  gap: 4px;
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

.composer-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.hint {
  font-size: 10px;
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
  .chat {
    max-height: 52vh;
  }
}
</style>
