<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const loading = ref(false)
const form = reactive({ account: '', password: '' })

async function submit() {
  if (!form.account || !form.password) {
    Message.warning('请填写账号和密码')
    return
  }
  loading.value = true
  try {
    await auth.login({ ...form })
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect)
  } catch (error) {
    Message.error((error as Error).message)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-card card">
      <div class="head">
        <div class="logo">◧</div>
        <h1>登录 OneToAll</h1>
        <p class="muted">一句话，一个应用</p>
      </div>
      <a-form :model="form" layout="vertical">
        <a-form-item label="账号">
          <a-input v-model="form.account" placeholder="4-32 位字母、数字或下划线" allow-clear />
        </a-form-item>
        <a-form-item label="密码">
          <a-input-password v-model="form.password" placeholder="至少 8 位" @keyup.enter="submit" />
        </a-form-item>
        <a-button type="primary" long :loading="loading" @click="submit">登录</a-button>

      </a-form>
      <div class="foot muted">
        还没有账号？<router-link to="/register" class="link">注册</router-link>
      </div>
    </div>
  </div>
</template>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  background: var(--paper);
}

.auth-card {
  width: 100%;
  max-width: 380px;
  padding: 32px;
}

.head {
  text-align: center;
  margin-bottom: 24px;
}

.logo {
  font-size: 32px;
  color: var(--accent);
}

h1 {
  font-size: 20px;
  margin: 8px 0 4px;
}

.foot {
  margin-top: 18px;
  text-align: center;
  font-size: 13px;
}

.link {
  color: var(--accent-dark);
  font-weight: 600;
}
</style>
