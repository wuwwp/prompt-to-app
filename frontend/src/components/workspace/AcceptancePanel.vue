<script setup lang="ts">
import type { TaskItem } from '../../api/generation'

defineProps<{ task: TaskItem | null; running: boolean }>()
const visible = defineModel<boolean>('visible', { required: true })

const status = {
  PASSED: { text: '通过', color: 'green' },
  FAILED: { text: '未通过', color: 'red' },
  UNVERIFIED: { text: '未验证', color: 'gray' },
}
</script>

<template>
  <a-drawer v-model:visible="visible" title="最近任务 · 功能验收" width="min(480px, 100vw)" :footer="false">
    <template v-if="task">
      <p v-if="running">任务正在执行，完成后将显示验收结果。</p>
      <template v-else>
        <p class="task-cost">
          任务执行估算费用
          <strong class="mono">¥{{ (task.cost ?? 0).toFixed(6) }}</strong>
        </p>
        <ul v-if="task.acceptanceReport?.checks.length" class="checks">
          <li v-for="(check, index) in task.acceptanceReport.checks" :key="index" class="check">
            <div class="check-head">
              <strong>{{ check.requirement }}</strong>
              <a-tag size="small" :color="status[check.status].color">{{ status[check.status].text }}</a-tag>
            </div>
            <p>{{ check.detail }}</p>
            <ol v-if="check.steps.length" class="steps">
              <li v-for="(step, n) in check.steps" :key="n">{{ step }}</li>
            </ol>
          </li>
        </ul>
        <p v-else>{{ task.errorMessage || '这次任务没有功能验收记录。' }}</p>
      </template>
    </template>
  </a-drawer>
</template>

<style scoped>
.task-cost, .check-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.task-cost {
  margin: 0 0 18px;
}

.checks {
  list-style: none;
  padding: 0;
  margin: 0;
}

.check {
  border-top: 1px solid var(--color-border-2);
  padding: 14px 0;
  overflow-wrap: anywhere;
}

.check :deep(.arco-tag) {
  flex: none;
}

.check p, .steps {
  color: var(--color-text-2);
  margin: 7px 0 0;
}

.steps {
  padding-left: 21px;
  line-height: 1.7;
}
</style>
