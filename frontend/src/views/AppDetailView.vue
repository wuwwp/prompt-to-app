<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { notifyError } from '../utils/error'
import { IconArrowLeft } from '@arco-design/web-vue/es/icon'
import ChatPanel from '../components/workspace/ChatPanel.vue'
import StagePanel from '../components/workspace/StagePanel.vue'
import VersionPanel from '../components/workspace/VersionPanel.vue'
import DeployPanel from '../components/workspace/DeployPanel.vue'
import AcceptancePanel from '../components/workspace/AcceptancePanel.vue'
import StatusDot from '../components/StatusDot.vue'
import type { ElementSelection } from '../api/generation'
import { useAppWorkspace } from '../composables/useAppWorkspace'
import { formatDateTime } from '../utils/date'

const route = useRoute()
const router = useRouter()
const instruction = ref('')
const versionsOpen = ref(false)
const deployOpen = ref(false)
const acceptanceOpen = ref(false)

const {
  app,
  loading,
  refreshing,
  starting,
  discussing,
  messages,
  nextCursor,
  versions,
  latestTask,
  previewUrl,
  previewVersion,
  pendingUserText,
  generating,
  generation,
  fileCount,
  elapsedLabel,
  load,
  refreshAll,
  loadOlder,
  start,
  startInitial,
  retry,
  startEdit,
  cancel,
} = useAppWorkspace()

async function loadWorkspace() {
  try {
    await load(Number(route.params.id))
  } catch (error) {
    notifyError(error)
    router.replace('/')
  }
}

async function send() {
  const ok = await start(instruction.value)
  if (ok) instruction.value = ''
}

async function loadOlderPage() {
  try {
    await loadOlder()
  } catch (error) {
    notifyError(error)
  }
}

async function refresh() {
  await refreshAll()
}

async function applyEdit(payload: ElementSelection & { instruction: string }) {
  await startEdit(payload, payload.instruction)
}

async function onRolledBack() {
  await refresh()
}

async function startInitialGeneration() {
  await startInitial()
}

async function handleRetry(payload: { messageId: number; instruction: string }) {
  await retry(payload.messageId, payload.instruction)
}

onMounted(async () => {
  await loadWorkspace()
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
          {{ versions.length }} 个版本 · {{ fileCount }} 个文件 · {{ formatDateTime(app.updatedAt) }}
        </span>
        <a-button size="small" type="text" @click="versionsOpen = true">版本</a-button>
        <a-button size="small" type="text" :disabled="!latestTask" @click="acceptanceOpen = true">
          功能验收
        </a-button>
        <a-button size="small" type="text" :disabled="versions.length === 0" @click="deployOpen = true">
          发布
        </a-button>
      </header>

      <div class="panes">
        <ChatPanel
          v-model:instruction="instruction"
          :messages="messages"
          :next-cursor="nextCursor"
          :loading="loading"
          :generating="generating"
          :starting="starting"
          :discussing="discussing"
          :status-text="generation.statusText"
          :pending-user-text="pendingUserText"
          :live-tail="generation.tail"
          :load-older="loadOlderPage"
          @send="send"
          @retry="handleRetry"
          @cancel="cancel"
        />
        <StagePanel
          :generating="generating"
          :generation="generation"
          :elapsed-label="elapsedLabel"
          :preview-url="previewUrl"
          :preview-version="previewVersion"
          :file-count="fileCount"
          :starting="starting"
          :refreshing="refreshing"
          @refresh="refresh"
          @start="startInitialGeneration"
          @edit="applyEdit"
        />
      </div>

      <VersionPanel
        v-model:visible="versionsOpen"
        :app-id="app.id"
        @rolled-back="onRolledBack"
      />
      <DeployPanel v-model:visible="deployOpen" :app-id="app.id" :versions="versions" />
      <AcceptancePanel v-model:visible="acceptanceOpen" :task="latestTask" :running="generating" />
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
}
</style>
