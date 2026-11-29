<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { appApi, type AppItem } from '../api/apps'
import { statusColor, statusLabel } from '../utils/status'

const router = useRouter()
const apps = ref<AppItem[]>([])
const nextCursor = ref<string | null>(null)
const loading = ref(false)
const creating = ref(false)
const form = reactive({ name: '', initPrompt: '', description: '' })

async function load(reset = false) {
  loading.value = true
  try {
    const page = await appApi.page(reset ? null : nextCursor.value)
    apps.value = reset ? page.items : [...apps.value, ...page.items]
    nextCursor.value = page.nextCursor
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

async function create() {
  if (!form.name.trim() || !form.initPrompt.trim()) {
    Message.warning('请填写应用名和需求描述')
    return
  }
  creating.value = true
  try {
    const app = await appApi.create({ ...form })
    Message.success('应用已创建')
    form.name = ''
    form.initPrompt = ''
    form.description = ''
    await load(true)
    router.push(`/apps/${app.id}`)
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    creating.value = false
  }
}

function formatTime(value: string) {
  return new Date(value).toLocaleString()
}

onMounted(() => load(true))
</script>

<template>
  <div class="page">
    <section class="hero">
      <h1>描述一个应用，剩下的交给 AI</h1>
      <p class="muted">先生成页面，再点选修改，最后部署上线。</p>
    </section>

    <section class="create card">
      <div class="create-head">
        <h2>新建应用</h2>
        <span class="muted">这一步只登记需求，生成能力在阶段 1 接入</span>
      </div>
      <a-form :model="form" layout="vertical">
        <a-form-item label="应用名">
          <a-input v-model="form.name" placeholder="例如：团队待办清单" allow-clear />
        </a-form-item>
        <a-form-item label="需求描述">
          <a-textarea
            v-model="form.initPrompt"
            placeholder="例如：一个支持新增、完成、删除的待办清单，数据保存在浏览器"
            :auto-size="{ minRows: 3, maxRows: 6 }"
          />
        </a-form-item>
        <a-form-item label="简介（可选）">
          <a-input v-model="form.description" placeholder="一句话说明这个应用" allow-clear />
        </a-form-item>
        <a-button type="primary" :loading="creating" @click="create">创建应用</a-button>
      </a-form>
    </section>

    <section class="list">
      <div class="list-head">
        <h2>我的应用</h2>
        <span class="muted">{{ apps.length }} 个</span>
      </div>

      <a-empty v-if="!loading && apps.length === 0" description="还没有应用，先创建一个" />

      <div class="grid">
        <router-link v-for="app in apps" :key="app.id" :to="`/apps/${app.id}`" class="app-card card">
          <div class="app-top">
            <h3>{{ app.name }}</h3>
            <a-tag :color="statusColor(app.status)" size="small">{{ statusLabel(app.status) }}</a-tag>
          </div>
          <p class="desc muted">{{ app.description || app.initPrompt }}</p>
          <div class="meta muted">{{ formatTime(app.updatedAt) }}</div>
        </router-link>
      </div>

      <div v-if="nextCursor" class="more">
        <a-button :loading="loading" long @click="load()">加载更多</a-button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.hero {
  padding: 24px 0 28px;
}

.hero h1 {
  font-size: 30px;
  letter-spacing: -0.02em;
  margin: 0 0 8px;
}

.hero p {
  margin: 0;
}

.create {
  padding: 24px;
  margin-bottom: 36px;
}

.create-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 16px;
}

.create-head h2,
.list-head h2 {
  font-size: 17px;
  margin: 0;
}

.create-head span {
  font-size: 12px;
}

.list-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 14px;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 14px;
}

.app-card {
  padding: 18px;
  transition: border-color 0.15s ease, transform 0.15s ease;
}

.app-card:hover {
  border-color: var(--accent);
  transform: translateY(-1px);
}

.app-top {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.app-top h3 {
  font-size: 15px;
  margin: 0;
}

.desc {
  font-size: 13px;
  margin: 10px 0 14px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.meta {
  font-size: 12px;
}

.more {
  margin-top: 18px;
}
</style>
