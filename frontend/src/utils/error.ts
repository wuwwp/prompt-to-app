import { Message } from '@arco-design/web-vue'

/** 统一的错误提示出口：接口拦截器已经把后端 message 包成 Error。 */
export function notifyError(error: unknown) {
  Message.error(error instanceof Error ? error.message : String(error))
}
