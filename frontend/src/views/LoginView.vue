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
      <header class="auth-head">
        <span class="seal serif">一</span>
        <p class="eyebrow">ONE TO ALL</p>
        <h1 class="serif">欢迎回来</h1>
        <p class="auth-sub muted">把一个想法，长成一个应用。</p>
      </header>
      <a-form :model="form" layout="vertical">
        <a-form-item label="账号">
          <a-input v-model="form.account" placeholder="4-32 位字母、数字或下划线" allow-clear />
        </a-form-item>
        <a-form-item label="密码">
          <a-input-password v-model="form.password" placeholder="至少 8 位" @keyup.enter="submit" />
        </a-form-item>
        <a-button type="primary" long :loading="loading" @click="submit">登录</a-button>
      </a-form>
      <footer class="auth-foot">
        <span class="muted">
          还没有账号？<router-link to="/register" class="auth-link">注册</router-link>
        </span>
        <span class="brand-seal" aria-label="一生万物">
          <span>一</span><span>生</span><span>万</span><span>物</span>
        </span>
      </footer>
    </div>
  </div>
</template>
