<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const router = useRouter()
const loading = ref(false)
const form = reactive({ account: '', password: '', nickname: '' })

async function submit() {
  if (!/^[a-zA-Z0-9_]{4,32}$/.test(form.account)) {
    Message.warning('账号需为 4-32 位字母、数字或下划线')
    return
  }
  if (form.password.length < 8) {
    Message.warning('密码至少 8 位')
    return
  }
  loading.value = true
  try {
    await auth.register({ ...form })
    router.push('/')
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
        <h1>创建账号</h1>
        <p class="muted">注册后即可创建第一个应用</p>
      </div>
      <a-form :model="form" layout="vertical">
        <a-form-item label="账号">
          <a-input v-model="form.account" placeholder="4-32 位字母、数字或下划线" allow-clear />
        </a-form-item>
        <a-form-item label="密码">
          <a-input-password v-model="form.password" placeholder="至少 8 位" @keyup.enter="submit" />
        </a-form-item>
        <a-form-item label="昵称（可选）">
          <a-input v-model="form.nickname" placeholder="默认使用账号" allow-clear />
        </a-form-item>
        <a-button type="primary" long :loading="loading" @click="submit">注册</a-button>
      </a-form>
      <div class="foot muted">
        已有账号？<router-link to="/login" class="link">登录</router-link>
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
