<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { appApi, type AppItem } from '../api/apps'
import { statusLabel } from '../utils/status'

const route = useRoute()
const router = useRouter()
const app = ref<AppItem | null>(null)
const loading = ref(true)

async function load() {
  loading.value = true
  try {
    app.value = await appApi.get(Number(route.params.id))
  } catch (error) {
    Message.error((error as Error).message)
    router.replace('/')
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <a-spin :loading="loading" style="width: 100%">
      <template v-if="app">
        <router-link to="/" class="back muted">← 返回应用列表</router-link>

        <div class="head">
          <div>
            <h1>{{ app.name }}</h1>
            <p class="muted">{{ app.description || '暂无简介' }}</p>
          </div>
          <a-tag color="gray">{{ statusLabel(app.status) }}</a-tag>
        </div>

        <div class="card block">
          <h2>需求</h2>
          <p class="prompt">{{ app.initPrompt }}</p>
        </div>

        <div class="card block placeholder">
          <h2>生成与预览</h2>
          <p class="muted">
            阶段 1 将在这里接入 AI 生成、流式输出与实时预览。当前版本只完成了账号、应用管理与骨架。
          </p>
        </div>
      </template>
    </a-spin>
  </div>
</template>

<style scoped>
.back {
  font-size: 13px;
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin: 18px 0 22px;
}

.head h1 {
  margin: 0 0 6px;
  font-size: 24px;
}

.head p {
  margin: 0;
  font-size: 13px;
}

.block {
  padding: 22px;
  margin-bottom: 16px;
}

.block h2 {
  font-size: 15px;
  margin: 0 0 10px;
}

.prompt {
  white-space: pre-wrap;
  line-height: 1.7;
  margin: 0;
}

.placeholder p {
  font-size: 13px;
}
</style>
