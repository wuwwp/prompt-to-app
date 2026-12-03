<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Message, Modal } from '@arco-design/web-vue'
import { notifyError } from '../../utils/error'
import { deployApi, type DeployItem } from '../../api/deploy'
import type { VersionItem } from '../../api/generation'
import { formatDateTime } from '../../utils/date'

const props = defineProps<{ appId: number; visible: boolean; versions: VersionItem[] }>()
const emit = defineEmits<{ 'update:visible': [value: boolean] }>()

const deploys = ref<DeployItem[]>([])
const loading = ref(false)
const deploying = ref(false)
const offlining = ref(false)

const latest = computed(() => props.versions[0] ?? null)
const current = computed(() => deploys.value.find((item) => item.current) ?? null)
const currentUrl = computed(() => current.value?.url ?? '')

watch(() => props.visible, async (open) => {
  if (open) await load()
})

async function load() {
  loading.value = true
  try {
    deploys.value = await deployApi.list(props.appId)
  } catch (error) {
    notifyError(error)
  } finally {
    loading.value = false
  }
}

async function deploy() {
  if (!latest.value) return
  deploying.value = true
  try {
    const result = await deployApi.create(props.appId, latest.value.id)
    Message.success(`v${result.versionNo} 已发布`)
    await load()
  } catch (error) {
    notifyError(error)
  } finally {
    deploying.value = false
  }
}

function confirmOffline() {
  Modal.confirm({
    title: '下线站点',
    content: '下线后地址返回 410，发布记录保留；重新发布就能恢复。',
    okText: '下线',
    cancelText: '取消',
    onOk: offline,
  })
}

async function offline() {
  offlining.value = true
  try {
    await deployApi.offline(props.appId)
    Message.success('站点已下线')
    await load()
  } catch (error) {
    notifyError(error)
  } finally {
    offlining.value = false
  }
}

async function copy(url: string) {
  try {
    await navigator.clipboard.writeText(url)
    Message.success('地址已复制')
  } catch {
    Message.warning('复制失败，请手动选中地址')
  }
}
</script>

<template>
  <a-modal
    :visible="visible"
    :footer="false"
    title="发布"
    width="760px"
    @cancel="emit('update:visible', false)"
  >
    <div class="deploy-head">
      <p class="muted hint">
        发布后地址固定不变；再次发布会更新这个地址的内容。想让别人访问，选最新版本发布即可。
      </p>
      <a-button
        type="primary"
        size="small"
        :loading="deploying"
        :disabled="!latest"
        @click="deploy"
      >
        {{ latest ? `发布 v${latest.versionNo}` : '还没有可发布的版本' }}
      </a-button>
    </div>

    <div v-if="currentUrl" class="current-box">
      <span class="eyebrow">当前地址</span>
      <a
        :href="currentUrl"
        target="_blank"
        rel="noopener"
        class="mono url ellipsis"
        :title="currentUrl"
      >{{ currentUrl }}</a>
      <a-button size="mini" type="text" @click="copy(currentUrl)">复制</a-button>
      <a-button size="mini" type="text" status="danger" :loading="offlining" @click="confirmOffline">
        下线
      </a-button>
    </div>
    <p v-else-if="!loading" class="muted empty">站点当前未上线。</p>

    <p v-if="loading" class="muted empty">正在读取发布记录…</p>
    <p v-else-if="deploys.length === 0" class="muted empty">还没有发布记录。</p>
    <div v-for="item in deploys" :key="item.id" class="deploy-row">
      <span class="mono v-no">{{ item.versionNo === null ? '—' : `v${item.versionNo}` }}</span>
      <span class="row-state">
        {{ item.current ? '当前发布' : '历史发布' }}
        <span v-if="item.current" class="current-tag">在线</span>
      </span>
      <span class="muted time">{{ formatDateTime(item.createdAt) }}</span>
    </div>
  </a-modal>
</template>

<style scoped>
.deploy-head {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 10px;
}

.hint {
  flex: 1;
  margin: 0;
  font-size: 11px;
  line-height: 1.7;
}

.current-box {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  margin-bottom: 8px;
  background: var(--accent-soft);
  border: 1px solid var(--accent-line);
}

.current-box .url {
  flex: 1;
  min-width: 0;
  font-size: 11px;
  color: var(--ink);
  text-decoration: none;
}

.current-box .url:hover {
  text-decoration: underline;
}

.deploy-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 4px;
  border-bottom: 1px solid var(--line);
}

.v-no {
  width: 40px;
  font-size: 12px;
  flex: none;
}

.row-state {
  flex: 1;
  font-size: 11px;
  color: var(--ink-2);
}

.current-tag {
  margin-left: 6px;
  padding: 0 4px;
  border: 1px solid var(--accent-line);
  border-radius: 2px;
  font-size: 10px;
  color: var(--ink-2);
}

.time {
  font-size: 11px;
  flex: none;
}

.empty {
  padding: 18px 0;
  text-align: center;
  font-size: 12px;
}
</style>
