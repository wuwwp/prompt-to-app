# Vue 产物 A/B 试点

阶段 4 之前的独立实验，回答一个问题：**固定模板的 Vue 工程，是否值得成为第二种产物形态。**

- 不接主链路：不复用平台的任务、版本、预览、部署，只验证「生成 → 构建 → 打开检查」。
- 两种模式同一模型、同一温度、同一 `max_tokens`、同一批需求；只有产物形态与输出契约不同。
- 10 条用例：5 条中等 + 5 条复杂（多页面、组件复用、表单校验、路由）。
- 判定在实验前写定：复杂档成功率提升 ≥20 个百分点且总耗时 ≤2 倍才进入下一阶段；否则记录结论关闭。

结论见 [REPORT.md](REPORT.md)，原始数据见 `results/results.json`。

## 结构

```
cases.json          10 条需求（两种模式共用）
prompts/static.md   原生 HTML/CSS/JS 的输出契约
prompts/vue.md      Vue 工程的输出契约（只允许改 src/）
template/           固定 Vue 3 + Vite 模板（main.ts 固定，hash 路由，无额外依赖）
run.mjs             生成 → 解析 → 构建/静态检查 → 浏览器检查
report.mjs          汇总为 REPORT.md
runs/               每条用例的产物与截图（不入库）
results/results.json 全部指标（入库）
```

## 运行

依赖 Node 22+、本机 Edge（或设置 `ONETOALL_EXPERIMENT_BROWSER`），模型配置读仓库根目录 `.env.local`：

- `ONETOALL_AI_BASE_URL`（默认 DashScope OpenAI 兼容地址）
- `ONETOALL_AI_API_KEY` 或 `DASHSCOPE_API_KEY`
- `ONETOALL_AI_MODEL`（默认 `qwen3.8-flash`）

```bash
cd experiments/vue-mode
npm install
node run.mjs                       # 全部 10 条 × 2 模式，串行
node run.mjs --mode vue            # 只跑一种
node run.mjs --cases m1,c1         # 指定用例
node run.mjs --resume              # 跳过已有结果的用例
node report.mjs                    # 生成 REPORT.md
```

## 固定模板约定

- `src/main.ts`、`index.html`、`vite.config.ts`、`package.json` 不由模型输出；模型只写 `src/`。
- 可用依赖只有 `vue` 和 `vue-router`，路由固定 hash 模式，`base: './'` 让构建结果可从任意静态路径打开。
- 模型必须输出 `src/App.vue`；多页面时重写 `src/router.ts` 并在 `App.vue` 放 `<router-view />`。
- 模板依赖预装在实验根目录的 `node_modules`，用例目录通过 Node 的向上查找复用，不重复安装。

## 检查口径

- 静态模式没有构建：检查 `index.html`、`<html>/<body>`、本地引用是否齐全、JS 语法。
- Vue 模式检查 `vite build` 是否成功。
- 页面检查：无头 Edge 打开入口页，1.2 秒内收集 pageerror、console error、请求失败，并要求页面有可见文本（Vue 还要求 `#app` 有子节点）。
- 只检查入口路由，不逐页点击；交互正确性与视觉质量靠 `runs/*/*/shot.png` 人工复核。
- 生成失败（接口错误、输出截断）不重试，原样计入失败；需要对某条复跑时用 `--cases`。
