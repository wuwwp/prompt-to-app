import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { Message } from '@arco-design/web-vue'
import { notifyError } from '../utils/error'
import { appApi, type AppItem } from '../api/apps'
import {
  chatApi,
  discussionApi,
  taskApi,
  versionApi,
  type ChatMessageItem,
  type ElementSelection,
  type PlanFile,
  type TaskCreatePayload,
  type TaskDone,
  type VersionItem,
} from '../api/generation'

export interface GenerationState {
  plan: PlanFile[]
  doneFiles: Record<string, number>
  tail: string
  checked: boolean
  errors: string[]
  statusText: string
  startedAt: number
  elapsed: number
}

/**
 * 应用工作台的数据与实时事件：加载、对话分页、创建任务、订阅 SSE。
 * 视图状态（输入框、滚动、iframe 就绪）留在组件里。
 */
export function useAppWorkspace() {
  const app = ref<AppItem | null>(null)
  const loading = ref(true)
  const refreshing = ref(false)
  const starting = ref(false)
  /** 还在和 AI 讨论、没有进入生成阶段；由两个已有状态推导，避免多一个会漂移的布尔值。 */
  const discussing = computed(() => starting.value && !generating.value)

  const messages = ref<ChatMessageItem[]>([])
  const nextCursor = ref<string | null>(null)
  const versions = ref<VersionItem[]>([])
  const latestTask = ref<Awaited<ReturnType<typeof taskApi.latest>>>(null)
  const previewUrl = ref('')
  const previewVersion = ref<number | null>(null)
  const pendingUserText = ref('')
  const generating = ref(false)
  const taskType = ref<'generate' | 'edit'>('generate')
  const isEdit = computed(() => taskType.value === 'edit')

  const generation = reactive<GenerationState>({
    plan: [],
    doneFiles: {},
    tail: '',
    checked: false,
    errors: [],
    statusText: '正在准备…',
    startedAt: 0,
    elapsed: 0,
  })

  const fileCount = computed(() => versions.value[0]?.fileCount ?? 0)
  const elapsedLabel = computed(() => {
    const total = generation.elapsed
    const minutes = String(Math.floor(total / 60)).padStart(2, '0')
    const seconds = String(total % 60).padStart(2, '0')
    return `${minutes}:${seconds}`
  })

  let source: EventSource | null = null
  let timer: number | undefined
  /** 当前正在进行（或刚结束）的任务，用于取消。 */
  const activeTaskId = ref<number | null>(null)

  async function fetchWorkspace(appId: number, keepPreview = false) {
    const [detail, page, versionList, preview, task] = await Promise.all([
      appApi.get(appId),
      chatApi.page(appId),
      versionApi.list(appId),
      keepPreview ? Promise.resolve(null) : versionApi.preview(appId).catch(() => null),
      taskApi.latest(appId).catch(() => null),
    ])
    return { detail, page, versionList, preview, task }
  }

  function applyWorkspace(
    data: Awaited<ReturnType<typeof fetchWorkspace>>,
    keepPreview = false,
  ) {
    app.value = data.detail
    messages.value = data.page.items
    pendingUserText.value = ''
    nextCursor.value = data.page.nextCursor
    versions.value = data.versionList
    latestTask.value = data.task
    if (!keepPreview) {
      previewUrl.value = data.preview?.previewUrl ?? ''
      previewVersion.value = data.preview?.versionNo ?? null
    }
  }

  async function load(appId: number) {
    loading.value = true
    try {
      applyWorkspace(await fetchWorkspace(appId))
      await resumeActiveTask()
    } finally {
      loading.value = false
    }
  }

  /**
   * 任务在后台执行：重新打开页面时如果还有没结束的任务，直接订阅它把进度接上，
   * 不需要用户再点一次。
   */
  async function resumeActiveTask() {
    if (!app.value) return
    const task = await taskApi.active(app.value.id).catch(() => null)
    if (!task || task.status === 'succeeded' || task.status === 'failed'
      || task.status === 'canceled') {
      return
    }
    taskType.value = task.type === 'edit' ? 'edit' : 'generate'
    resetGeneration()
    if (task.status === 'queued') {
      generation.statusText = '已排队，等待执行…'
    }
    connect(task.id)
  }

  async function refreshAll(keepPreview = false) {
    if (!app.value) return
    refreshing.value = true
    try {
      applyWorkspace(await fetchWorkspace(app.value.id, keepPreview), keepPreview)
    } catch (error) {
      notifyError(error)
    } finally {
      refreshing.value = false
    }
  }

  async function loadOlder() {
    if (!app.value || !nextCursor.value) return
    const page = await chatApi.page(app.value.id, nextCursor.value)
    messages.value = [...messages.value, ...page.items]
    nextCursor.value = page.nextCursor
  }

  async function createTask(payload: TaskCreatePayload & { type: string }, pendingText: string) {
    if (!app.value || generating.value) return false
    pendingUserText.value = pendingText
    starting.value = true
    try {
      const task = await taskApi.create(app.value.id, payload)
      latestTask.value = task
      taskType.value = payload.type === 'edit' ? 'edit' : 'generate'
      resetGeneration()
      connect(task.id)
      return true
    } catch (error) {
      pendingUserText.value = ''
      notifyError(error)
      return false
    } finally {
      starting.value = false
    }
  }

  /**
   * 工作台里的发送：先交给 AI 梳理需求。AI 判断足够清楚时直接开始生成，
   * 不清楚就继续问，用户不必选择模式或文件。
   */
  async function start(text: string) {
    const instruction = text.trim()
    if (!instruction) {
      Message.warning('先写下想做什么')
      return false
    }
    if (!app.value || generating.value || starting.value) return false
    pendingUserText.value = instruction
    starting.value = true
    try {
      const result = await discussionApi.discuss(app.value.id, instruction)
      await reloadMessages()
      pendingUserText.value = ''
      if (result.action === 'generate') {
        return await createTask({
          type: 'generate',
          instruction: result.instruction.trim() || instruction,
          discussionMessageId: result.messageId,
        }, '')
      }
      return true
    } catch (error) {
      pendingUserText.value = ''
      notifyError(error)
      return false
    } finally {
      starting.value = false
    }
  }

  /** 第一次生成：还没有任何版本时，把应用创建时写的初始需求交给 AI 梳理。 */
  async function startInitial() {
    if (!app.value || generating.value) return false
    return start(app.value.initPrompt)
  }

  /** 重试：丢弃这条消息及其之后的对话，从它之前那一版用改过的要求重新生成。 */
  async function retry(messageId: number, instruction: string) {
    const text = instruction.trim()
    if (!text) {
      Message.warning('先写下要改什么')
      return false
    }
    const ok = await createTask({ type: 'generate', retryMessageId: messageId, instruction: text }, text)
    if (ok) {
      // 后端在创建任务时已删掉旧对话，界面立即同步，不必等生成结束
      pendingUserText.value = ''
      try {
        await reloadMessages()
      } catch {
        // 刷新失败不阻断生成，结束时会再拉一次
      }
    }
    return ok
  }

  async function reloadMessages() {
    if (!app.value) return
    const page = await chatApi.page(app.value.id)
    messages.value = page.items
    nextCursor.value = page.nextCursor
  }

  /** 点选修改：带选择器上下文与一句话要求，由模型自己读文件修改。 */
  async function startEdit(selection: ElementSelection, instruction: string) {
    const text = instruction.trim()
    if (!text) {
      Message.warning('先说一句要改成什么')
      return false
    }
    return createTask(
      {
        type: 'edit',
        selector: selection.selector,
        tag: selection.tag,
        text: selection.text,
        pagePath: selection.pagePath,
        instruction: text,
      },
      text,
    )
  }

  function resetGeneration() {
    generation.plan = []
    generation.doneFiles = {}
    generation.checked = false
    generation.errors = []
    generation.statusText = isEdit.value ? '正在修改…' : '正在规划文件…'
    generation.tail = isEdit.value ? '正在修改页面…' : ''
    generation.startedAt = Date.now()
    generation.elapsed = 0
    generating.value = true
    if (app.value) app.value.status = 'generating'
    clearInterval(timer)
    timer = window.setInterval(() => {
      generation.elapsed = Math.floor((Date.now() - generation.startedAt) / 1000)
    }, 1000)
  }

  function connect(taskId: number) {
    closeSource()
    activeTaskId.value = taskId
    const es = new EventSource(`/api/tasks/${taskId}/events`)
    source = es

    es.addEventListener('plan', (event) => {
      const data = JSON.parse((event as MessageEvent).data)
      generation.plan = data.files ?? []
      generation.statusText = '文件清单已确定，开始逐个生成'
    })

    es.addEventListener('delta', (event) => {
      const data = JSON.parse((event as MessageEvent).data)
      const scope = data.scope === 'plan' ? '规划中' : data.scope
      generation.statusText = `正在生成 ${scope}`
      generation.tail = (generation.tail + data.text).slice(-3000)
    })

    es.addEventListener('file', (event) => {
      const data = JSON.parse((event as MessageEvent).data)
      generation.doneFiles[data.path] = data.bytes
      generation.statusText = isEdit.value ? '正在保存修改…' : '正在写入页面…'
    })

    es.addEventListener('check', (event) => {
      const data = JSON.parse((event as MessageEvent).data)
      generation.checked = true
      generation.errors = data.errors ?? []
      generation.statusText = data.passed ? '检查通过，正在保存…' : '检查未通过，正在修复…'
    })

    es.addEventListener('runtime', (event) => {
      const data = JSON.parse((event as MessageEvent).data)
      if (data.status === 'skipped') {
        generation.statusText = data.reason
          ? `运行检查跳过：${data.reason}`
          : '运行检查不可用，已跳过'
        return
      }
      if (data.status === 'passed') {
        generation.errors = []
        generation.statusText = '页面检查通过，正在保存…'
        return
      }
      generation.errors = data.errors ?? []
      generation.statusText = '页面有问题，正在修复…'
    })

    es.addEventListener('done', (event) => {
      const data = JSON.parse((event as MessageEvent).data) as TaskDone
      finishSuccess(data)
    })

    es.addEventListener('acceptance', (event) => {
      const data = JSON.parse((event as MessageEvent).data)
      generation.statusText = data.repairing ? '正在修复未通过的功能…' : '正在用浏览器验证功能…'
    })

    es.addEventListener('error', (event) => {
      const payload = (event as MessageEvent).data
      if (payload) {
        const data = JSON.parse(payload)
        finishFailure(data.message ?? '生成失败')
        return
      }
      if (generating.value) {
        generation.statusText = '连接中断，正在重连…'
      }
    })
  }

  function finishSuccess(data: TaskDone) {
    stopGeneration()
    previewUrl.value = data.previewUrl
    previewVersion.value = data.versionNo
    Message.info(`预览 v${data.versionNo} 已就绪`)
    refreshAll(true)
  }

  function finishFailure(message: string) {
    stopGeneration()
    Message.error(message)
    refreshAll()
  }

  function stopGeneration() {
    closeSource()
    activeTaskId.value = null
    generating.value = false
    clearInterval(timer)
  }

  function closeSource() {
    if (source) {
      source.close()
      source = null
    }
  }

  /** 取消进行中的任务；服务端在下一个检查点停下，不保存版本，配额全额退还。 */
  async function cancel() {
    if (!activeTaskId.value) return
    try {
      await taskApi.cancel(activeTaskId.value)
      generation.statusText = '正在取消…'
    } catch (error) {
      notifyError(error)
    }
  }

  onBeforeUnmount(() => {
    closeSource()
    clearInterval(timer)
  })

  return {
    app,
    loading,
    refreshing,
    starting,
    discussing,
    messages,
    nextCursor,
    versions,
    latestTask,
    previewUrl,
    previewVersion,
    pendingUserText,
    generating,
    generation,
    fileCount,
    elapsedLabel,
    load,
    refreshAll,
    loadOlder,
    start,
    startInitial,
    retry,
    startEdit,
    cancel,
  }
}
