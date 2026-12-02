<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Message } from '@arco-design/web-vue'
import { notifyError } from '../../utils/error'
import { deployApi, type DeployItem } from '../../api/deploy'
import type { VersionItem } from '../../api/generation'
import { formatDateTime } from '../../utils/date'

const props = defineProps<{ appId: number; visible: boolean; versions: VersionItem[] }>()
const emit = defineEmits<{ 'update:visible': [value: boolean]; deployed: [] }>()

const deploys = ref<DeployItem[]>([])
const loading = ref(false)
const deploying = ref(false)

const latest = computed(() => props.versions[0] ?? null)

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
    Message.success(`v${result.versionNo ?? latest.value.versionNo} 已发布`)
    emit('deployed')
    await load()
  } catch (error) {
    notifyError(error)
  } finally {
    deploying.value = false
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
        发布把某一版的内容写到一个固定地址。之后继续生成新版本，已发布的地址保持不变；
        想换内容，再发布一次即可。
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

    <p v-if="loading" class="muted empty">正在读取发布记录…</p>
    <p v-else-if="deploys.length === 0" class="muted empty">还没有发布记录。</p>
    <div v-for="item in deploys" :key="item.id" class="deploy-row">
      <span class="mono v-no">{{ item.versionNo === null ? '—' : `v${item.versionNo}` }}</span>
      <a
        :href="item.url"
        target="_blank"
        rel="noopener"
        class="mono url ellipsis"
        :title="item.url"
      >{{ item.url }}</a>
      <span class="muted time">{{ formatDateTime(item.createdAt) }}</span>
      <a-button size="mini" type="text" @click="copy(item.url)">复制</a-button>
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

.url {
  flex: 1;
  min-width: 0;
  font-size: 11px;
  color: var(--ink-2);
  text-decoration: none;
}

.url:hover {
  text-decoration: underline;
}

.time {
  font-size: 11px;
  flex: none;
}

.empty {
  padding: 24px 0;
  text-align: center;
  font-size: 12px;
}
</style>
