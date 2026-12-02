import axios, { type AxiosRequestConfig } from 'axios'

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export const API_BASE = '/api'

const http = axios.create({
  baseURL: API_BASE,
  withCredentials: true,
  timeout: 30000,
})

http.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status
    const message = error.response?.data?.message ?? error.message
    if (status === 401 && !location.pathname.startsWith('/login')) {
      const redirect = encodeURIComponent(location.pathname + location.search)
      location.href = `/login?redirect=${redirect}`
    }
    return Promise.reject(new Error(message))
  },
)

export async function request<T>(config: AxiosRequestConfig): Promise<T> {
  const response = await http.request<ApiResponse<T>>(config)
  const body = response.data
  if (body.code !== 0) {
    throw new Error(body.message)
  }
  return body.data
}
