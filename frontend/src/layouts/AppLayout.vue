<script setup lang="ts">
import { useRouter } from 'vue-router'
import { IconExport } from '@arco-design/web-vue/es/icon'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const router = useRouter()

async function logout() {
  await auth.logout()
  router.push('/login')
}
</script>

<template>
  <div class="shell">
    <header class="topbar">
      <router-link to="/" class="brand">
        <span class="seal serif">一</span>
        <span class="brand-text">
          <span class="serif name">一生万物</span>
          <span class="eyebrow">ONE TO ALL</span>
        </span>
      </router-link>
      <div class="spacer" />
      <span class="user muted">{{ auth.user?.nickname }}</span>
      <button class="icon-btn" title="退出" @click="logout">
        <IconExport class="icon" />
      </button>
    </header>
    <main>
      <router-view />
    </main>
  </div>
</template>

<style scoped>
.shell {
  min-height: 100vh;
  background: var(--paper);
}

.topbar {
  display: flex;
  align-items: center;
  gap: 14px;
  height: 64px;
  padding: 0 28px;
  background: var(--paper);
  border-bottom: 1px solid var(--line);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}

.name {
  font-size: 16px;
  font-weight: 600;
}

.brand-text .eyebrow {
  font-size: 8px;
  letter-spacing: 0.22em;
}

.spacer {
  flex: 1;
}

.user {
  font-size: 12px;
}

.icon-btn {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border: 1px solid transparent;
  border-radius: 2px;
  background: transparent;
  color: var(--ink-2);
  cursor: pointer;
}

.icon-btn:hover {
  border-color: var(--line);
  color: var(--ink);
}

.icon {
  font-size: 15px;
}
</style>
