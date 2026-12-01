<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { notifyError } from '../utils/error'
import { IconArrowRight } from '@arco-design/web-vue/es/icon'
import { appApi, type AppItem } from '../api/apps'
import StatusDot from '../components/StatusDot.vue'
import { chineseNumeral, deriveAppName } from '../utils/app'
import { formatDateTime } from '../utils/date'

const router = useRouter()
const apps = ref<AppItem[]>([])
const nextCursor = ref<string | null>(null)
const prompt = ref('')
const loading = ref(false)
const creating = ref(false)
const loadMore = ref<HTMLElement | null>(null)
let observer: IntersectionObserver | null = null

async function load(reset = false) {
  if (loading.value) return
  if (!reset && !nextCursor.value) return
  loading.value = true
  try {
    const page = await appApi.page(reset ? null : nextCursor.value)
    apps.value = reset ? page.items : [...apps.value, ...page.items]
    nextCursor.value = page.nextCursor
  } catch (error) {
    notifyError(error)
  } finally {
    loading.value = false
    await nextTick()
    if (nextCursor.value && loadMore.value && inViewport(loadMore.value)) {
      load()
    }
  }
}

function inViewport(element: HTMLElement) {
  return element.getBoundingClientRect().top <= window.innerHeight + 200
}

async function create() {
  const text = prompt.value.trim()
  if (!text) {
    Message.warning('先写下你的想法')
    return
  }
  creating.value = true
  try {
    const app = await appApi.create({ name: deriveAppName(text), initPrompt: text })
    prompt.value = ''
    router.push({ path: `/apps/${app.id}`, query: { start: '1' } })
  } catch (error) {
    notifyError(error)
  } finally {
    creating.value = false
  }
}

onMounted(async () => {
  await load(true)
  observer = new IntersectionObserver((entries) => {
    if (entries.some((entry) => entry.isIntersecting)) {
      load()
    }
  }, { rootMargin: '200px' })
  if (loadMore.value) {
    observer.observe(loadMore.value)
  }
})

onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <div class="page">
    <section class="hero">
      <div class="hero-copy">
        <p class="eyebrow">ONE TO ALL · 01</p>
        <h1 class="serif">把一个想法，<br />长成一个应用。</h1>
        <p class="lede">
          描述你要做的事，AI 生成一个能打开的网页应用。之后可以补充要求，重新生成一版。
        </p>
      </div>
      <div class="mark" aria-hidden="true">
        <svg
          class="mark-svg"
          viewBox="0 0 24 24"
          fill="none"
          stroke-width="0.9"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <path
            class="mark-leaf"
            d="M14 9.536V7a4 4 0 0 1 4-4h1.5a.5.5 0 0 1 .5.5V5a4 4 0 0 1-4 4 4 4 0 0 0-4 4c0 2 1 3 1 5a5 5 0 0 1-1 3"
          />
          <path class="mark-leaf" d="M4 9a5 5 0 0 1 8 4 5 5 0 0 1-8-4" />
          <path class="mark-soil" d="M5 21h14" />
        </svg>
        <span class="seed-dot" />
      </div>
    </section>

    <section class="card seed">
      <div class="seed-head">
        <span class="seal seal--outline serif">种</span>
        <div class="seed-title">
          <span class="eyebrow">SEED · 01</span>
          <span class="seed-label">描述你想做的应用</span>
        </div>
      </div>
      <div class="field">
        <textarea
          v-model="prompt"
          rows="4"
          placeholder="例如：一个团队待办清单，能新增、完成和删除任务"
        />
        <div class="seed-foot">
          <span class="hint muted">生成后可点选修改，随时回到上一版</span>
          <a-button
            type="primary"
            size="large"
            class="grow-btn"
            :loading="creating"
            @click="create"
          >
            让它生长
            <IconArrowRight class="icon" />
          </a-button>
        </div>
      </div>
    </section>

    <section class="garden">
      <div class="garden-head">
        <h2 class="serif">我的应用</h2>
        <span class="count mono">{{ apps.length }}</span>
      </div>

      <div v-if="!loading && apps.length === 0" class="empty">
        <span class="empty-dot" />
        <p class="serif empty-title">还没有长出来的应用。</p>
        <p class="muted empty-sub">写下第一个想法，让它在这里生根。</p>
      </div>

      <div class="grid">
        <router-link
          v-for="(app, index) in apps"
          :key="app.id"
          :to="`/apps/${app.id}`"
          class="card app-card"
        >
          <div class="cover">
            <img
              v-if="app.coverUrl"
              :src="app.coverUrl"
              :alt="app.name"
              width="250"
              height="132"
              loading="lazy"
              decoding="async"
            />
            <span v-else class="cover-num serif">{{ chineseNumeral(index) }}</span>
            <span class="cover-status">
              <StatusDot :status="app.status" />
            </span>
          </div>
          <div class="card-body">
            <h3 class="serif">{{ app.name }}</h3>
            <p class="desc">{{ app.description || app.initPrompt }}</p>
            <div class="card-foot">
              <StatusDot :status="app.status" label />
              <span class="mono date">{{ formatDateTime(app.updatedAt) }}</span>
            </div>
          </div>
        </router-link>
      </div>

      <div ref="loadMore" class="more">
        <template v-if="nextCursor">
          {{ loading ? '正在加载…' : '继续向下滚动，加载更多' }}
        </template>
        <span v-else-if="apps.length > 0" class="muted">已经到底了</span>
      </div>
    </section>
  </div>
