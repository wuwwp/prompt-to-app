<script setup lang="ts">
import { onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { notifyError } from '../utils/error'
import BrandSeal from '../components/BrandSeal.vue'
import { useAuthStore } from '../stores/auth'
import { authApi } from '../api/auth'

const auth = useAuthStore()
const router = useRouter()
const loading = ref(false)
const form = reactive({ email: '', verificationCode: '', password: '', nickname: '' })
const sendingCode = ref(false)
const countdown = ref(0)
let timer: number | undefined

async function sendCode() {
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) {
    Message.warning('请输入有效邮箱')
    return
  }
  sendingCode.value = true
  try {
    await authApi.sendVerificationCode({ email: form.email })
    Message.success('验证码已发送')
    countdown.value = 60
    timer = window.setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0 && timer) {
        window.clearInterval(timer)
        timer = undefined
      }
    }, 1000)
  } catch (error) {
    notifyError(error)
  } finally {
    sendingCode.value = false
  }
}

async function submit() {
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) {
    Message.warning('请输入有效邮箱')
    return
  }
  if (form.password.length < 8) {
    Message.warning('密码至少 8 位')
    return
  }
  if (!/^[0-9]{6}$/.test(form.verificationCode)) {
    Message.warning('请输入 6 位验证码')
    return
  }
  loading.value = true
  try {
    await auth.register({ ...form })
    router.push('/')
  } catch (error) {
    notifyError(error)
  } finally {
    loading.value = false
  }
}

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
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
        <a-form-item label="邮箱">
          <a-input v-model="form.email" placeholder="用于接收验证码" allow-clear />
        </a-form-item>
        <a-form-item label="验证码">
          <a-input v-model="form.verificationCode" placeholder="6 位数字" allow-clear>
            <template #suffix>
              <a-button type="text" size="small" :loading="sendingCode" :disabled="countdown > 0" @click="sendCode">
                {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
              </a-button>
            </template>
          </a-input>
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
        <BrandSeal />
      </footer>
    </div>
  </div>
</template>
