<script setup lang="ts">
import { computed } from 'vue'
import { statusLabel, statusTone } from '../utils/status'

const props = withDefaults(defineProps<{ status: string; label?: boolean }>(), {
  label: false,
})

const tone = computed(() => statusTone(props.status))
</script>

<template>
  <span class="status-dot" :class="tone">
    <span class="dot" aria-hidden="true" />
    <span v-if="label" class="text">{{ statusLabel(status) }}</span>
  </span>
</template>

<style scoped>
.status-dot {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: var(--ink-3);
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--ink-3);
}

.ready .dot {
  background: var(--ready);
}

.generating .dot {
  background: var(--accent);
}

.failed .dot {
  background: var(--error);
}
</style>