</template>

<style scoped>
.hero {
  display: grid;
  grid-template-columns: 1fr auto;
  align-items: center;
  gap: 32px;
  padding: 56px 0 64px;
}

.hero-copy h1 {
  font-size: 46px;
  line-height: 1.32;
  margin: 14px 0 20px;
  font-weight: 600;
}

.lede {
  max-width: 460px;
  margin: 0;
  color: var(--ink-2);
  font-size: 14px;
  line-height: 1.9;
}

.mark {
  position: relative;
  width: 170px;
  height: 170px;
  display: grid;
  place-items: center;
}

.mark-svg {
  width: 150px;
  height: 150px;
  opacity: 0.95;
}

.seed-dot {
  position: absolute;
  left: calc(50% - 6px);
  bottom: 24px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--accent);
}

.seed {
  padding: 22px 24px 20px;
}

.seed-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.seed-title {
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.seed-label {
  font-size: 13px;
  color: var(--ink-2);
}

.field {
  background: var(--fill-field);
  border: 1px solid var(--line-strong);
  border-radius: 2px;
  padding: 12px 14px 10px;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.field:focus-within {
  border-color: var(--ink);
  box-shadow: inset 2px 0 0 var(--accent);
}

.seed textarea {
  display: block;
  width: 100%;
  resize: none;
  min-height: 108px;
  padding: 0;
  border: none;
  background: transparent;
  color: var(--ink);
  font-family: var(--sans);
  font-size: 15px;
  line-height: 1.8;
  outline: none;
}

.seed textarea::placeholder {
  color: var(--ink-3);
}

.seed-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 10px;
}

.hint {
  font-size: 12px;
}

.grow-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.garden {
  margin-top: 64px;
}

.garden-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
  margin-bottom: 24px;
}

.garden-head h2 {
  font-size: 20px;
  margin: 0;
}

.count {
  font-size: 12px;
  color: var(--ink-3);
}

.empty {
  display: grid;
  justify-items: center;
  gap: 4px;
  padding: 64px 0;
  text-align: center;
}

.empty-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--accent);
  margin-bottom: 12px;
}

.empty-title {
  font-size: 16px;
  margin: 0;
}

.empty-sub {
  font-size: 13px;
  margin: 0;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  gap: 16px;
}

.app-card {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  transition: border-color 0.2s ease;
}

.app-card:hover {
  border-color: var(--line-strong);
}

.cover {
  position: relative;
  height: 132px;
  display: grid;
  place-items: center;
  background: var(--fill-cover);
  border-bottom: 1px solid var(--line);
}

.cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.cover-num {
  font-size: 40px;
  color: var(--cover-ink);
}

.cover-status {
  position: absolute;
  top: 12px;
  right: 12px;
}

.mark-leaf {
  stroke: var(--mark);
}

.mark-soil {
  stroke: var(--ink-3);
}

.icon {
  font-size: 15px;
}

.card-body {
  padding: 16px 18px 14px;
}

.card-body h3 {
  font-size: 15px;
  margin: 0 0 8px;
}

.desc {
  margin: 0 0 14px;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.7;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11px;
  color: var(--ink-3);
}

.date {
  font-size: 10px;
  letter-spacing: 0.02em;
  white-space: nowrap;
}

.more {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 40px;
  margin-top: 24px;
  color: var(--ink-3);
  font-size: 12px;
}

@media (max-width: 720px) {
  .hero {
    grid-template-columns: 1fr;
    padding: 32px 0 40px;
  }

  .hero-copy h1 {
    font-size: 34px;
  }

  .mark {
    display: none;
  }

  .seed-foot {
    flex-direction: column;
    align-items: stretch;
  }

  .grow-btn {
    justify-content: center;
  }
}
</style>
