import { defineStore } from 'pinia'
import { ref } from 'vue'
import { authApi, type LoginPayload, type RegisterPayload, type User } from '../api/auth'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<User | null>(null)
  const loading = ref(false)

  async function fetchMe() {
    if (user.value) return user.value
    loading.value = true
    try {
      user.value = await authApi.me()
      return user.value
    } finally {
      loading.value = false
    }
  }

  async function login(payload: LoginPayload) {
    user.value = await authApi.login(payload)
    return user.value
  }

  async function register(payload: RegisterPayload) {
    user.value = await authApi.register(payload)
    return user.value
  }

  async function logout() {
    try {
      await authApi.logout()
    } finally {
      user.value = null
    }
  }

  return { user, loading, fetchMe, login, register, logout }
})
