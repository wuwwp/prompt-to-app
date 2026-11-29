<script setup lang="ts">
import { useRouter } from 'vue-router'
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
        <span class="mark">◧</span> OneToAll
      </router-link>
      <span class="muted tagline">一句话，一个应用</span>
      <div class="spacer" />
      <span class="muted user">{{ auth.user?.nickname }}</span>
      <a-button size="small" @click="logout">退出</a-button>
    </header>
    <main>
      <router-view />
    </main>
  </div>
</template>

<style scoped>
.shell {
  min-height: 100vh;
  background: var(--bg);
}

.topbar {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 28px;
  background: #fff;
  border-bottom: 1px solid var(--line);
}

.brand {
  font-weight: 700;
  letter-spacing: -0.02em;
  font-size: 17px;
}

.mark {
  color: var(--accent);
}

.tagline {
  font-size: 13px;
}

.spacer {
  flex: 1;
}

.user {
  font-size: 13px;
}
</style>
