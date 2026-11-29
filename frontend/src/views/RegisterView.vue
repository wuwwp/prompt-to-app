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
      <header class="auth-head">
        <span class="seal serif">一</span>
        <p class="eyebrow">ONE TO ALL</p>
        <h1 class="serif">创建账号</h1>
        <p class="auth-sub muted">注册后就能种下第一个应用。</p>
      </header>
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
      <footer class="auth-foot">
        <span class="muted">
          已有账号？<router-link to="/login" class="auth-link">登录</router-link>
        </span>
        <span class="brand-seal" aria-label="一生万物">
          <span>一</span><span>生</span><span>万</span><span>物</span>
        </span>
      </footer>
    </div>
  </div>
</template>
